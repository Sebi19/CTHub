package org.cthub.backend.notification.sync;

import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Season;
import org.cthub.backend.notification.NewEventAlertRepository;
import org.cthub.backend.notification.NotificationRequest;
import org.cthub.backend.notification.NotificationService;
import org.cthub.backend.notification.model.NewEventAlert;
import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.notification.params.NewEventParams;
import org.cthub.backend.repository.CompetitionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns newly-synced competitions into {@code NEW_EVENT} notifications for matching
 * {@link NewEventAlert}s (spec &sect;2.2, &sect;P5). Called once per sync run, right after
 * {@code FlowApiPersister.deactivateMissingEvents}. Runs in its own transaction: the marker on
 * every pending competition is always set, even when the kill switch is off or nobody matched, so
 * a competition is only ever evaluated once.
 */
@Component
@Slf4j
public class NewEventNotifier {

    private final CompetitionRepository competitionRepository;
    private final NewEventAlertRepository alertRepository;
    private final NotificationService notificationService;
    private final boolean enabled;

    public NewEventNotifier(
        CompetitionRepository competitionRepository,
        NewEventAlertRepository alertRepository,
        NotificationService notificationService,
        @Value("${app.notifications.sync.enabled:true}") boolean enabled) {
        this.competitionRepository = competitionRepository;
        this.alertRepository = alertRepository;
        this.notificationService = notificationService;
        this.enabled = enabled;
    }

    @Transactional
    public void notifyPending(Season season) {
        List<Competition> pending = competitionRepository.findPendingNewEventAlerts(season.getId());
        if (pending.isEmpty()) {
            return;
        }

        if (enabled) {
            try {
                notifyMatches(pending);
            } catch (RuntimeException e) {
                log.error("Could not send NEW_EVENT notifications for season {}.", season.getId(), e);
            }
        }

        Instant now = Instant.now();
        pending.forEach(c -> c.setNewEventNotifiedAt(now));
        competitionRepository.saveAll(pending);
    }

    private void notifyMatches(List<Competition> pending) {
        List<NewEventAlert> alerts = alertRepository.findByEnabledTrue();
        if (alerts.isEmpty()) {
            return;
        }

        // Groups recipients that end up with byte-for-byte identical params and link, so a summary
        // shared by several users with the same rule is persisted (and mailed/pushed) once each
        // instead of once per recipient.
        Map<GroupKey, List<Long>> grouped = new LinkedHashMap<>();

        for (NewEventAlert alert : alerts) {
            List<Competition> matches = pending.stream().filter(c -> matches(alert, c)).toList();
            if (matches.isEmpty()) {
                continue;
            }
            GroupKey key = matches.size() == 1
                ? singleKey(matches.getFirst())
                : summaryKey(matches, alert);
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(alert.getUserId());
        }

        grouped.forEach((key, recipients) -> notificationService.notify(
            NotificationRequest.builder().type(NotificationType.NEW_EVENT).params(key.params()).link(key.link()).build(),
            recipients));
    }

    private static boolean matches(NewEventAlert alert, Competition competition) {
        boolean countryOk = isEmpty(alert.getCountries()) || alert.getCountries().contains(competition.getCountry());
        boolean stageOk = isEmpty(alert.getStages()) || alert.getStages().contains(competition.getType().name());
        return countryOk && stageOk;
    }

    private static boolean isEmpty(List<String> values) {
        return values == null || values.isEmpty();
    }

    private static GroupKey singleKey(Competition competition) {
        NewEventParams params = NewEventParams.builder()
            .seasonId(competition.getSeason().getId())
            .competitionId(competition.getId())
            .competitionName(competition.getName())
            .competitionType(competition.getType().name())
            .country(competition.getCountry())
            .date(competition.getDate())
            .build();
        String link = "/competition/" + competition.getSeason().getId() + "/" + competition.getUrlPart();
        return new GroupKey(params.toParams(), link);
    }

    private static GroupKey summaryKey(List<Competition> matches, NewEventAlert alert) {
        String seasonId = matches.getFirst().getSeason().getId();
        NewEventParams params = NewEventParams.builder()
            .seasonId(seasonId)
            .count(matches.size())
            .names(matches.stream().map(Competition::getName).toList())
            .build();
        return new GroupKey(params.toParams(), summaryLink(seasonId, alert));
    }

    /** {@code ?country=}/{@code ?type=} are only added when the rule has exactly one of each (single-select overview filters). */
    private static String summaryLink(String seasonId, NewEventAlert alert) {
        StringBuilder link = new StringBuilder("/competitions/").append(seasonId);
        List<String> query = new ArrayList<>();
        if (alert.getCountries() != null && alert.getCountries().size() == 1) {
            query.add("country=" + alert.getCountries().getFirst());
        }
        if (alert.getStages() != null && alert.getStages().size() == 1) {
            query.add("type=" + alert.getStages().getFirst());
        }
        if (!query.isEmpty()) {
            link.append('?').append(String.join("&", query));
        }
        return link.toString();
    }

    private record GroupKey(Map<String, String> params, String link) {
    }
}
