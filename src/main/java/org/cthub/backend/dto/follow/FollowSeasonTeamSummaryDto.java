package org.cthub.backend.dto.follow;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class FollowSeasonTeamSummaryDto {
    @NotNull
    private Long id;
    @NotNull
    private String seasonId;
    @NotNull
    private String fllId;
    @NotNull
    private String name;
}
