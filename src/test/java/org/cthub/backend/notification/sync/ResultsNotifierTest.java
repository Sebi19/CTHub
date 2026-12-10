package org.cthub.backend.notification.sync;

import org.cthub.backend.follow.FollowService;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Nomination;
import org.cthub.backend.model.Place;
import org.cthub.backend.model.RobotGameResult;
import org.cthub.backend.model.Season;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.notification.NotificationRequest;
import org.cthub.backend.notification.NotificationService;
import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.repository.CompetitionRepository;
import org.cthub.backend.repository.NominationRepository;
import org.cthub.backend.repository.PlaceRepository;
import org.cthub.backend.repository.RobotGameResultRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ResultsNotifierTest {

    private static final long COMP_ID = 1L;

    @Mock
    private CompetitionRepository competitionRepository;
    @Mock
    private PlaceRepository placeRepository;
    @Mock
    private RobotGameResultRepository robotGameResultRepository;
    @Mock
    private NominationRepository nominationRepository;
    @Mock
    private FollowService followService;
    @Mock
    private NotificationService notificationService;

    private final SeasonTeam rangers = team(100L, "Robo Rangers");
    private final SeasonTeam crafters = team(101L, "Code Crafters");
    private final SeasonTeam busters = team(102L, "Byte Busters");

    private ResultsNotifier notifier(boolean enabled) {
        return new ResultsNotifier(competitionRepository, placeRepository, robotGameResultRepository,
            nominationRepository, followService, notificationService, enabled);
    }

    private void givenResults() {
        Competition comp = Competition.builder()
            .id(COMP_ID).name("Weinviertel").urlPart("weinviertel")
            .season(Season.builder().id("2025-2026").startYear(2025).build())
            .build();
        when(competitionRepository.findById(COMP_ID)).thenReturn(Optional.of(comp));
        when(placeRepository.findAllByCompetitionId(COMP_ID)).thenReturn(List.of(
            Place.builder().seasonTeam(rangers).place(1).advancing(true).build(),
            Place.builder().seasonTeam(crafters).place(2).build(),
            Place.builder().seasonTeam(busters).place(3).build()));
        when(robotGameResultRepository.findAllByCompetitionId(COMP_ID)).thenReturn(List.of(
            RobotGameResult.builder().seasonTeam(busters).rank(1).build()));
        when(nominationRepository.findAllByCompetitionId(COMP_ID)).thenReturn(List.of(
            Nomination.builder().seasonTeam(rangers).category(Nomination.AwardCategory.CHAMPION).isAwardWinner(true).build(),
            Nomination.builder().seasonTeam(busters).category(Nomination.AwardCategory.RESEARCH).isAwardWinner(true).build(),
            Nomination.builder().seasonTeam(crafters).category(Nomination.AwardCategory.COACHING).isAwardWinner(false).build()));
    }

    @Test
    void competitionFollowersGetThePodiumAndTeamFollowersOnlyTheirTeam() {
        givenResults();
        when(followService.competitionFollowers(COMP_ID)).thenReturn(Set.of(1L));
        when(followService.teamFollowers(any())).thenReturn(Map.of(1L, Set.of(102L), 2L, Set.of(102L)));

        notifier(true).notifyResults(COMP_ID, true);

        ArgumentCaptor<NotificationRequest> requests = ArgumentCaptor.forClass(NotificationRequest.class);
        ArgumentCaptor<Collection<Long>> recipients = ArgumentCaptor.forClass(Collection.class);
        verify(notificationService, times(2)).notify(requests.capture(), recipients.capture());

        NotificationRequest full = requests.getAllValues().get(0);
        assertThat(full.type()).isEqualTo(NotificationType.EVENT_RESULTS);
        assertThat(full.link()).isEqualTo("/competition/2025-2026/weinviertel?tab=awards");
        assertThat(full.params())
            .containsEntry("kind", "PUBLISHED")
            .containsEntry("scope", "FULL")
            .containsEntry("podium0Name", "Robo Rangers")
            .containsEntry("podium2Name", "Byte Busters")
            .containsEntry("team0Name", "Byte Busters")
            .containsEntry("team0Place", "3")
            .containsEntry("team0RobotGameRank", "1")
            .containsEntry("team0Awards", "RESEARCH");
        assertThat(recipients.getAllValues().get(0)).containsExactly(1L);

        NotificationRequest teamOnly = requests.getAllValues().get(1);
        assertThat(teamOnly.params())
            .containsEntry("scope", "TEAM")
            .containsEntry("team0Name", "Byte Busters")
            .doesNotContainKey("podium0Name");
        assertThat(recipients.getAllValues().get(1)).containsExactly(2L);
    }

    @Test
    void championTrophyIsExpressedByThePlaceOnly() {
        givenResults();
        when(followService.competitionFollowers(COMP_ID)).thenReturn(Set.of());
        when(followService.teamFollowers(any())).thenReturn(Map.of(5L, Set.of(100L)));

        notifier(true).notifyResults(COMP_ID, false);

        ArgumentCaptor<NotificationRequest> request = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationService).notify(request.capture(), any());
        assertThat(request.getValue().params())
            .containsEntry("kind", "UPDATED")
            .containsEntry("team0Place", "1")
            .containsEntry("team0Advancing", "true")
            .doesNotContainKey("team0Awards");
    }

    @Test
    void killSwitchSkipsEverything() {
        notifier(false).notifyResults(COMP_ID, true);

        verifyNoInteractions(competitionRepository, followService, notificationService);
    }

    @Test
    void nothingIsSentWithoutMatchedResults() {
        when(competitionRepository.findById(COMP_ID)).thenReturn(Optional.of(Competition.builder().id(COMP_ID).build()));
        when(placeRepository.findAllByCompetitionId(COMP_ID)).thenReturn(List.of());
        when(robotGameResultRepository.findAllByCompetitionId(COMP_ID)).thenReturn(List.of());
        when(nominationRepository.findAllByCompetitionId(COMP_ID)).thenReturn(List.of());

        notifier(true).notifyResults(COMP_ID, true);

        verify(notificationService, never()).notify(any(), any());
    }

    private static SeasonTeam team(long id, String name) {
        SeasonTeam team = new SeasonTeam();
        team.setId(id);
        team.setName(name);
        return team;
    }
}
