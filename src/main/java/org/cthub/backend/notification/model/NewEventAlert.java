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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;

/**
 * One user's new-event alert rule (spec &sect;1.1, &sect;2.2): on/off plus the countries and stages
 * it matches. An empty/{@code null} list means "all" for that dimension. {@link #userId} is the
 * primary key - one rule per user, same PK-is-FK shape as {@link org.cthub.backend.model.SeasonTeamProfile}.
 */
@Entity
@Table(name = "new_event_alert")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NewEventAlert {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @NotNull
    @OneToOne(optional = false)
    @jakarta.persistence.MapsId
    @JoinColumn(name = "user_id")
    private User user;

    @Column(nullable = false)
    @Builder.Default
    private boolean enabled = true;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "text[]")
    private List<String> countries;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "text[]")
    private List<String> stages;

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();
}
