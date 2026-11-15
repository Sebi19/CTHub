package org.cthub.backend.notification.push;

import lombok.RequiredArgsConstructor;
import org.cthub.backend.notification.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Persists {@link PushDeferral} rows. The push dispatcher runs on its own thread with no
 * transaction of its own (see {@link PushDispatcher}), so every call here opens its own.
 */
@Service
@RequiredArgsConstructor
public class PushDeferralService {

    private final PushDeferralRepository repository;
    private final NotificationRepository notificationRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void defer(long notificationId, long userId, String tag, Instant dueAt) {
        repository.save(PushDeferral.builder()
            .notification(notificationRepository.getReferenceById(notificationId))
            .userId(userId)
            .tag(tag)
            .dueAt(dueAt)
            .build());
    }
}
