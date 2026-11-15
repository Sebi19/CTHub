package org.cthub.backend.notification;

import org.cthub.backend.notification.model.NotificationSettings;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface NotificationSettingsRepository extends JpaRepository<NotificationSettings, Long> {

    Optional<NotificationSettings> findByUserId(long userId);

    List<NotificationSettings> findByUserIdIn(Collection<Long> userIds);
}
