package org.cthub.backend.service.syncer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Season;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.notification.sync.CompetitionChangedEvent;
import org.cthub.backend.repository.CompetitionRepository;
import org.cthub.backend.repository.SeasonTeamRepository;
import org.cthub.backend.service.syncer.change.CompetitionChangeDetector;
import org.cthub.backend.service.syncer.change.CompetitionChangeSet;
import org.cthub.backend.service.syncer.change.CompetitionSnapshot;
import org.cthub.backend.service.syncer.dto.DrahtVenueDto;
import org.cthub.backend.service.syncer.dto.FlowEventDto;
import org.cthub.backend.service.syncer.dto.FlowPublicInfoDto;
import org.cthub.backend.service.syncer.dto.FlowTeamDto;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class FlowApiPersister {

    private final CompetitionRepository competitionRepository;
    private final SeasonTeamRepository seasonTeamRepository;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * @return the active flag plus what changed in this sync run, so the (Phase 4) notification
     * pipeline can tell followers about it.
     */
    @Transactional
    public UpsertResult upsertEventAndTeams(Season activeSeason, FlowEventDto eventDto, FlowPublicInfoDto publicInfo, DrahtVenueDto venueDto) {

        // 1. Find existing competition
        Optional<Competition> existingOpt = competitionRepository.findByFlowId(eventDto.getId());
        if (existingOpt.isEmpty()) {
            existingOpt = competitionRepository.findBySlugAndSeasonId(eventDto.getSlug(), activeSeason.getId());
        }

        // 2. HARD DEPENDENCY CHECK: Missing Venue Data
        if (venueDto == null) {
            if (!(eventDto.getSlug().contains("finale-2") || eventDto.getSlug().toLowerCase().contains("quali"))) {
                if (existingOpt.isPresent()) {
                    Competition comp = existingOpt.get();
                    if (comp.isActive()) {
                        comp.setActive(false);
                        competitionRepository.save(comp);
                        log.info("📉 Deactivated {} because Draht venue data went missing.", comp.getName());
                        return finish(false, removedChangeSet(comp));
                    }
                } else {
                    log.warn("⏭️ Skipped new event {} because Draht venue data is missing.", eventDto.getName());
                }
                return finish(false, null);
            }
        }

        // 3. UPSERT ACTIVE COMPETITION
        boolean created = existingOpt.isEmpty();
        Competition comp = existingOpt.orElseGet(() -> Competition.builder().season(activeSeason).build());
        CompetitionSnapshot before = created ? null : CompetitionSnapshot.of(comp);

        comp.setFlowId(eventDto.getId());
        comp.setChallengeId(eventDto.getChallengeProgram().getEvent());
        comp.setSlug(eventDto.getSlug());
        if (eventDto.getSlug().endsWith("-c")) {
            comp.setUrlPart(eventDto.getSlug().substring(0, eventDto.getSlug().length() - 2));
            } else if (eventDto.getSlug().endsWith("-ec")) {
            comp.setUrlPart(eventDto.getSlug().substring(0, eventDto.getSlug().length() - 3));
        } else {
            comp.setUrlPart(eventDto.getSlug());
        }
        comp.setName(eventDto.getName());
        comp.setActive(true);

        // Map Level to CompetitionType
        int level = eventDto.getLevel();
        if (level == 1) {
            comp.setType(Competition.CompetitionType.REGIONAL);
        } else if (level == 2) {
            comp.setType(Competition.CompetitionType.QUALIFICATION);
        } else {
            comp.setType(Competition.CompetitionType.FINAL);
        }

        LocalDate startDate = parseEventDate(eventDto.getDate());
        int days = eventDto.getDays() != null ? eventDto.getDays() : 1;
        LocalDate endDate = startDate != null ? startDate.plusDays(days - 1) : null;
        comp.setDate(startDate);
        comp.setEndDate(endDate);

        if (venueDto != null && venueDto.getCountry() != null) {
            comp.setCountry(venueDto.getCountry().toUpperCase());
        } else if (level == 2) {
            if (eventDto.getName().toLowerCase().contains("deutschland")) {
                comp.setCountry("DE");
            }
            if (eventDto.getName().toLowerCase().contains("schweiz")) {
                comp.setCountry("CH");
            }
            if (eventDto.getName().toLowerCase().contains("österreich")) {
                comp.setCountry("AT");
            }
        } else if (level == 3) {
            comp.setCountry("DE"); // Hardcode to germany for 2027 final
        }

        if (venueDto != null) {
            comp.setLatitude(venueDto.getLat());
            comp.setLongitude(venueDto.getLon());
        }

        if (publicInfo != null && publicInfo.getTeams() != null && publicInfo.getTeams().getChallengeLane() != null) {
            comp.setMaxTeamCount(publicInfo.getTeams().getChallengeLane().getCapacity());
            comp.setRegisteredTeamCount(publicInfo.getTeams().getChallengeLane().getTeams().size());
        }

        // Map Details from Public Info
        if (publicInfo != null) {
            comp.setLocation(publicInfo.getAddress());

            if (publicInfo.getContact() != null && !publicInfo.getContact().isEmpty()) {
                Competition.ContactInfo contact = new Competition.ContactInfo();
                contact.setContactName(publicInfo.getContact().getFirst().getContact());
                contact.setContactEmail(publicInfo.getContact().getFirst().getContactEmail());
                comp.setContact(contact);
            }
        }

        competitionRepository.save(comp);

        // 2. UPSERT TEAMS
        TeamSyncResult teamSync = TeamSyncResult.EMPTY;
        if (publicInfo != null && publicInfo.getTeams() != null && publicInfo.getTeams().getChallengeLane() != null) {
            teamSync = syncTeams(comp, activeSeason, publicInfo.getTeams().getChallengeLane().getTeams());
        }

        CompetitionChangeSet changes = buildChangeSet(comp, activeSeason, created, before, teamSync);
        return finish(true, changes);
    }

    /**
     * Soft deletes any active competitions in the DB that were not part of the current API sync.
     */
    @Transactional
    public void deactivateMissingEvents(Season season, Set<String> successfullySyncedSlugs) {
        List<Competition> existingComps = competitionRepository.findAllBySeason(season);
        boolean changesMade = false;

        for (Competition comp : existingComps) {
            // If it's active in the DB but wasn't in the API response
            if (comp.isActive() && !successfullySyncedSlugs.contains(comp.getSlug())) {
                log.info("📉 Competition disappeared from API list: {} (Setting inactive)", comp.getName());
                comp.setActive(false);
                changesMade = true;
                eventPublisher.publishEvent(new CompetitionChangedEvent(removedChangeSet(comp)));
            }
        }

        if (changesMade) {
            competitionRepository.saveAll(existingComps);
        }
    }

    /** Wraps the boolean/changeset pair and publishes the change event, if any, exactly once. */
    private UpsertResult finish(boolean active, CompetitionChangeSet changes) {
        if (changes != null && !changes.isEmpty()) {
            eventPublisher.publishEvent(new CompetitionChangedEvent(changes));
        }
        return new UpsertResult(active, changes);
    }

    private CompetitionChangeSet removedChangeSet(Competition comp) {
        return new CompetitionChangeSet(
            comp.getId(), comp.getName(), comp.getSeason().getId(), comp.getUrlPart(),
            false, null, null, CompetitionChangeSet.Status.REMOVED, List.of(), List.of());
    }

    private CompetitionChangeSet buildChangeSet(
        Competition comp, Season season, boolean created, CompetitionSnapshot before, TeamSyncResult teamSync) {

        CompetitionChangeSet.DateChange dateChange = null;
        CompetitionChangeSet.LocationChange locationChange = null;
        CompetitionChangeSet.Status status = null;

        if (!created) {
            CompetitionSnapshot after = CompetitionSnapshot.of(comp);
            dateChange = CompetitionChangeDetector.dateChange(before, after);
            locationChange = CompetitionChangeDetector.locationChange(before, after);
            status = CompetitionChangeDetector.statusChange(before.active(), after.active());
        }

        return new CompetitionChangeSet(
            comp.getId(), comp.getName(), season.getId(), comp.getUrlPart(),
            created, dateChange, locationChange, status, teamSync.added(), teamSync.removed());
    }

    private TeamSyncResult syncTeams(Competition comp, Season season, List<FlowTeamDto> apiTeams) {
        if (apiTeams == null) return TeamSyncResult.EMPTY;

        // Fetch existing teams for this competition
        Map<String, SeasonTeam> existingTeams = seasonTeamRepository.findByRegisteredCompetitionsContains(comp)
            .stream()
            .collect(Collectors.toMap(SeasonTeam::getFllId, Function.identity()));

        Set<String> processedFllIds = new HashSet<>();
        List<CompetitionChangeSet.TeamRef> added = new ArrayList<>();
        List<CompetitionChangeSet.TeamRef> removed = new ArrayList<>();

        for (FlowTeamDto apiTeam : apiTeams) {
            processedFllIds.add(apiTeam.getFllId());

            // Check if team already linked, otherwise check globally in this season, otherwise create new
            SeasonTeam team = existingTeams.get(apiTeam.getFllId());
            boolean wasRegistered = team != null;
            if (team == null) {
                team = seasonTeamRepository.findBySeasonIdAndFllIdWithDetails(season.getId(), apiTeam.getFllId())
                    .orElseGet(() -> SeasonTeam.builder()
                        .season(season)
                        .fllId(apiTeam.getFllId())
                        .registeredCompetitions(new HashSet<>())
                        .build());
            }

            team.setName(apiTeam.getName());
            team.setInstitution(apiTeam.getOrganization());
            team.setCity(apiTeam.getLocation());
            if(comp.getType().equals(Competition.CompetitionType.REGIONAL)) {
                team.setCountry(comp.getCountry());
            }
            team.setActive(true);

            team.getRegisteredCompetitions().add(comp);
            team = seasonTeamRepository.save(team);
            if (!wasRegistered) {
                added.add(new CompetitionChangeSet.TeamRef(team.getId(), team.getName()));
            }
        }

        // Remove dropped out teams
        for (SeasonTeam existing : existingTeams.values()) {
            if (!processedFllIds.contains(existing.getFllId())) {
                existing.getRegisteredCompetitions().remove(comp);

                if (existing.getRegisteredCompetitions().isEmpty()) {
                    existing.setActive(false);
                }
                seasonTeamRepository.save(existing);
                removed.add(new CompetitionChangeSet.TeamRef(existing.getId(), existing.getName()));
            }
        }

        return new TeamSyncResult(added, removed);
    }

    private record TeamSyncResult(List<CompetitionChangeSet.TeamRef> added, List<CompetitionChangeSet.TeamRef> removed) {
        static final TeamSyncResult EMPTY = new TeamSyncResult(List.of(), List.of());
    }

    private LocalDate parseEventDate(String dateStr) {
        // Catch nulls, empty strings, and the Unix Epoch fallback
        if (dateStr == null || dateStr.trim().isEmpty() || dateStr.equals("1970-01-01")) {
            return null;
        }
        try {
            return LocalDate.parse(dateStr);
        } catch (Exception e) {
            log.warn("Could not parse date: {}", dateStr);
            return null;
        }
    }
}