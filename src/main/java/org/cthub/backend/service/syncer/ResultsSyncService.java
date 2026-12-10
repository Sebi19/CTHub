package org.cthub.backend.service.syncer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.model.Competition;
import org.cthub.backend.notification.sync.ResultsNotifier;
import org.cthub.backend.service.scraper.ScraperService;
import org.cthub.backend.service.scraper.dto.ScrapedResultsDto;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Results part of the sync: resolves a competition's results page via handson.tools (falling back
 * to guessing its URL) and scrapes the evaluation pages (robot game & awards), reusing the
 * scraper's hash checks.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResultsSyncService {

    /**
     * How long after an event its results URL is still guessed. The results-links endpoint keeps
     * being asked afterwards, the guesses are only there to pick up results before it knows them.
     */
    static final int GUESS_WINDOW_DAYS = 14;

    private final ResultsLinkClient resultsLinkClient;
    private final FlowApiPersister flowApiPersister;
    private final ScraperService scraperService;
    private final ResultsNotifier resultsNotifier;

    /**
     * Resolves the results URL part if missing (storing it on the entity and in the DB), then scrapes
     * the evaluation pages.
     *
     * @return the new or changed results, or empty if there is nothing new
     */
    public Optional<ScrapedResultsDto> checkForNewResults(Competition comp) {
        if (!hasText(comp.getResultsUrlPart())) {
            // Results can't be published before the event has started
            if (comp.getDate() == null || comp.getDate().isAfter(LocalDate.now())) return Optional.empty();

            Optional<String> linked = comp.getFlowId() != null
                ? resultsLinkClient.findChallengeResultsUrlPart(comp.getFlowId())
                : Optional.empty();
            if (linked.isEmpty()) return guessResults(comp);
            storeResultsUrlPart(comp, linked.get());
        }

        ScrapedResultsDto results = scraperService.scrapeChangedResults(comp);
        return results.hasChanges() ? Optional.of(results) : Optional.empty();
    }

    /** Persists the results and notifies followers; a failing notification never undoes the results. */
    public void persistResults(Competition comp, ScrapedResultsDto results) {
        boolean firstPublication = !comp.isResultsAvailable();
        scraperService.persistResults(comp, results);
        try {
            resultsNotifier.notifyResults(comp.getId(), firstPublication);
        } catch (RuntimeException e) {
            log.error("Could not send EVENT_RESULTS notifications for competition {}.", comp.getId(), e);
        }
    }

    public void evictResultCaches() {
        scraperService.evictActiveSeasonCaches();
    }

    /**
     * The results-links endpoint sometimes lags behind the published results, so the usual URL
     * ({@code challenge-2026-27-chur}) is tried as well. A guess is only accepted if it actually
     * serves results.
     */
    private Optional<ScrapedResultsDto> guessResults(Competition comp) {
        LocalDate lastDay = comp.getEndDate() != null ? comp.getEndDate() : comp.getDate();
        if (lastDay.isBefore(LocalDate.now().minusDays(GUESS_WINDOW_DAYS))) return Optional.empty();

        for (String candidate : guessResultsUrlParts(comp)) {
            ScrapedResultsDto results = scraperService.scrapeChangedResults(comp, candidate);
            if (results.hasChanges()) {
                log.info("🔮 Guessed results URL part '{}' for {}", candidate, comp.getName());
                storeResultsUrlPart(comp, candidate);
                return Optional.of(results);
            }
        }
        return Optional.empty();
    }

    private void storeResultsUrlPart(Competition comp, String part) {
        flowApiPersister.updateResultsUrlPart(comp.getId(), part);
        comp.setResultsUrlPart(part);
    }

    /**
     * Candidates from the competition's URL part (e.g. {@code st.-poelten} -> {@code st-poelten} and
     * {@code st-polten}) and from its name ({@code St. Pölten} -> {@code st-polten}), each prefixed
     * with {@code challenge-<season>-}.
     */
    static List<String> guessResultsUrlParts(Competition comp) {
        Set<String> slugs = new LinkedHashSet<>();
        // A purely numeric URL part is the Draht id fallback, not a name
        if (hasText(comp.getUrlPart()) && !comp.getUrlPart().chars().allMatch(Character::isDigit)) {
            String fromUrlPart = slugify(comp.getUrlPart());
            slugs.add(fromUrlPart);
            slugs.add(fromUrlPart.replace("ae", "a").replace("oe", "o").replace("ue", "u"));
        }
        if (hasText(comp.getName())) {
            slugs.add(slugify(comp.getName()));
        }

        int startYear = comp.getSeason().getStartYear();
        String prefix = String.format("challenge-%d-%02d-", startYear, (startYear + 1) % 100);
        return slugs.stream().filter(s -> !s.isEmpty()).map(s -> prefix + s).toList();
    }

    /** Lowercase ASCII, diacritics dropped (ö -> o), any other run of characters turned into a single dash. */
    static String slugify(String text) {
        String ascii = Normalizer.normalize(text.toLowerCase(Locale.ROOT).replace("ß", "ss"), Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "");
        return ascii.replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
