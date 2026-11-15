package org.cthub.backend.notification.push;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.cthub.backend.notification.model.Notification;

import java.time.Instant;

/**
 * A push held back because its recipient was in quiet hours (spec &sect;1.1, &sect;P7), to be
 * redelivered by {@link DeferredPushJob} once {@link #dueAt} passes. {@code on delete cascade} on
 * {@link #notification} means a deleted notification silently drops its deferral too.
 */
@Entity
@Table(name = "push_deferral")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PushDeferral {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "push_deferral_seq_gen")
    @SequenceGenerator(name = "push_deferral_seq_gen", sequenceName = "push_deferral_seq")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "notification_id", nullable = false)
    private Notification notification;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** The push's tag/topic; collapsing key alongside {@link #userId} when several pile up. */
    @Column(nullable = false, length = 32)
    private String tag;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;
}
