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
import org.cthub.backend.service.syncer.dto.DrahtContactDto;
import org.cthub.backend.service.syncer.dto.DrahtVenueDto;
import org.cthub.backend.service.syncer.dto.FlowEventLinkDto;
import org.cthub.backend.service.syncer.dto.FlowPublicInfoDto;
import org.cthub.backend.service.syncer.dto.FlowTeamDto;
import org.cthub.backend.service.syncer.dto.FlowTeamsLaneDto;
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
     * Upserts the competition of a Draht venue (the source of truth for which competitions exist),
     * enriched with Flow data when the venue is linked to a published Flow event.
     *
     * @param venue      the Draht venue (program "challenge")
     * @param link       the Flow event of the venue, or {@code null} if it isn't published in Flow (yet)
     * @param publicInfo Flow's public info of {@code link} (teams, address, contact), or {@code null}
     *                   if unlinked or not available
     * @return the competition id, active flag and what changed in this sync run, so the notification
     * pipeline can tell followers about it.
     */
    @Transactional
    public UpsertResult upsertCompetition(Season season, DrahtVenueDto venue, FlowEventLinkDto link, FlowPublicInfoDto publicInfo) {
        Competition.CompetitionType type = mapType(venue.getType());
        if (type == null) {
            log.warn("⏭️ Skipped Draht venue {} ({}) with unknown type '{}'.", venue.getId(), venue.getName(), venue.getType());
            return new UpsertResult(null, false, null);
        }

        Optional<Competition> existingOpt = findExisting(season, venue, link);
        boolean created = existingOpt.isEmpty();
        Competition comp = existingOpt.orElseGet(() -> Competition.builder().season(season).build());
        CompetitionSnapshot before = created ? null : CompetitionSnapshot.of(comp);
        String previousUrlPart = comp.getUrlPart();
        String urlPart = resolveUrlPart(season, comp, venue, link);

        comp.setDrahtId(venue.getId());
        if (link != null) {
            comp.setFlowId(link.getEventId());
            comp.setSlug(link.getSlug());
        } else {
            // No (longer a) Flow page. The flow id is kept, results may still be published for it.
            comp.setSlug(null);
        }
        comp.setUrlPart(urlPart);
        comp.setName(venue.getName().strip());
        comp.setType(type);
        comp.setActive(true);

        LocalDate startDate = parseEventDate(venue.getDate());
        LocalDate endDate = parseEventDate(venue.getEndDate());
        comp.setDate(startDate);
        comp.setEndDate(startDate == null ? null : (endDate != null && endDate.isAfter(startDate) ? endDate : startDate));

        String country = resolveCountry(venue, type);
        if (country != null) {
            comp.setCountry(country);
        }
        comp.setLatitude(venue.getLat());
        comp.setLongitude(venue.getLon());
        comp.setQualificationSpots(venue.getQualiSpots());

        // Flow drops a program's lane entirely once it has no registrations left (e.g. `lanes: []`),
        // so loaded public info without a Challenge lane means no teams rather than unknown.
        List<FlowTeamDto> flowTeams = null;
        if (publicInfo != null && publicInfo.getTeams() != null) {
            FlowTeamsLaneDto challengeLane = publicInfo.getTeams().getChallengeLane();
            if (challengeLane != null) {
                flowTeams = challengeLane.getTeams() != null ? challengeLane.getTeams() : List.of();
                comp.setMaxTeamCount(challengeLane.getCapacity());
            } else {
                flowTeams = List.of();
                comp.setMaxTeamCount(venue.getCapacity() != null ? venue.getCapacity() : 0);
            }
            comp.setRegisteredTeamCount(flowTeams.size());
        } else if (link == null) {
            comp.setMaxTeamCount(venue.getCapacity() != null ? venue.getCapacity() : 0);
            comp.setRegisteredTeamCount(venue.getRegistered() != null ? venue.getRegistered() : 0);
        }

        // Flow's address/contact win when linked (they are what the event page shows and often differ
        // from Draht's); if Flow's public info is temporarily unavailable, the stored values are kept.
        if (publicInfo != null) {
            comp.setLocation(hasText(publicInfo.getAddress()) ? publicInfo.getAddress() : drahtAddress(venue));
            if (publicInfo.getContact() != null && !publicInfo.getContact().isEmpty()) {
                Competition.ContactInfo contact = new Competition.ContactInfo();
                contact.setContactName(publicInfo.getContact().getFirst().getContact());
                contact.setContactEmail(publicInfo.getContact().getFirst().getContactEmail());
                comp.setContact(contact);
            } else {
                applyDrahtContact(comp, venue);
            }
        } else if (link == null) {
            comp.setLocation(drahtAddress(venue));
            applyDrahtContact(comp, venue);
        }

        competitionRepository.save(comp);

        if (previousUrlPart != null && !previousUrlPart.equals(urlPart)) {
            int renamed = competitionRepository.renameQualificationUrlPart(season.getId(), previousUrlPart, urlPart);
            log.info("🔀 URL of {} changed from '{}' to '{}' ({} qualification links updated).",
                comp.getName(), previousUrlPart, urlPart, renamed);
        }

        TeamSyncResult teamSync = flowTeams != null
            ? syncTeams(comp, season, flowTeams)
            : TeamSyncResult.EMPTY;

        CompetitionChangeSet changes = buildChangeSet(comp, season, created, before, teamSync);
        return finish(comp.getId(), true, changes);
    }

    /**
     * Draht id first, then (for competitions synced before draht_id existed) Flow id, slug and
     * finally the name, so that existing competitions keep their URL, follows and results.
     */
    private Optional<Competition> findExisting(Season season, DrahtVenueDto venue, FlowEventLinkDto link) {
        List<Competition> byDrahtId = competitionRepository.findAllByDrahtIdAndSeasonId(venue.getId(), season.getId());
        if (!byDrahtId.isEmpty()) {
            if (byDrahtId.size() > 1) {
                log.warn("Multiple competitions with Draht id {} in season {}, using {}.",
                    venue.getId(), season.getId(), byDrahtId.getFirst().getId());
            }
            return Optional.of(byDrahtId.getFirst());
        }
        if (link != null) {
            Optional<Competition> byFlow = competitionRepository.findByFlowIdAndSeasonId(link.getEventId(), season.getId())
                .or(() -> competitionRepository.findBySlugAndSeasonId(link.getSlug(), season.getId()));
            if (byFlow.isPresent()) return byFlow;
        }
        return competitionRepository.findFirstBySeason_IdAndDrahtIdIsNullAndNameIgnoreCase(season.getId(), venue.getName().strip());
    }

    /**
     * The URL part is derived from the Flow slug when there is one. Venues without a Flow event fall
     * back to their Draht id, which the competition endpoint also resolves later on, so such links
     * keep working once a slug exists. An existing URL part is never dropped just because the Flow
     * link disappeared, and never changed to one another competition of the season already uses.
     */
    private String resolveUrlPart(Season season, Competition comp, DrahtVenueDto venue, FlowEventLinkDto link) {
        String fallback = comp.getUrlPart() != null ? comp.getUrlPart() : String.valueOf(venue.getId());
        if (link == null || !hasText(link.getSlug())) {
            return fallback;
        }

        String desired = urlPartFromSlug(link.getSlug());
        if (desired.equals(comp.getUrlPart())) {
            return desired;
        }
        Optional<Competition> holder = competitionRepository.findByUrlPartAndSeasonId(desired, season.getId());
        if (holder.isPresent() && !holder.get().getId().equals(comp.getId())) {
            log.warn("⚠️ URL part '{}' of {} is already used by competition {}, keeping '{}'.",
                desired, venue.getName(), holder.get().getId(), fallback);
            return fallback;
        }
        return desired;
    }

    static String urlPartFromSlug(String slug) {
        if (slug.endsWith("-c")) return slug.substring(0, slug.length() - 2);
        if (slug.endsWith("-ec")) return slug.substring(0, slug.length() - 3);
        return slug;
    }

    static Competition.CompetitionType mapType(String drahtType) {
        if (drahtType == null) return null;
        return switch (drahtType.toLowerCase()) {
            case "regio" -> Competition.CompetitionType.REGIONAL;
            case "quali" -> Competition.CompetitionType.QUALIFICATION;
            case "final" -> Competition.CompetitionType.FINAL;
            default -> null;
        };
    }

    /**
     * Draht's country is the organizing partner's, which is wrong for some qualifications (e.g. the
     * Austrian one is reported as "de"), so the country in a qualification's name takes precedence.
     */
    static String resolveCountry(DrahtVenueDto venue, Competition.CompetitionType type) {
        if (type == Competition.CompetitionType.QUALIFICATION && venue.getName() != null) {
            String name = venue.getName().toLowerCase();
            if (name.contains("deutschland")) return "DE";
            if (name.contains("österreich")) return "AT";
            if (name.contains("schweiz")) return "CH";
        }
        return hasText(venue.getCountry()) ? venue.getCountry().strip().toUpperCase() : null;
    }

    private static String drahtAddress(DrahtVenueDto venue) {
        if (hasText(venue.getAddress())) return venue.getAddress();
        return hasText(venue.getLocation()) ? venue.getLocation() : null;
    }

    private static void applyDrahtContact(Competition comp, DrahtVenueDto venue) {
        if (venue.getContacts() == null || venue.getContacts().isEmpty()) return;
        DrahtContactDto drahtContact = venue.getContacts().getFirst();
        if (!hasText(drahtContact.getName()) && !hasText(drahtContact.getEmail())) return;
        Competition.ContactInfo contact = new Competition.ContactInfo();
        contact.setContactName(drahtContact.getName());
        contact.setContactEmail(drahtContact.getEmail());
        comp.setContact(contact);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    @Transactional
    public void updateResultsUrlPart(Long competitionId, String resultsUrlPart) {
        competitionRepository.findById(competitionId).ifPresent(comp -> {
            comp.setResultsUrlPart(resultsUrlPart);
            competitionRepository.save(comp);
            log.info("🔗 Stored results URL part '{}' for {}", resultsUrlPart, comp.getName());
        });
    }

    /**
     * Links every competition of the season to the competition its Draht venue {@code qualifiesTo},
     * by matching the referenced Draht id against {@link Competition#getDrahtId()}. Runs after all
     * events are upserted, since the target (e.g. the final) may only be created later in the run.
     * Competitions without a (resolvable) {@code qualifiesTo} keep their current link.
     */
    @Transactional
    public void linkQualifications(Season season, Map<Integer, DrahtVenueDto> venueMap) {
        List<Competition> comps = competitionRepository.findAllBySeason(season);
        Map<Integer, Competition> byDrahtId = comps.stream()
            .filter(c -> c.isActive() && c.getDrahtId() != null)
            .collect(Collectors.toMap(Competition::getDrahtId, Function.identity(), (a, b) -> a));

        List<Competition> changed = new ArrayList<>();
        for (Competition comp : comps) {
            if (comp.getDrahtId() == null) continue;
            DrahtVenueDto venue = venueMap.get(comp.getDrahtId());
            if (venue == null || venue.getQualifiesTo() == null || venue.getQualifiesTo().getId() == null) continue;

            Integer targetDrahtId = venue.getQualifiesTo().getId();
            Competition target = byDrahtId.get(targetDrahtId);
            if (target == null || target.getId().equals(comp.getId())) {
                log.debug("Qualification target {} of {} not found in season {}", targetDrahtId, comp.getName(), season.getId());
                continue;
            }

            if (!target.getUrlPart().equals(comp.getQualificationUrlPart())) {
                log.info("🔗 {} now qualifies to {}", comp.getName(), target.getName());
                comp.setQualificationUrlPart(target.getUrlPart());
                changed.add(comp);
            }
        }

        if (!changed.isEmpty()) {
            competitionRepository.saveAll(changed);
        }
    }

    /**
     * Soft deletes any active competitions in the DB that were not part of the current sync.
     */
    @Transactional
    public void deactivateMissingEvents(Season season, Set<Long> keptCompetitionIds) {
        List<Competition> existingComps = competitionRepository.findAllBySeason(season);
        boolean changesMade = false;

        for (Competition comp : existingComps) {
            // If it's active in the DB but wasn't in the API response
            if (comp.isActive() && !keptCompetitionIds.contains(comp.getId())) {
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
    private UpsertResult finish(Long competitionId, boolean active, CompetitionChangeSet changes) {
        if (changes != null && !changes.isEmpty()) {
            eventPublisher.publishEvent(new CompetitionChangedEvent(changes));
        }
        return new UpsertResult(competitionId, active, changes);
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