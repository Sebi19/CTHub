package org.cthub.backend.service.scraper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Season;
import org.cthub.backend.repository.CompetitionRepository;
import org.cthub.backend.repository.SeasonRepository;
import org.cthub.backend.service.scraper.dto.*;
import org.jsoup.Jsoup;
import org.springframework.cache.CacheManager;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScraperService {

    private static final double MAX_ALLOWED_COMPETITION_DROP = 0.20; // Max 20% drop allowed
    private static final int MIN_COMPETITIONS_FOR_SANITY = 10; // Only enforce ratio if we have >10 events

    private final FllHtmlParser parser;
    private final ScraperPersister persister;
    private final SeasonRepository seasonRepository;
    private final CompetitionRepository competitionRepository;

    private final CacheManager cacheManager;

    private static final String LOCATIONS_URL = "https://www.first-lego-league.org/de/austragungsorte";
    private static final String ROBOT_GAME_RESULTS_BASE_URL = "https://evaluation.hands-on-technology.org/de/rg-score/";
    private static final String AWARDS_RESULTS_BASE_URL = "https://evaluation.hands-on-technology.org/de/score/";

    // ==========================================
    // 1. FULL SYNC (Nightly) 🌙
    // ==========================================

    @Async
    public void runFullSync(boolean ignoreHashes) {
        log.info("🌒 STARTING FULL SYNC...");
        long start = System.currentTimeMillis();

        // 1. Get Active Season (or create default)
        Season season = seasonRepository.findByActiveTrue()
            .orElseGet(() -> seasonRepository.save(Season.builder()
                .id("2025-26") // Adjust logic as needed
                .name("Unearthed")
                .startYear(2025)
                .active(true)
                .build()));

        // 2. Sync The Overview List
        List<Competition> activeCompetitions = syncOverview(season, ignoreHashes);

        String finalUrlPart = activeCompetitions.stream().filter(c -> c.getType().equals(Competition.CompetitionType.FINAL)).findFirst().map(Competition::getUrlPart).orElse("");

        // 3. Sync Details for Each Competition
        int updatedCount = 0;
        for (Competition comp : activeCompetitions) {
            /*try {*/
                if (processSingleCompetition(comp, ignoreHashes, finalUrlPart)) {
                    updatedCount++;
                }
            /*} catch (Exception e) {
                log.error("❌ Failed to process competition '{}': {}", comp.getName(), e.getMessage());
                // Continue loop - don't let one failure stop the night
            }*/
        }

        if (updatedCount > 0) {
            evictActiveSeasonCaches();
        }

        long duration = (System.currentTimeMillis() - start) / 1000;
        log.info("✅ FULL SYNC COMPLETE in {}s. Updated {} competitions.", duration, updatedCount);
    }

    // ==========================================
    // 2. QUICK SYNC (Hourly) ⚡
    // ==========================================

    @Async
    public void runQuickResultSync() {
        log.info("⚡ STARTING QUICK RESULT SYNC...");

        Season season = seasonRepository.findByActiveTrue().orElseThrow(() -> new IllegalStateException("No active season found for quick sync"));

        // Find competitions that happened (or are happening) but have no results yet
        List<Competition> pending = competitionRepository.findPendingResults(LocalDate.now(), season.getId());
        int foundCount = 0;

        log.info("⚡ Found {} competitions without results. Checking for updates...", pending.size());

        for (Competition comp : pending) {
            try {
                // Strategy: Only fetch if we find a valid result page
                boolean foundNewResults = false;

                // Case A: We already have a URL (from Detail page)
                if (comp.getResultsUrlPart() != null && !comp.getResultsUrlPart().isEmpty()) {
                    foundNewResults = checkAndScrapeResults(comp, comp.getResultsUrlPart());
                }
                // Case B: No URL yet? GUESS IT!
                else {
                    List<String> guesses = generatePossibleResultUrlParts(comp.getSeason(), comp.getUrlPart());
                    for (String guess : guesses) {
                        if (checkAndScrapeResults(comp, guess)) {
                            foundNewResults = true;
                            break; // Stop guessing
                        }
                    }
                }

                if (foundNewResults) foundCount++;

            } catch (Exception e) {
                log.error("Failed quick sync for {}: {}", comp.getName(), e.getMessage());
            }
        }

        if (foundCount > 0) {
            evictActiveSeasonCaches();
        }

        log.info("⚡ QUICK SYNC DONE. Found new results for {} events.", foundCount);
    }

    private boolean isPresent(String s) {
        return s != null && !s.isBlank();
    }


    @Async
    public void fetchOldSeasonData(String seasonId, boolean ignoreHashes, boolean skipWithHashes) {
        log.info("🌒 STARTING FULL SYNC for old season {}...", seasonId);
        long start = System.currentTimeMillis();

        // 1. Get Active Season (or create default)
        Season season = seasonRepository.findById(seasonId).orElseThrow(() -> new IllegalStateException("Season " + seasonId + " not found"));

        List<Competition> activeCompetitions = competitionRepository.findAllBySeason(season);

        String finalUrlPart = activeCompetitions.stream().filter(c -> c.getType().equals(Competition.CompetitionType.FINAL)).findFirst().map(Competition::getUrlPart).orElse("");

        // 3. Sync Details for Each Competition
        int updatedCount = 0;
        for (Competition comp : activeCompetitions) {
            if (skipWithHashes && isPresent(comp.getDetailHash())) {
                if (!comp.isResultsAvailable() || (isPresent(comp.getAwardsHash()) && isPresent(comp.getRobotGameHash()))) {
                    log.info("⏭️ Skipping {} because it already has hashes and skipWithHashes=true", comp.getName());
                    continue;
                }
            }

            /*try {*/
            if (processSingleCompetition(comp, ignoreHashes, finalUrlPart)) {
                updatedCount++;
            }
            /*} catch (Exception e) {
                log.error("❌ Failed to process competition '{}': {}", comp.getName(), e.getMessage());
                // Continue loop - don't let one failure stop the night
            }*/
        }

        long duration = (System.currentTimeMillis() - start) / 1000;
        log.info("✅ FULL SYNC for season {} COMPLETE in {}s. Updated {} competitions.", seasonId, duration, updatedCount);
    }

    @Async
    public void syncSingleCompetition(String seasonId, String urlPart, boolean ignoreHashes) {
        log.info("🔍 Starting single competition sync for season {}, competition {}...", seasonId, urlPart);
        long start = System.currentTimeMillis();

        Competition comp = competitionRepository.findByUrlPartAndSeasonId(urlPart, seasonId)
            .orElseThrow(() -> new IllegalStateException("Competition with URL part " + urlPart + " not found in season " + seasonId));


        boolean updated = processSingleCompetition(comp, ignoreHashes, null);

        if (updated) {
            evictActiveSeasonCaches();
            log.info("✅ Single competition sync COMPLETE for {} in {}s.", comp.getName(), (System.currentTimeMillis() - start) / 1000);
        } else {
            log.info("✅ Single competition sync for {}: No changes detected. Completed in {}s.", comp.getName(), (System.currentTimeMillis() - start) / 1000);
        }
    }

    // ==========================================
    // 3. CORE LOGIC (The "Brain") 🧠
    // ==========================================

    /**
     * @return true if any data was updated in the DB
     */
    private boolean processSingleCompetition(Competition comp, boolean ignoreHashes, String finalUrlPart) {
        log.info("🔍 Processing competition: {}", comp.getName());
        boolean dataChanged = false;

        String regionalCountry = null;

        if (comp.getType().equals(Competition.CompetitionType.REGIONAL)) {
            regionalCountry = comp.getCountry();
        }

        // --- STEP 1: DETAILS & TEAMS ---
        String detailHtml = fetchOrNull(generateDetailUrl(comp));
        ScrapedEventDetailsDto detailsDto = null;

        if (detailHtml != null) {
            String newDetailHash = parser.computeDetailHash(detailHtml);

            // HASH CHECK 🛑
            if (ignoreHashes || !newDetailHash.equals(comp.getDetailHash())) {
                log.info("📝 Parsing Details for: {}", comp.getName());
                ScrapedEventDetailsDto candidateDto = parser.parseEventPage(detailHtml, regionalCountry);

                boolean suspiciousParsing = candidateDto.getTeams().isEmpty() && comp.getRegisteredTeamCount() > 0;

                if (suspiciousParsing) {
                    log.error("⛔ SANITY CHECK FAILED for {}: Overview says {} teams, but parsed 0. Skipping update.",
                        comp.getName(), comp.getRegisteredTeamCount());
                    // We DO NOT set dataChanged = true. We silently skip this update.
                } else {
                    // All good, accept the data
                    log.info("📝 Parsing Details for: {}", comp.getName());
                    detailsDto = candidateDto;
                    // Fix qualification URL
                    if (finalUrlPart != null && !finalUrlPart.isEmpty()) {
                        if (comp.getType().equals(Competition.CompetitionType.REGIONAL)) {
                            if (detailsDto.getQualificationUrlPart().equals(finalUrlPart)) {
                                detailsDto.setQualificationUrlPart(null); // Clear it - we don't want regionals linking to the final
                            }
                        } else if (comp.getType().equals(Competition.CompetitionType.QUALIFICATION)) {
                            detailsDto.setQualificationUrlPart(finalUrlPart); // Ensure qualification competitions always links to the final
                        } else {
                            detailsDto.setQualificationUrlPart(null); // Clear it - only qualification competitions should link to the final
                        }
                    }
                    detailsDto.setContentHash(newDetailHash);
                    dataChanged = true;
                }
            }
        }

        // --- STEP 2: RESULTS (Robot Game & Awards) ---
        // Determine Results URL: Use the one from DTO (freshly discovered) or fallback to DB
        String resultsUrlPart = (detailsDto != null && detailsDto.getResultsUrlPart() != null)
            ? detailsDto.getResultsUrlPart()
            : comp.getResultsUrlPart();

        ScrapedResultsDto results = scrapeResults(comp, resultsUrlPart, ignoreHashes);
        if (results.hasChanges()) {
            dataChanged = true;
        }

        // --- STEP 3: PERSIST (Unified Transaction) ---
        if (dataChanged) {
            log.info("💾 Persisting updates for: {}", comp.getName());
            persister.updateCompetition(comp, detailsDto, results.robotGame(), results.awards());
            return true;
        }
        return false;
    }

    /**
     * Scrapes only the evaluation pages (robot game & awards) of a competition, using its stored
     * {@code resultsUrlPart}. Pages whose hash is unchanged are left out of the result.
     */
    public ScrapedResultsDto scrapeChangedResults(Competition comp) {
        return scrapeResults(comp, comp.getResultsUrlPart(), false);
    }

    /** Like {@link #scrapeChangedResults(Competition)}, but at a results URL part that isn't stored (yet). */
    public ScrapedResultsDto scrapeChangedResults(Competition comp, String resultsUrlPart) {
        // Usually a guess, so a missing page is expected and not worth a warning
        return scrapeResults(comp, resultsUrlPart, false, true);
    }

    public void persistResults(Competition comp, ScrapedResultsDto results) {
        if (!results.hasChanges()) return;
        log.info("💾 Persisting results for: {}", comp.getName());
        persister.updateCompetition(comp, null, results.robotGame(), results.awards());
    }

    private ScrapedResultsDto scrapeResults(Competition comp, String resultsUrlPart, boolean ignoreHashes) {
        return scrapeResults(comp, resultsUrlPart, ignoreHashes, false);
    }

    private ScrapedResultsDto scrapeResults(Competition comp, String resultsUrlPart, boolean ignoreHashes, boolean quiet) {
        if (!isPresent(resultsUrlPart)) return new ScrapedResultsDto(null, null);

        ScrapedRobotGameResultsDto robotGameDto = null;
        ScrapedAwardsAndRanksDto awardsDto = null;

        // A. Robot Game
        String robotGameResultsHtml = fetchOrNull(ROBOT_GAME_RESULTS_BASE_URL + resultsUrlPart, quiet);

        if (robotGameResultsHtml != null) {
            String newRgHash = parser.computeRobotGameHash(robotGameResultsHtml);
            if (!newRgHash.isEmpty() && (ignoreHashes || !newRgHash.equals(comp.getRobotGameHash()))) {
                log.info("🤖 Parsing Scores for: {}", comp.getName());
                robotGameDto = parser.parseRobotGameResults(robotGameResultsHtml);
                robotGameDto.setContentHash(newRgHash);
            }
        }

        // B. Awards
        String awardsResultsHtml = fetchOrNull(AWARDS_RESULTS_BASE_URL + resultsUrlPart, quiet);

        if (awardsResultsHtml != null) {
            String newAwardsHash = parser.computeAwardsHash(awardsResultsHtml);
            if (!newAwardsHash.isEmpty() && (ignoreHashes || !newAwardsHash.equals(comp.getAwardsHash()))) {
                log.info("🏆 Parsing Awards for: {}", comp.getName());
                awardsDto = parser.parseAwardResults(awardsResultsHtml);
                awardsDto.setContentHash(newAwardsHash);
            }
        }

        return new ScrapedResultsDto(robotGameDto, awardsDto);
    }

    private List<Competition> syncOverview(Season season, boolean ignoreHashes) {
        return syncOverview(season, ignoreHashes, LOCATIONS_URL);
    }

    public List<Competition> syncOverview(Season season, boolean ignoreHashes, String locationsUrl) {
        String html = fetchOrNull(locationsUrl);
        if (html == null) return new ArrayList<>();

        String newHash = parser.computeOverviewHash(html);

        // HASH CHECK 🛑
        if (!ignoreHashes && newHash.equals(season.getOverviewHash())) {
            log.info("🌍 Overview Page Unchanged. Skipping list parse.");
            return competitionRepository.findAllBySeason(season);
        }

        log.info("🌍 Overview Changed! syncing competition list...");
        List<ScrapedEventOverviewDto> dtos = parser.parseCompetitionsList(html, season);

        long currentCount = competitionRepository.countBySeasonAndActiveTrue(season);
        if (currentCount > MIN_COMPETITIONS_FOR_SANITY) {
            // If we parse significantly fewer competitions than we have active in DB
            if (dtos.size() < currentCount * (1.0 - MAX_ALLOWED_COMPETITION_DROP)) {
                log.error("⛔ SANITY CHECK FAILED: Scraper found {} events, but DB has {}. Drop > 20%. ABORTING SYNC.",
                    dtos.size(), currentCount);
                // Return existing to prevent damage, effectively cancelling the update
                return competitionRepository.findAllBySeason(season);
            }
        }

        List<Competition> active = persister.syncCompetitionsFromOverview(season, dtos);

        // Update Season Hash
        season.setOverviewHash(newHash);
        seasonRepository.save(season);

        return active;
    }

    private boolean checkAndScrapeResults(Competition comp, String urlPart) {
        String fullUrl = AWARDS_RESULTS_BASE_URL + urlPart;

        // 1. Check if page exists (Lightweight)
        // Note: You can optimize this with a HEAD request if needed
        String html = fetchOrNull(fullUrl);

        if (html != null && !parser.computeAwardsHash(html).isEmpty()) { // Add this helper to Parser!
            log.info("🎉 Found new results for {} at {}", comp.getName(), urlPart);

            // 2. If valid, trigger the full parse logic for this competition
            // We temporarily set the URL part on the object so processSingleCompetition uses it
            comp.setResultsUrlPart(urlPart);
            processSingleCompetition(comp, false, null);
            return true;
        }
        return false;
    }

    // ==========================================
    // 4. HELPERS 🛠️
    // ==========================================

    private String fetchOrNull(String url) {
        return fetchOrNull(url, false);
    }

    private String fetchOrNull(String url, boolean quiet) {
        try {
            return Jsoup.connect(url)
                .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) ChallengeTeamHub/1.0")
                .timeout(30000)
                .get()
                .outerHtml();
        } catch (IOException e) {
            // Log warning but return null (don't crash the scraper)
            if (quiet) log.debug("Could not fetch {}: {}", url, e.getMessage());
            else log.warn("⚠️ Could not fetch {}: {}", url, e.getMessage());
            return null;
        }
    }

    private String generateDetailUrl(Competition comp) {
        String seasonPart = getSeasonUrlPart(comp.getSeason());
        return "https://www.first-lego-league.org/de/" + seasonPart + "/" + comp.getUrlPart();
    }

    private String getSeasonUrlPart(Season season) {
        int startYear = season.getStartYear();
        return String.format("challenge-%d-%02d", startYear, (startYear + 1) % 100);
    }

    private List<String> generatePossibleResultUrlParts(Season season, String eventUrlPart) {
        String fullUrl = getSeasonUrlPart(season) + "-" + eventUrlPart;
        List<String> candidates = new ArrayList<>();
        fullUrl = fullUrl.replace(".", "").replace("---", "-");
        candidates.add(fullUrl); // Standard

        // Lazy ASCII variant (schwaebisch -> schwabisch)
        if (fullUrl.contains("ae") || fullUrl.contains("ue") || fullUrl.contains("oe")) {
            candidates.add(fullUrl
                .replace("ae", "a")
                .replace("ue", "u")
                .replace("oe", "o"));
        }
        return candidates;
    }

    public void evictActiveSeasonCaches() {
        if (cacheManager.getCache("globalLeaderboardActiveSeason") != null) {
            cacheManager.getCache("globalLeaderboardActiveSeason").clear();
        }
    }
}