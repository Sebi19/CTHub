package org.cthub.backend.service.syncer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.model.Competition;
import org.cthub.backend.service.scraper.ScraperService;
import org.cthub.backend.service.scraper.dto.ScrapedResultsDto;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Results part of the sync: resolves a competition's results page via handson.tools and scrapes
 * the evaluation pages (robot game & awards), reusing the scraper's hash checks.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResultsSyncService {

    private final ResultsLinkClient resultsLinkClient;
    private final FlowApiPersister flowApiPersister;
    private final ScraperService scraperService;

    /**
     * Resolves the results URL part if missing (storing it on the entity and in the DB), then scrapes
     * the evaluation pages.
     *
     * @return the new or changed results, or empty if there is nothing new
     */
    public Optional<ScrapedResultsDto> checkForNewResults(Competition comp) {
        if (resolveResultsUrlPart(comp).isEmpty()) return Optional.empty();

        ScrapedResultsDto results = scraperService.scrapeChangedResults(comp);
        return results.hasChanges() ? Optional.of(results) : Optional.empty();
    }

    public void persistResults(Competition comp, ScrapedResultsDto results) {
        scraperService.persistResults(comp, results);
    }

    public void evictResultCaches() {
        scraperService.evictActiveSeasonCaches();
    }

    private Optional<String> resolveResultsUrlPart(Competition comp) {
        if (hasText(comp.getResultsUrlPart())) return Optional.of(comp.getResultsUrlPart());
        // Results can't be published before the event has started
        if (comp.getFlowId() == null || comp.getDate() == null || comp.getDate().isAfter(LocalDate.now())) {
            return Optional.empty();
        }

        Optional<String> urlPart = resultsLinkClient.findChallengeResultsUrlPart(comp.getFlowId());
        urlPart.ifPresent(part -> {
            flowApiPersister.updateResultsUrlPart(comp.getId(), part);
            comp.setResultsUrlPart(part);
        });
        return urlPart;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
