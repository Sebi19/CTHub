package org.cthub.backend.service.syncer;

import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Season;
import org.cthub.backend.notification.sync.ResultsNotifier;
import org.cthub.backend.service.scraper.ScraperService;
import org.cthub.backend.service.scraper.dto.ScrapedAwardsAndRanksDto;
import org.cthub.backend.service.scraper.dto.ScrapedResultsDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ResultsSyncServiceTest {

    private static final Season SEASON = Season.builder().id("2026-2027").startYear(2026).build();

    @Mock
    private ResultsLinkClient resultsLinkClient;
    @Mock
    private FlowApiPersister flowApiPersister;
    @Mock
    private ScraperService scraperService;
    @Mock
    private ResultsNotifier resultsNotifier;

    @InjectMocks
    private ResultsSyncService service;

    @Test
    void guessesFromUrlPartAndName() {
        Competition comp = Competition.builder().season(SEASON).urlPart("st.-poelten").name("St. Pölten").build();

        assertThat(ResultsSyncService.guessResultsUrlParts(comp)).containsExactly(
            "challenge-2026-27-st-poelten",
            "challenge-2026-27-st-polten");
    }

    @Test
    void skipsNumericUrlPartsButStillUsesTheName() {
        Competition comp = Competition.builder().season(SEASON).urlPart("4711").name("Graz Süd").build();

        assertThat(ResultsSyncService.guessResultsUrlParts(comp)).containsExactly("challenge-2026-27-graz-sud");
    }

    @Test
    void storesTheFirstGuessThatServesResults() {
        Competition comp = startedCompetition(LocalDate.now().minusDays(1));
        ScrapedResultsDto found = new ScrapedResultsDto(null, ScrapedAwardsAndRanksDto.builder().build());
        when(resultsLinkClient.findChallengeResultsUrlPart(7)).thenReturn(Optional.empty());
        when(scraperService.scrapeChangedResults(comp, "challenge-2026-27-chur")).thenReturn(found);

        assertThat(service.checkForNewResults(comp)).contains(found);
        verify(flowApiPersister).updateResultsUrlPart(1L, "challenge-2026-27-chur");
        assertThat(comp.getResultsUrlPart()).isEqualTo("challenge-2026-27-chur");
    }

    @Test
    void doesNotGuessLongAfterTheEvent() {
        Competition comp = startedCompetition(LocalDate.now().minusDays(ResultsSyncService.GUESS_WINDOW_DAYS + 1));
        when(resultsLinkClient.findChallengeResultsUrlPart(7)).thenReturn(Optional.empty());

        assertThat(service.checkForNewResults(comp)).isEmpty();
        verifyNoInteractions(scraperService, flowApiPersister);
    }

    @Test
    void doesNothingBeforeTheEvent() {
        Competition comp = startedCompetition(LocalDate.now().plusDays(1));

        assertThat(service.checkForNewResults(comp)).isEmpty();
        verifyNoInteractions(resultsLinkClient, scraperService, flowApiPersister);
    }

    @Test
    void notifiesAfterPersistingAndSwallowsNotificationFailures() {
        Competition comp = startedCompetition(LocalDate.now());
        ScrapedResultsDto results = new ScrapedResultsDto(null, ScrapedAwardsAndRanksDto.builder().build());
        doThrow(new IllegalStateException("boom")).when(resultsNotifier).notifyResults(1L, true);

        service.persistResults(comp, results);

        verify(scraperService).persistResults(comp, results);
        verify(resultsNotifier).notifyResults(1L, true);
    }

    private static Competition startedCompetition(LocalDate date) {
        return Competition.builder().id(1L).flowId(7).season(SEASON).urlPart("chur").name("Chur").date(date).build();
    }
}
