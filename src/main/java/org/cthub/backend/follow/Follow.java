package org.cthub.backend.follow;

import jakarta.persistence.*;
import lombok.*;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.model.TeamProfile;
import org.cthub.backend.model.User;

import java.time.Instant;

/**
 * A user following a competition, a season team, or a team profile. Exactly one of
 * {@link #competition}, {@link #seasonTeam}, {@link #teamProfile} is set, matching
 * {@link #targetType} - enforced in the database by {@code ck_follow_target_type_matches_column}
 * (V21). Follows never expire; they are only removed explicitly, or cascaded with their target or
 * the user.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Follow {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "follow_seq_gen")
    @SequenceGenerator(name = "follow_seq_gen", sequenceName = "follow_seq")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 32)
    private FollowTargetType targetType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "competition_id")
    private Competition competition;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "season_team_id")
    private SeasonTeam seasonTeam;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_profile_id")
    private TeamProfile teamProfile;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
