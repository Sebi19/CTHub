package org.cthub.backend.notification;

import org.cthub.backend.notification.model.NewEventAlert;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NewEventAlertRepository extends JpaRepository<NewEventAlert, Long> {

    Optional<NewEventAlert> findByUserId(long userId);

    List<NewEventAlert> findByEnabledTrue();
}
