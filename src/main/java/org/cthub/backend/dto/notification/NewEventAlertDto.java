package org.cthub.backend.dto.notification;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * The signed-in user's new-event alert rule (spec &sect;1.1, &sect;P5). Empty lists mean "all"
 * for that dimension. {@code countries} must be a subset of {@code DE}/{@code AT}/{@code CH};
 * {@code stages} must be a subset of {@link org.cthub.backend.model.Competition.CompetitionType}
 * names - both validated in {@code NewEventAlertService}.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class NewEventAlertDto {
    @NotNull
    private Boolean enabled;

    @Builder.Default
    private List<String> countries = List.of();

    @Builder.Default
    private List<String> stages = List.of();
}
