package org.cthub.backend.dto.follow;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** Exactly one of {@link #competition}, {@link #seasonTeam}, {@link #teamProfile} is set, matching {@link #targetType}. */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class FollowDto {
    @NotNull
    private Long id;
    @NotNull
    private FollowTargetTypeDto targetType;
    @NotNull
    private Instant createdAt;

    private FollowCompetitionSummaryDto competition;
    private FollowSeasonTeamSummaryDto seasonTeam;
    private FollowTeamProfileSummaryDto teamProfile;
}
