package org.cthub.backend.dto.follow;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.cthub.backend.dto.competition.CompetitionType;

import java.time.LocalDate;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class FollowCompetitionSummaryDto {
    @NotNull
    private Long id;
    @NotNull
    private String name;
    @NotNull
    private String seasonId;
    @NotNull
    private String urlPart;
    @NotNull
    private CompetitionType type;
    private String country;
    private LocalDate date;
    @NotNull
    private boolean active;
}
