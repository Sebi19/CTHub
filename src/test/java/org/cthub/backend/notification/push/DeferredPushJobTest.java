package org.cthub.backend.notification.push;

import org.cthub.backend.notification.event.NotificationsCreatedEvent;
import org.cthub.backend.notification.model.Notification;
import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeferredPushJobTest {

    @Mock
    private PushDeferralRepository repository;
    @Mock
    private PushDispatcher dispatcher;

    private DeferredPushJob job;

    @BeforeEach
    void setUp() {
        job = new DeferredPushJob(repository, dispatcher);
    }

    private static User user(long id) {
        User u = new User();
        u.setId(id);
        return u;
    }

    private static Notification notification(long id, long userId, Instant readAt) {
        return Notification.builder().id(id).user(user(userId)).type(NotificationType.ANNOUNCEMENT)
            .params(Map.of("title", "T", "body", "B")).readAt(readAt).createdAt(Instant.now()).build();
    }

    private static PushDeferral deferral(long id, Notification notification, String tag) {
        return PushDeferral.builder().id(id).notification(notification).userId(notification.getUser().getId())
            .tag(tag).dueAt(Instant.now()).build();
    }

    @Test
    void dropsDeferralsWhoseNotificationWasAlreadyRead() {
        Notification read = notification(1, 1, Instant.now());
        PushDeferral deferral = deferral(10, read, "cthub-ANNOUNCEMENT");
        when(repository.findDueWithNotification(any())).thenReturn(List.of(deferral));

        job.dispatchDue();

        verify(dispatcher).deliverDeferred(List.of());
        verify(repository).deleteAll(List.of(deferral));
    }

    @Test
    void collapsesSeveralPiledUpDeferralsForTheSameUserAndTagToTheNewest() {
        Notification n1 = notification(1, 1, null);
        Notification n2 = notification(2, 1, null);
        PushDeferral older = deferral(10, n1, "cthub-ev-5");
        PushDeferral newer = deferral(11, n2, "cthub-ev-5");
        when(repository.findDueWithNotification(any())).thenReturn(List.of(older, newer));

        job.dispatchDue();

        ArgumentCaptor<List<NotificationsCreatedEvent.Item>> itemsCaptor = ArgumentCaptor.forClass(List.class);
        verify(dispatcher).deliverDeferred(itemsCaptor.capture());
        assertThat(itemsCaptor.getValue()).extracting(NotificationsCreatedEvent.Item::id).containsExactly(2L);
        verify(repository).deleteAll(List.of(older));
    }

    @Test
    void sendsUnreadNonCollapsedDeferrals() {
        Notification n = notification(1, 1, null);
        PushDeferral deferral = deferral(10, n, "cthub-ev-5");
        when(repository.findDueWithNotification(any())).thenReturn(List.of(deferral));

        job.dispatchDue();

        ArgumentCaptor<List<NotificationsCreatedEvent.Item>> itemsCaptor = ArgumentCaptor.forClass(List.class);
        verify(dispatcher).deliverDeferred(itemsCaptor.capture());
        assertThat(itemsCaptor.getValue()).hasSize(1);
        verify(repository).deleteAll(List.of(deferral));
    }
}
