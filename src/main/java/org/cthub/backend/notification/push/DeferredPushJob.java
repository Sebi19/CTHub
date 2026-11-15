package org.cthub.backend.notification.push;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.notification.event.NotificationsCreatedEvent;
import org.cthub.backend.notification.model.Notification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Redelivers pushes that {@link PushDispatcher} deferred because their recipient was in quiet
 * hours (spec &sect;1.1, &sect;P7). Runs every 5 minutes: due rows whose notification was since
 * read are dropped silently, several piled-up rows for the same (user, tag) collapse to the
 * newest, and the rest are sent as normal pushes.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DeferredPushJob {

    private final PushDeferralRepository repository;
    private final PushDispatcher dispatcher;

    @Scheduled(fixedDelay = 5 * 60 * 1000)
    @Transactional
    public void dispatchDue() {
        List<PushDeferral> due = repository.findDueWithNotification(Instant.now());
        if (due.isEmpty()) {
            return;
        }

        List<PushDeferral> toDelete = new ArrayList<>();
        Map<String, PushDeferral> newestByKey = new HashMap<>();
        for (PushDeferral deferral : due) {
            if (deferral.getNotification().isRead()) {
                toDelete.add(deferral);
                continue;
            }
            // Collapse per (user, tag): the higher id is the one deferred most recently.
            String key = deferral.getUserId() + ":" + deferral.getTag();
            PushDeferral existing = newestByKey.get(key);
            if (existing == null || deferral.getId() > existing.getId()) {
                if (existing != null) {
                    toDelete.add(existing);
                }
                newestByKey.put(key, deferral);
            } else {
                toDelete.add(deferral);
            }
        }

        List<PushDeferral> toSend = List.copyOf(newestByKey.values());
        List<NotificationsCreatedEvent.Item> items = toSend.stream().map(DeferredPushJob::toItem).toList();

        repository.deleteAll(toDelete);
        dispatcher.deliverDeferred(items);
        repository.deleteAll(toSend);

        log.debug("Redelivered {} deferred push(es), dropped {} stale/read row(s).", toSend.size(), toDelete.size());
    }

    private static NotificationsCreatedEvent.Item toItem(PushDeferral deferral) {
        Notification notification = deferral.getNotification();
        return new NotificationsCreatedEvent.Item(notification.getId(), deferral.getUserId(), notification.getType(),
            notification.getParams(), notification.getLink(), notification.getCreatedAt());
    }
}
