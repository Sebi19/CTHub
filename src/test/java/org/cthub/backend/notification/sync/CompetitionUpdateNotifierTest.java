package org.cthub.backend.notification.sync;

import org.cthub.backend.follow.FollowService;
import org.cthub.backend.notification.NotificationRequest;
import org.cthub.backend.notification.NotificationService;
import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.notification.params.CompetitionUpdateParams;
import org.cthub.backend.service.syncer.change.CompetitionChangeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CompetitionUpdateNotifierTest {

    @Mock
    private FollowService followService;
    @Mock
    private NotificationService notificationService;

    private CompetitionUpdateNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new CompetitionUpdateNotifier(followService, notificationService, true);
    }

    @Test
    void fullScopeFollowersGetOneGroupedNotification() {
        CompetitionChangeSet changes = new CompetitionChangeSet(
            1L, "Weinviertel", "2025-2026", "weinviertel", false,
            new CompetitionChangeSet.DateChange(CompetitionChangeSet.DateChange.Kind.ANNOUNCED,
                null, null, LocalDate.of(2026, 1, 16), null),
            null, null, List.of(), List.of());

        when(followService.competitionFollowers(1L)).thenReturn(Set.of(1L, 2L));
        when(followService.teamFollowers(Set.of())).thenReturn(Map.of());

        notifier.onCompetitionChanged(new CompetitionChangedEvent(changes));

        ArgumentCaptor<NotificationRequest> requestCaptor = ArgumentCaptor.forClass(NotificationRequest.class);
        ArgumentCaptor<Collection<Long>> recipientsCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(notificationService).notify(requestCaptor.capture(), recipientsCaptor.capture());

        assertThat(requestCaptor.getValue().type()).isEqualTo(NotificationType.EVENT_UPDATE);
        assertThat(requestCaptor.getValue().link()).isEqualTo("/competition/2025-2026/weinviertel");
        assertThat(requestCaptor.getValue().params()).containsEntry("scope", "FULL");
        assertThat(recipientsCaptor.getValue()).containsExactlyInAnyOrder(1L, 2L);
    }

    @Test
    void teamOnlyFollowerGetsTeamScopeWithTeamsTabLink() {
        CompetitionChangeSet.TeamRef addedTeam = new CompetitionChangeSet.TeamRef(100L, "Robo Kids");
        CompetitionChangeSet changes = new CompetitionChangeSet(
            1L, "Weinviertel", "2025-2026", "weinviertel", false,
            null, null, null, List.of(addedTeam), List.of());

        when(followService.competitionFollowers(1L)).thenReturn(Set.of());
        when(followService.teamFollowers(Set.of(100L))).thenReturn(Map.of(10L, Set.of(100L)));

        notifier.onCompetitionChanged(new CompetitionChangedEvent(changes));

        ArgumentCaptor<NotificationRequest> requestCaptor = ArgumentCaptor.forClass(NotificationRequest.class);
        ArgumentCaptor<Collection<Long>> recipientsCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(notificationService).notify(requestCaptor.capture(), recipientsCaptor.capture());

        Map<String, String> params = requestCaptor.getValue().params();
        assertThat(params).containsEntry("scope", "TEAM");
        assertThat(params).containsEntry("addedTeams", "Robo Kids");
        assertThat(params).doesNotContainKey("dateChange");
        assertThat(requestCaptor.getValue().link()).isEqualTo("/competition/2025-2026/weinviertel?tab=teams");
        assertThat(recipientsCaptor.getValue()).containsExactly(10L);
    }

    @Test
    void followingBothTheCompetitionAndATeamYieldsExactlyOneFullNotification() {
        CompetitionChangeSet.TeamRef addedTeam = new CompetitionChangeSet.TeamRef(100L, "Robo Kids");
        CompetitionChangeSet changes = new CompetitionChangeSet(
            1L, "Weinviertel", "2025-2026", "weinviertel", false,
            null, null, null, List.of(addedTeam), List.of());

        when(followService.competitionFollowers(1L)).thenReturn(Set.of(5L));
        when(followService.teamFollowers(Set.of(100L))).thenReturn(Map.of(5L, Set.of(100L)));

        notifier.onCompetitionChanged(new CompetitionChangedEvent(changes));

        ArgumentCaptor<NotificationRequest> requestCaptor = ArgumentCaptor.forClass(NotificationRequest.class);
        ArgumentCaptor<Collection<Long>> recipientsCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(notificationService).notify(requestCaptor.capture(), recipientsCaptor.capture());

        Map<String, String> params = requestCaptor.getValue().params();
        assertThat(params).containsEntry("scope", "FULL");
        assertThat(params.get("followedTeams")).isEqualTo("Robo Kids");
        assertThat(recipientsCaptor.getValue()).containsExactly(5L);
    }

    @Test
    void createdCompetitionsOnlyNotifyTeamFollowersAndNeverLookUpCompetitionFollowers() {
        CompetitionChangeSet.TeamRef addedTeam = new CompetitionChangeSet.TeamRef(100L, "Robo Kids");
        CompetitionChangeSet changes = new CompetitionChangeSet(
            2L, "Brand New Event", "2025-2026", "brand-new", true,
            null, null, null, List.of(addedTeam), List.of());

        when(followService.teamFollowers(Set.of(100L))).thenReturn(Map.of(10L, Set.of(100L)));

        notifier.onCompetitionChanged(new CompetitionChangedEvent(changes));

        verify(followService, never()).competitionFollowers(anyLong());
        ArgumentCaptor<NotificationRequest> requestCaptor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationService).notify(requestCaptor.capture(), anyCollection());
        assertThat(requestCaptor.getValue().params()).containsEntry("scope", "TEAM");
    }

    @Test
    void removedStatusIsSentToFullFollowers() {
        CompetitionChangeSet changes = new CompetitionChangeSet(
            1L, "Weinviertel", "2025-2026", "weinviertel", false,
            null, null, CompetitionChangeSet.Status.REMOVED, List.of(), List.of());

        when(followService.competitionFollowers(1L)).thenReturn(Set.of(1L));
        when(followService.teamFollowers(Set.of())).thenReturn(Map.of());

        notifier.onCompetitionChanged(new CompetitionChangedEvent(changes));

        ArgumentCaptor<NotificationRequest> requestCaptor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationService).notify(requestCaptor.capture(), anyCollection());
        assertThat(requestCaptor.getValue().params()).containsEntry("status", "REMOVED");
        assertThat(requestCaptor.getValue().link()).isEqualTo("/competition/2025-2026/weinviertel");
    }

    @Test
    void relistedStatusIsSentToFullFollowers() {
        CompetitionChangeSet changes = new CompetitionChangeSet(
            1L, "Weinviertel", "2025-2026", "weinviertel", false,
            null, null, CompetitionChangeSet.Status.RELISTED, List.of(), List.of());

        when(followService.competitionFollowers(1L)).thenReturn(Set.of(1L));
        when(followService.teamFollowers(Set.of())).thenReturn(Map.of());

        notifier.onCompetitionChanged(new CompetitionChangedEvent(changes));

        ArgumentCaptor<NotificationRequest> requestCaptor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationService).notify(requestCaptor.capture(), anyCollection());
        assertThat(requestCaptor.getValue().params()).containsEntry("status", "RELISTED");
    }

    @Test
    void killSwitchDisablesNotifierEntirely() {
        CompetitionUpdateNotifier disabled = new CompetitionUpdateNotifier(followService, notificationService, false);
        CompetitionChangeSet changes = new CompetitionChangeSet(
            1L, "Weinviertel", "2025-2026", "weinviertel", false,
            null, null, CompetitionChangeSet.Status.REMOVED, List.of(), List.of());

        disabled.onCompetitionChanged(new CompetitionChangedEvent(changes));

        verifyNoInteractions(followService, notificationService);
    }

    @Test
    void addedTeamsAreOrderedFollowedFirstSoTheyAreNotPushedOutOfTheFiveEntryCap() {
        List<CompetitionChangeSet.TeamRef> added = List.of(
            new CompetitionChangeSet.TeamRef(1L, "A"),
            new CompetitionChangeSet.TeamRef(2L, "B"),
            new CompetitionChangeSet.TeamRef(3L, "C"),
            new CompetitionChangeSet.TeamRef(4L, "D"),
            new CompetitionChangeSet.TeamRef(5L, "E"),
            new CompetitionChangeSet.TeamRef(6L, "Followed Team"));
        CompetitionChangeSet changes = new CompetitionChangeSet(
            1L, "Weinviertel", "2025-2026", "weinviertel", false,
            null, null, null, added, List.of());

        when(followService.competitionFollowers(1L)).thenReturn(Set.of(9L));
        when(followService.teamFollowers(Set.of(1L, 2L, 3L, 4L, 5L, 6L))).thenReturn(Map.of(9L, Set.of(6L)));

        notifier.onCompetitionChanged(new CompetitionChangedEvent(changes));

        ArgumentCaptor<NotificationRequest> requestCaptor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationService).notify(requestCaptor.capture(), anyCollection());
        CompetitionUpdateParams params = CompetitionUpdateParams.fromParams(requestCaptor.getValue().params());
        assertThat(params.addedTeams()).contains("Followed Team");
        assertThat(params.addedCount()).isEqualTo(6);
    }
}
