package org.cthub.backend.notification.push;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

public interface PushDeferralRepository extends JpaRepository<PushDeferral, Long> {

    /** Due rows plus their notification, fetched eagerly so the job never hits lazy loading. */
    @Query("select d from PushDeferral d join fetch d.notification where d.dueAt <= :now")
    List<PushDeferral> findDueWithNotification(Instant now);
}
