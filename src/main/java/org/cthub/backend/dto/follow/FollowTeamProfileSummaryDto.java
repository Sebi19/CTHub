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
public class FollowTeamProfileSummaryDto {
    @NotNull
    private Long id;
    @NotNull
    private String customUrl;
    @NotNull
    private String displayName;
}
