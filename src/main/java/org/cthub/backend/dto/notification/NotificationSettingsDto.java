package org.cthub.backend.dto.notification;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalTime;

/**
 * The signed-in user's quiet-hours setting (spec &sect;1.1, &sect;P7). Delays push delivery only;
 * in-app and e-mail are unaffected. {@code quietStart == quietEnd} disables the window even when
 * {@code quietHoursEnabled} is {@code true}.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class NotificationSettingsDto {
    @NotNull
    private Boolean quietHoursEnabled;

    @NotNull
    private LocalTime quietStart;

    @NotNull
    private LocalTime quietEnd;
}
