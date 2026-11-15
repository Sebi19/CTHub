package org.cthub.backend.notification;

import org.cthub.backend.notification.model.NotificationSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationSettingsServiceTest {

    @Mock
    private NotificationSettingsRepository repository;
    @Mock
    private org.cthub.backend.repository.UserRepository userRepository;

    private NotificationSettingsService realService() {
        return new NotificationSettingsService(repository, userRepository);
    }

    private static NotificationSettings settings(boolean enabled, LocalTime start, LocalTime end, String zone) {
        return NotificationSettings.builder().userId(1L).quietHoursEnabled(enabled)
            .quietStart(start).quietEnd(end).timeZone(zone).build();
    }

    private static Instant utc(int hour, int minute) {
        return Instant.parse("2025-01-15T00:00:00Z").plusSeconds(hour * 3600L + minute * 60L);
    }

    @Test
    void defaultsApplyWhenNoRowExists() {
        when(repository.findByUserId(1L)).thenReturn(Optional.empty());

        boolean quiet = realService().isQuiet(1L, utc(23, 0)); // 22:00-07:00 default, UTC == Europe/Berlin's zone offset for the test's purpose

        assertThat(quiet).isTrue();
    }

    @Test
    void windowCrossingMidnightIsQuietBeforeAndAfterMidnight() {
        NotificationSettings s = settings(true, LocalTime.of(22, 0), LocalTime.of(7, 0), "UTC");

        assertThat(isQuiet(s, utc(23, 0))).isTrue(); // after start, before midnight
        assertThat(isQuiet(s, utc(3, 0))).isTrue(); // after midnight, before end
        assertThat(isQuiet(s, utc(12, 0))).isFalse(); // clearly daytime
        assertThat(isQuiet(s, utc(7, 0))).isFalse(); // end is exclusive
        assertThat(isQuiet(s, utc(22, 0))).isTrue(); // start is inclusive
    }

    @Test
    void windowNotCrossingMidnightIsQuietOnlyWithinIt() {
        NotificationSettings s = settings(true, LocalTime.of(13, 0), LocalTime.of(18, 0), "UTC");

        assertThat(isQuiet(s, utc(14, 0))).isTrue();
        assertThat(isQuiet(s, utc(10, 0))).isFalse();
        assertThat(isQuiet(s, utc(19, 0))).isFalse();
    }

    @Test
    void startEqualsEndDisablesTheWindow() {
        NotificationSettings s = settings(true, LocalTime.of(9, 0), LocalTime.of(9, 0), "UTC");

        assertThat(isQuiet(s, utc(9, 0))).isFalse();
        assertThat(isQuiet(s, utc(23, 0))).isFalse();
    }

    @Test
    void disabledNeverQuiet() {
        NotificationSettings s = settings(false, LocalTime.of(22, 0), LocalTime.of(7, 0), "UTC");

        assertThat(isQuiet(s, utc(23, 0))).isFalse();
    }

    @Test
    void quietEndIsTonightWhenWindowHasNotYetEndedToday() {
        when(repository.findByUserId(1L)).thenReturn(Optional.of(settings(true, LocalTime.of(13, 0), LocalTime.of(18, 0), "UTC")));

        Instant end = realService().quietEnd(1L, utc(14, 0));

        assertThat(end).isEqualTo(utc(18, 0));
    }

    @Test
    void quietEndRollsOverToTomorrowWhenCrossingMidnight() {
        when(repository.findByUserId(1L)).thenReturn(Optional.of(settings(true, LocalTime.of(22, 0), LocalTime.of(7, 0), "UTC")));

        Instant end = realService().quietEnd(1L, utc(23, 0));

        assertThat(end).isEqualTo(utc(7, 0).plusSeconds(24 * 3600L));
    }

    /** Direct access to the package-visible pure function, so every window case needs no repository round-trip. */
    private static boolean isQuiet(NotificationSettings settings, Instant now) {
        return NotificationSettingsService.isQuiet(settings, now);
    }
}
