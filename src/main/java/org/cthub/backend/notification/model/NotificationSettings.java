package org.cthub.backend.notification.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.cthub.backend.model.User;

import java.time.Instant;
import java.time.LocalTime;

/**
 * One user's quiet-hours setting (spec &sect;1.1, &sect;P7): delays push delivery only, never
 * in-app (SSE) or e-mail. {@link #userId} is the primary key - one row per user, same PK-is-FK
 * shape as {@link NewEventAlert}. A missing row means the defaults.
 */
@Entity
@Table(name = "notification_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NotificationSettings {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @NotNull
    @OneToOne(optional = false)
    @jakarta.persistence.MapsId
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "quiet_hours_enabled", nullable = false)
    @Builder.Default
    private boolean quietHoursEnabled = true;

    @Column(name = "quiet_start", nullable = false)
    @Builder.Default
    private LocalTime quietStart = LocalTime.of(22, 0);

    @Column(name = "quiet_end", nullable = false)
    @Builder.Default
    private LocalTime quietEnd = LocalTime.of(7, 0);

    @Column(name = "time_zone", nullable = false, length = 64)
    @Builder.Default
    private String timeZone = "Europe/Berlin";

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();
}
