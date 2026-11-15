package org.cthub.backend.notification;

import lombok.RequiredArgsConstructor;
import org.cthub.backend.notification.model.NotificationSettings;
import org.cthub.backend.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * The signed-in user's quiet-hours setting (spec &sect;1.1, &sect;P7): delays push delivery only,
 * never in-app (SSE) or e-mail. A missing row means the defaults (on, 22:00-07:00, Europe/Berlin).
 */
@Service
@RequiredArgsConstructor
public class NotificationSettingsService {

    /** Keeps lookups well below Postgres' bind-parameter limit on broadcasts, like elsewhere. */
    private static final int LOOKUP_CHUNK = 1000;

    private final NotificationSettingsRepository repository;
    private final UserRepository userRepository;

    private static NotificationSettings defaultFor(long userId) {
        return NotificationSettings.builder().userId(userId).build();
    }

    @Transactional(readOnly = true)
    public NotificationSettings get(long userId) {
        return repository.findByUserId(userId).orElseGet(() -> defaultFor(userId));
    }

    @Transactional
    public NotificationSettings update(long userId, boolean quietHoursEnabled, LocalTime quietStart, LocalTime quietEnd) {
        NotificationSettings settings = repository.findByUserId(userId).orElseGet(() -> NotificationSettings.builder()
            .user(userRepository.getReferenceById(userId))
            .build());
        settings.setQuietHoursEnabled(quietHoursEnabled);
        settings.setQuietStart(quietStart);
        settings.setQuietEnd(quietEnd);
        settings.setUpdatedAt(Instant.now());
        return repository.save(settings);
    }

    /** Whether a push to this user should be deferred right now. */
    @Transactional(readOnly = true)
    public boolean isQuiet(long userId, Instant now) {
        return isQuiet(get(userId), now);
    }

    /** Batched variant of {@link #isQuiet}, for the push dispatcher's recipient fan-out. */
    @Transactional(readOnly = true)
    public Map<Long, Boolean> isQuietBatch(Collection<Long> userIds, Instant now) {
        Map<Long, NotificationSettings> settingsByUser = settingsByUser(userIds);
        Map<Long, Boolean> result = new HashMap<>();
        userIds.forEach(userId -> result.put(userId,
            isQuiet(settingsByUser.getOrDefault(userId, defaultFor(userId)), now)));
        return result;
    }

    /** The next instant the user's quiet window ends, used as a deferred push's {@code due_at}. */
    @Transactional(readOnly = true)
    public Instant quietEnd(long userId, Instant now) {
        return quietEnd(get(userId), now);
    }

    /** Package-visible for {@code NotificationSettingsServiceTest} to check every window case directly. */
    static boolean isQuiet(NotificationSettings settings, Instant now) {
        if (!settings.isQuietHoursEnabled()) {
            return false;
        }
        LocalTime start = settings.getQuietStart();
        LocalTime end = settings.getQuietEnd();
        if (start.equals(end)) {
            return false;
        }
        LocalTime nowLocal = now.atZone(zoneOf(settings)).toLocalTime();
        if (start.isBefore(end)) {
            return !nowLocal.isBefore(start) && nowLocal.isBefore(end);
        }
        // Crosses midnight (e.g. 22:00-07:00): quiet from start to midnight, and from midnight to end.
        return !nowLocal.isBefore(start) || nowLocal.isBefore(end);
    }

    /**
     * Today's date (in the user's zone) at the quiet-end time, rolled forward a day if that instant
     * has already passed - which is what "next end" means whether or not the window crosses
     * midnight.
     */
    private static Instant quietEnd(NotificationSettings settings, Instant now) {
        ZoneId zone = zoneOf(settings);
        ZonedDateTime nowZoned = now.atZone(zone);
        ZonedDateTime end = nowZoned.toLocalDate().atTime(settings.getQuietEnd()).atZone(zone);
        if (!end.isAfter(nowZoned)) {
            end = end.plusDays(1);
        }
        return end.toInstant();
    }

    private static ZoneId zoneOf(NotificationSettings settings) {
        try {
            return ZoneId.of(settings.getTimeZone());
        } catch (RuntimeException e) {
            return ZoneId.of("Europe/Berlin");
        }
    }

    private Map<Long, NotificationSettings> settingsByUser(Collection<Long> userIds) {
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(userIds));
        Map<Long, NotificationSettings> result = new HashMap<>();
        for (int i = 0; i < ids.size(); i += LOOKUP_CHUNK) {
            repository.findByUserIdIn(ids.subList(i, Math.min(i + LOOKUP_CHUNK, ids.size())))
                .forEach(settings -> result.put(settings.getUserId(), settings));
        }
        return result;
    }
}
