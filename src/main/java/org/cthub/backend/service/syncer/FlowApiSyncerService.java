package org.cthub.backend.service.syncer;

import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Season;
import org.cthub.backend.notification.sync.NewEventNotifier;
import org.cthub.backend.repository.CompetitionRepository;
import org.cthub.backend.repository.SeasonRepository;
import org.cthub.backend.service.scraper.dto.ScrapedResultsDto;
import org.cthub.backend.service.syncer.dto.DrahtVenueDto;
import org.cthub.backend.service.syncer.dto.DrahtVenuesResponseDto;
import org.cthub.backend.service.syncer.dto.FlowEventLinkDto;
import org.cthub.backend.service.syncer.dto.FlowEventLinksResponseDto;
import org.cthub.backend.service.syncer.dto.FlowPublicInfoDto;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
public class FlowApiSyncerService {

    private final RestClient flowClient;
    private final RestClient drahtClient;
    private final FlowApiPersister persister;
    private final SeasonRepository seasonRepository;
    private final CompetitionRepository competitionRepository;
    private final ResultsSyncService resultsSyncService;
    private final NewEventNotifier newEventNotifier;

    public FlowApiSyncerService(FlowApiPersister persister,
                                SeasonRepository seasonRepository,
                                CompetitionRepository competitionRepository,
                                ResultsSyncService resultsSyncService,
                                NewEventNotifier newEventNotifier) {
        this.flowClient = RestClient.builder().baseUrl("https://flow.hands-on-technology.org/api").build();
        this.drahtClient = RestClient.builder().baseUrl("https://draht.hands-on-technology.org/custom/handson/api_proxy.php/handson/node/public").build();
        this.persister = persister;
        this.seasonRepository = seasonRepository;
        this.competitionRepository = competitionRepository;
        this.resultsSyncService = resultsSyncService;
        this.newEventNotifier = newEventNotifier;
    }

    /**
     * Draht's venue list is the source of truth for which competitions exist: unlike Flow it also
     * contains events that have no Flow page yet (e.g. qualifications), and Flow additionally lists
     * test/internal events. Flow's event links only enrich venues with a slug, the Flow id and
     * (via public info) the registered teams.
     */
    @Async
    public void syncActiveSeason() {
        log.info("🚀 Starting API Sync for current season...");

        Season activeSeason = seasonRepository.findByActiveTrue()
            .orElseThrow(() -> new IllegalStateException("No active season found in DB for sync."));

        // Without either list we can't tell a removed event from a failed request, so nothing is touched.
        List<DrahtVenueDto> venues = fetchVenues();
        Map<Integer, FlowEventLinkDto> linksByDrahtId = fetchEventLinksByDrahtId();
        if (venues.isEmpty() || linksByDrahtId.isEmpty()) {
            log.error("❌ Aborting API Sync: Draht returned {} venues, Flow {} event links.", venues.size(), linksByDrahtId.size());
            return;
        }

        Set<Long> keptCompetitionIds = new HashSet<>();
        int successCount = 0;
        int resultsCount = 0;

        for (DrahtVenueDto venue : venues) {
            FlowEventLinkDto link = linksByDrahtId.get(venue.getId());
            if (!isRelevant(activeSeason, venue, link)) continue;

            try {
                UpsertResult result = syncVenue(activeSeason, venue, link);
                if (!result.active()) continue;

                keptCompetitionIds.add(result.competitionId());
                successCount++;

                // Results (teams are already fresh from the upsert above)
                if (syncResults(result.competitionId())) {
                    resultsCount++;
                }
            } catch (Exception e) {
                log.error("❌ Failed to sync Draht venue {} ({}): {}", venue.getId(), venue.getName(), e.getMessage());
                // A transient failure must not deactivate the competition
                competitionRepository.findAllByDrahtIdAndSeasonId(venue.getId(), activeSeason.getId())
                    .forEach(c -> keptCompetitionIds.add(c.getId()));
            }
        }

        if (successCount == 0) {
            log.error("❌ No venue of season {} could be synced, skipping deactivation.", activeSeason.getId());
            return;
        }

        persister.deactivateMissingEvents(activeSeason, keptCompetitionIds);
        persister.linkQualifications(activeSeason, venues.stream()
            .collect(Collectors.toMap(DrahtVenueDto::getId, v -> v, (v1, v2) -> v1)));
        newEventNotifier.notifyPending(activeSeason);

        if (resultsCount > 0) {
            resultsSyncService.evictResultCaches();
        }

        log.info("✅ API Sync Complete. Successfully synced {} events, new results for {}.", successCount, resultsCount);
    }

