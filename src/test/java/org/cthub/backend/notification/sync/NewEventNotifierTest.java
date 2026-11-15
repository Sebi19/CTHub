package org.cthub.backend.notification.sync;

import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Season;
import org.cthub.backend.notification.NewEventAlertRepository;
import org.cthub.backend.notification.NotificationRequest;
import org.cthub.backend.notification.NotificationService;
import org.cthub.backend.notification.model.NewEventAlert;
import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.notification.params.NewEventParams;
import org.cthub.backend.repository.CompetitionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NewEventNotifierTest {

    @Mock
    private CompetitionRepository competitionRepository;
    @Mock
    private NewEventAlertRepository alertRepository;
    @Mock
    private NotificationService notificationService;

    private Season season;

    @BeforeEach
    void setUp() {
        season = new Season();
        season.setId("2025-2026");
    }

    private Competition competition(long id, String name, String urlPart, String country, Competition.CompetitionType type) {
        return Competition.builder()
            .id(id)
            .season(season)
            .name(name)
            .urlPart(urlPart)
            .country(country)
            .type(type)
            .date(LocalDate.of(2026, 1, 16))
            .flowId(1000)
            .active(true)
            .build();
    }

    private NewEventAlert alert(long userId, List<String> countries, List<String> stages) {
        return NewEventAlert.builder().userId(userId).enabled(true).countries(countries).stages(stages).build();
    }

    @Test
    void singleMatchSendsSingleShapeNotificationAndMarksCompetition() {
        NewEventNotifier notifier = new NewEventNotifier(competitionRepository, alertRepository, notificationService, true);
        Competition comp = competition(1L, "Weinviertel", "weinviertel", "AT", Competition.CompetitionType.REGIONAL);
        when(competitionRepository.findPendingNewEventAlerts("2025-2026")).thenReturn(List.of(comp));
        when(alertRepository.findByEnabledTrue()).thenReturn(List.of(alert(10L, List.of(), List.of())));

        notifier.notifyPending(season);

        ArgumentCaptor<NotificationRequest> requestCaptor = ArgumentCaptor.forClass(NotificationRequest.class);
        ArgumentCaptor<Collection<Long>> recipientsCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(notificationService).notify(requestCaptor.capture(), recipientsCaptor.capture());

        NotificationRequest request = requestCaptor.getValue();
        assertThat(request.type()).isEqualTo(NotificationType.NEW_EVENT);
        assertThat(request.link()).isEqualTo("/competition/2025-2026/weinviertel");
        assertThat(NewEventParams.fromParams(request.params()).isSingle()).isTrue();
        assertThat(recipientsCaptor.getValue()).containsExactly(10L);
        assertThat(comp.getNewEventNotifiedAt()).isNotNull();
    }

    @Test
    void multipleMatchesSendSummaryShapeWithFilteredLink() {
        NewEventNotifier notifier = new NewEventNotifier(competitionRepository, alertRepository, notificationService, true);
        Competition comp1 = competition(1L, "Weinviertel", "weinviertel", "AT", Competition.CompetitionType.REGIONAL);
        Competition comp2 = competition(2L, "Wien", "wien", "AT", Competition.CompetitionType.REGIONAL);
        when(competitionRepository.findPendingNewEventAlerts("2025-2026")).thenReturn(List.of(comp1, comp2));
        when(alertRepository.findByEnabledTrue()).thenReturn(List.of(alert(10L, List.of("AT"), List.of("REGIONAL"))));

        notifier.notifyPending(season);

        ArgumentCaptor<NotificationRequest> requestCaptor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationService).notify(requestCaptor.capture(), anyCollection());

        NotificationRequest request = requestCaptor.getValue();
        NewEventParams params = NewEventParams.fromParams(request.params());
        assertThat(params.isSingle()).isFalse();
        assertThat(params.count()).isEqualTo(2);
        assertThat(request.link()).isEqualTo("/competitions/2025-2026?country=AT&type=REGIONAL");
    }

    @Test
    void nonMatchingAlertIsNotNotifiedButCompetitionIsStillMarked() {
        NewEventNotifier notifier = new NewEventNotifier(competitionRepository, alertRepository, notificationService, true);
        Competition comp = competition(1L, "Weinviertel", "weinviertel", "AT", Competition.CompetitionType.REGIONAL);
        when(competitionRepository.findPendingNewEventAlerts("2025-2026")).thenReturn(List.of(comp));
        when(alertRepository.findByEnabledTrue()).thenReturn(List.of(alert(10L, List.of("DE"), List.of())));

        notifier.notifyPending(season);

        verify(notificationService, never()).notify(any(), anyCollection());
        assertThat(comp.getNewEventNotifiedAt()).isNotNull();
        verify(competitionRepository).saveAll(List.of(comp));
    }

    @Test
    void killSwitchOffStillMarksCompetitionsButNeverNotifies() {
        NewEventNotifier notifier = new NewEventNotifier(competitionRepository, alertRepository, notificationService, false);
        Competition comp = competition(1L, "Weinviertel", "weinviertel", "AT", Competition.CompetitionType.REGIONAL);
        when(competitionRepository.findPendingNewEventAlerts("2025-2026")).thenReturn(List.of(comp));

        notifier.notifyPending(season);

        verifyNoInteractions(notificationService);
        verify(alertRepository, never()).findByEnabledTrue();
        assertThat(comp.getNewEventNotifiedAt()).isNotNull();
    }

    @Test
    void noPendingCompetitionsDoesNothing() {
        NewEventNotifier notifier = new NewEventNotifier(competitionRepository, alertRepository, notificationService, true);
        when(competitionRepository.findPendingNewEventAlerts("2025-2026")).thenReturn(List.of());

        notifier.notifyPending(season);

        verifyNoInteractions(alertRepository, notificationService);
        verify(competitionRepository, never()).saveAll(any());
    }
}
