package org.cthub.backend.notification;

import lombok.RequiredArgsConstructor;
import org.cthub.backend.exception.ApiException;
import org.cthub.backend.model.Competition;
import org.cthub.backend.notification.model.NewEventAlert;
import org.cthub.backend.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The signed-in user's new-event alert rule (spec &sect;1.1, &sect;P5). */
@Service
@RequiredArgsConstructor
public class NewEventAlertService {

    private static final Set<String> VALID_COUNTRIES = Set.of("DE", "AT", "CH");
    private static final Set<String> VALID_STAGES = Stream.of(Competition.CompetitionType.values())
        .map(Enum::name)
        .collect(Collectors.toUnmodifiableSet());

    private final NewEventAlertRepository repository;
    private final UserRepository userRepository;

    /** A disabled, "all countries, all stages" rule for users who never configured one. */
    private static NewEventAlert defaultFor(long userId) {
        return NewEventAlert.builder()
            .userId(userId)
            .enabled(false)
            .countries(List.of())
            .stages(List.of())
            .build();
    }

    @Transactional(readOnly = true)
    public NewEventAlert get(long userId) {
        return repository.findByUserId(userId).orElseGet(() -> defaultFor(userId));
    }

    @Transactional
    public NewEventAlert update(long userId, boolean enabled, List<String> countries, List<String> stages) {
        List<String> normalizedCountries = validate(countries, VALID_COUNTRIES, "COUNTRY");
        List<String> normalizedStages = validate(stages, VALID_STAGES, "STAGE");

        NewEventAlert alert = repository.findByUserId(userId).orElseGet(() -> NewEventAlert.builder()
            .user(userRepository.getReferenceById(userId))
            .build());
        alert.setEnabled(enabled);
        alert.setCountries(normalizedCountries);
        alert.setStages(normalizedStages);
        alert.setUpdatedAt(Instant.now());
        return repository.save(alert);
    }

    private static List<String> validate(List<String> values, Set<String> allowed, String kind) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<String> normalized = values.stream().map(String::toUpperCase).distinct().toList();
        List<String> invalid = normalized.stream().filter(v -> !allowed.contains(v)).toList();
        if (!invalid.isEmpty()) {
            throw ApiException.badRequest("INVALID_" + kind, "Unknown " + kind.toLowerCase() + "(ies): " + String.join(", ", invalid));
        }
        return normalized;
    }
}