    /**
     * Quick sync for started events without results. When new results are found, the event is
     * first re-synced so that late-registered teams can be matched to the results.
     */
    @Async
    public void runQuickResultSync() {
        log.info("⚡ STARTING QUICK RESULT SYNC...");

        Season season = seasonRepository.findByActiveTrue()
            .orElseThrow(() -> new IllegalStateException("No active season found for quick sync"));

        List<Competition> pending = competitionRepository.findPendingResults(LocalDate.now(), season.getId())
            .stream()
            .filter(Competition::isActive)
            .toList();
        log.info("⚡ Found {} competitions without results. Checking for updates...", pending.size());

        Map<Integer, DrahtVenueDto> venueMap = null;
        Map<Integer, FlowEventLinkDto> linksByDrahtId = null;
        int foundCount = 0;

        for (Competition comp : pending) {
            try {
                Optional<ScrapedResultsDto> results = resultsSyncService.checkForNewResults(comp);
                if (results.isEmpty()) continue;

                log.info("🎉 Found new results for {}", comp.getName());
                Competition target = comp;
                if (comp.getDrahtId() != null) {
                    try {
                        if (venueMap == null) {
                            venueMap = fetchVenues().stream()
                                .collect(Collectors.toMap(DrahtVenueDto::getId, v -> v, (v1, v2) -> v1));
                            linksByDrahtId = fetchEventLinksByDrahtId();
                        }
                        DrahtVenueDto venue = venueMap.get(comp.getDrahtId());
                        FlowEventLinkDto link = linksByDrahtId.get(comp.getDrahtId());
                        // Only refresh while both sources still know the event, otherwise keep it as is
                        if (venue != null && link != null) {
                            syncVenue(season, venue, link);
                            target = competitionRepository.findById(comp.getId()).orElse(comp);
                        }
                    } catch (Exception e) {
                        log.warn("⚠️ Could not refresh {} before persisting results: {}", comp.getName(), e.getMessage());
                    }
                }

                resultsSyncService.persistResults(target, results.get());
                foundCount++;
            } catch (Exception e) {
                log.error("Failed quick sync for {}: {}", comp.getName(), e.getMessage());
            }
        }

        if (foundCount > 0) {
            resultsSyncService.evictResultCaches();
        }

        log.info("⚡ QUICK SYNC DONE. Found new results for {} events.", foundCount);
    }

    private boolean syncResults(Long competitionId) {
        Optional<Competition> comp = competitionRepository.findById(competitionId);
        if (comp.isEmpty()) return false;

        Optional<ScrapedResultsDto> results = resultsSyncService.checkForNewResults(comp.get());
        if (results.isEmpty()) return false;

        resultsSyncService.persistResults(comp.get(), results.get());
        return true;
    }

    private static final Pattern AT_HOME_PATTERN = Pattern.compile("zu[\\s_-]?hause");

    /** Only FLL Challenge competitions of the active season, without the "Zu Hause" (at home) pseudo-events. */
    static boolean isRelevant(Season season, DrahtVenueDto venue, FlowEventLinkDto link) {
        if (venue.getId() == null || venue.getName() == null || venue.getName().isBlank()) return false;
        if (!"challenge".equalsIgnoreCase(venue.getProgram())) return false;

        // Must not match real places like Rocken*hause*n
        if (AT_HOME_PATTERN.matcher(venue.getName().toLowerCase()).find()) return false;
        if (link != null && link.getSlug() != null && AT_HOME_PATTERN.matcher(link.getSlug().toLowerCase()).find()) return false;

        LocalDate date = parseDate(venue.getDate());
        if (date != null) {
            // Seasons run from August to July
            LocalDate seasonStart = LocalDate.of(season.getStartYear(), 8, 1);
            LocalDate seasonEnd = LocalDate.of(season.getStartYear() + 1, 7, 31);
            if (date.isBefore(seasonStart) || date.isAfter(seasonEnd)) {
                log.info("Skipping Draht venue {} ({}) on {} as it is outside of season {}.",
                    venue.getId(), venue.getName(), date, season.getId());
                return false;
            }
        }
        return true;
    }

    /** Fetches Flow's public info for linked venues (teams, address, contact) and upserts the competition. */
    private UpsertResult syncVenue(Season season, DrahtVenueDto venue, FlowEventLinkDto link) {
        FlowPublicInfoDto publicInfo = null;
        if (link != null) {
            try {
                publicInfo = flowClient.get().uri("/publish/public-information/{flowId}", link.getEventId())
                    .retrieve().body(FlowPublicInfoDto.class);
            } catch (Exception e) {
                // Sometimes this endpoint fails or returns 404 if teams aren't published.
                // We catch it here so we can still save the event with Venue data!
                log.debug("Public info not available yet for {}", venue.getName());
            }
        }
        return persister.upsertCompetition(season, venue, link, publicInfo);
    }

    private List<DrahtVenueDto> fetchVenues() {
        DrahtVenuesResponseDto response = drahtClient.get()
            .uri(b -> b.path("/venues").queryParam("types", "regio,quali,final").build())
            .retrieve()
            .body(DrahtVenuesResponseDto.class);
        return response != null && response.getData() != null ? response.getData() : List.of();
    }

    /** Draht venue id -> Flow event. Each Flow event lists the Draht venues of all its programs (and past seasons). */
    private Map<Integer, FlowEventLinkDto> fetchEventLinksByDrahtId() {
        FlowEventLinksResponseDto response = flowClient.get().uri("/public/event-links").retrieve().body(FlowEventLinksResponseDto.class);
        if (response == null || response.getData() == null) return Map.of();

        Map<Integer, FlowEventLinkDto> byDrahtId = new HashMap<>();
        for (FlowEventLinkDto link : response.getData()) {
            if (link.getEventId() == null || link.getDrahtIds() == null) continue;
            for (Integer drahtId : link.getDrahtIds()) {
                FlowEventLinkDto previous = byDrahtId.putIfAbsent(drahtId, link);
                if (previous != null) {
                    log.warn("Draht venue {} is linked to multiple Flow events ({}, {}), using {}.",
                        drahtId, previous.getSlug(), link.getSlug(), previous.getSlug());
                }
            }
        }
        return byDrahtId;
    }

    private static LocalDate parseDate(String date) {
        if (date == null || date.isBlank()) return null;
        try {
            return LocalDate.parse(date.strip());
        } catch (Exception e) {
            return null;
        }
    }
}
