package org.cthub.backend.notification.render;

import lombok.RequiredArgsConstructor;
import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.notification.params.CompetitionUpdateParams;
import org.cthub.backend.notification.params.EventResultsParams;
import org.cthub.backend.notification.params.NewEventParams;
import org.cthub.backend.notification.params.TeamUpdateParams;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Turns (type, params, locale) into the title + body lines shown in the bell, push, and e-mail, so
 * all three channels say exactly the same thing. Texts come from the
 * {@code notifications/i18n/notifications} bundle ({@link #notificationMessageSource}); see spec
 * &sect;2 for the exact catalogue this mirrors.
 */
@Component
@RequiredArgsConstructor
public class NotificationTextRenderer {

    private static final DateTimeFormatter DATE_DE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter DATE_EN = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final MessageSource notificationMessageSource;

    public RenderedNotification render(NotificationType type, Map<String, String> params, Locale locale) {
        return switch (type) {
            case EVENT_UPDATE -> renderEventUpdate(CompetitionUpdateParams.fromParams(params), locale);
            case NEW_EVENT -> renderNewEvent(NewEventParams.fromParams(params), locale);
            case TEAM_UPDATE -> renderTeamUpdate(TeamUpdateParams.fromParams(params), locale);
            case EVENT_RESULTS -> renderEventResults(EventResultsParams.fromParams(params), locale);

            case ANNOUNCEMENT, WELCOME -> throw new IllegalStateException(
                type + " is authored directly and is not rendered by " + getClass().getSimpleName() + ".");
        };
    }

    private RenderedNotification renderEventUpdate(CompetitionUpdateParams p, Locale locale) {
        List<String> lines = new ArrayList<>();

        if (p.status() == CompetitionUpdateParams.Status.REMOVED) {
            lines.add(msg("notification.eventUpdate.removed", locale));
        } else if (p.status() == CompetitionUpdateParams.Status.RELISTED) {
            lines.add(msg("notification.eventUpdate.relisted", locale));
        }

        if (p.dateChange() == CompetitionUpdateParams.DateChange.ANNOUNCED) {
            lines.add(msg("notification.eventUpdate.dateAnnounced", locale, formatDate(p.dateNew(), locale)));
        } else if (p.dateChange() == CompetitionUpdateParams.DateChange.CHANGED) {
            lines.add(msg("notification.eventUpdate.dateChanged", locale,
                formatDate(p.dateOld(), locale), formatDate(p.dateNew(), locale)));
        }

        if (p.locationChange() == CompetitionUpdateParams.LocationChange.ANNOUNCED) {
            lines.add(msg("notification.eventUpdate.locationAnnounced", locale, p.locationNew()));
        } else if (p.locationChange() == CompetitionUpdateParams.LocationChange.CHANGED) {
            lines.add(msg("notification.eventUpdate.locationChanged", locale, p.locationNew()));
        }

        // Followed teams get a dedicated, starred line; they are then excluded from the generic
        // "N teams registered/withdrew" lines further down (spec §2.1: "not repeated in the generic
        // lines' names" - the generic count still includes them).
        Set<String> followed = new LinkedHashSet<>(p.followedTeams());
        appendFollowedLines(lines, followed, p.addedTeams(), "notification.eventUpdate.followedRegistered", locale);
        appendFollowedLines(lines, followed, p.removedTeams(), "notification.eventUpdate.followedWithdrew", locale);

        appendGenericTeamsLine(lines, p.addedTeams(), followed, p.addedCount(), locale,
            "notification.eventUpdate.teamRegisteredOne", "notification.eventUpdate.teamsRegisteredMany");
        appendGenericTeamsLine(lines, p.removedTeams(), followed, p.removedCount(), locale,
            "notification.eventUpdate.teamWithdrewOne", "notification.eventUpdate.teamsWithdrewMany");

        return new RenderedNotification(p.competitionName(), lines);
    }

    private void appendFollowedLines(
        List<String> lines, Set<String> followed, List<String> names, String key, Locale locale) {

        for (String name : names) {
            if (followed.contains(name)) {
                lines.add(msg(key, locale, name));
            }
        }
    }

    private void appendGenericTeamsLine(
        List<String> lines, List<String> names, Set<String> followed, int totalCount, Locale locale,
        String oneKey, String manyKey) {

        List<String> remaining = names.stream().filter(name -> !followed.contains(name)).toList();

        if (remaining.isEmpty()) {
            return;
        }

        String joined = joinWithHidden(remaining, totalCount);

        if (totalCount == 1) {
            lines.add(msg(oneKey, locale, joined));
        } else {
            lines.add(msg(manyKey, locale, totalCount, joined));
        }
    }

    private RenderedNotification renderEventResults(EventResultsParams p, Locale locale) {
        List<String> lines = new ArrayList<>();
        lines.add(msg(p.kind() == EventResultsParams.Kind.PUBLISHED
            ? "notification.eventResults.published" : "notification.eventResults.updated", locale));

        if (!p.podium().isEmpty()) {
            String podium = p.podium().stream()
                .map(entry -> entry.place() + ". " + entry.name())
                .collect(Collectors.joining(" · "));
            lines.add(msg("notification.eventResults.podium", locale, podium));
        }

        for (EventResultsParams.TeamResult team : p.teams()) {
            List<String> parts = new ArrayList<>();
            if (team.place() != null) {
                parts.add(msg("notification.eventResults.place", locale, String.valueOf(team.place())));
            }
            if (team.advancing()) {
                parts.add(msg("notification.eventResults.advancing", locale));
            }
            for (String award : team.awards()) {
                parts.add(msg("notification.eventResults.award", locale, msg("notification.awardCategory." + award, locale)));
            }
            if (team.robotGameRank() != null) {
                parts.add(msg("notification.eventResults.robotGameRank", locale, String.valueOf(team.robotGameRank())));
            }
            lines.add(parts.isEmpty()
                ? msg("notification.eventResults.teamOnly", locale, team.name())
                : msg("notification.eventResults.team", locale, team.name(), String.join(" · ", parts)));
        }

        return new RenderedNotification(p.competitionName(), lines);
    }

    private RenderedNotification renderNewEvent(NewEventParams p, Locale locale) {
        if (p.isSingle()) {
            String stage = msg("notification.competitionType." + p.competitionType(), locale);
            String title = msg("notification.newEvent.single.title", locale, p.competitionName());
            String body = msg("notification.newEvent.single.body", locale, stage, p.country(), formatDate(p.date(), locale));
            return new RenderedNotification(title, List.of(body));
        }

        String title = msg("notification.newEvent.summary.title", locale, p.count());
        String body = msg("notification.newEvent.summary.body", locale, joinWithHidden(p.names(), p.count()));
        return new RenderedNotification(title, List.of(body));
    }

    private RenderedNotification renderTeamUpdate(TeamUpdateParams p, Locale locale) {
        String body = switch (p.kind()) {
            case LINKED -> msg("notification.teamUpdate.linked", locale, p.seasonTeamName(), p.seasonId(), p.profileName());
            case UNLINKED -> msg("notification.teamUpdate.unlinked", locale, p.seasonTeamName(), p.seasonId(), p.profileName());
            case PROFILE_DELETED -> msg("notification.teamUpdate.profileDeleted", locale,
                p.profileName(), joinWithHidden(p.teamNames(), p.teamCount()));
        };

        return new RenderedNotification(p.profileName(), List.of(body));
    }

    /** Joins the (already capped) display names and appends "+N" for any not shown, like spec §2's examples. */
    private static String joinWithHidden(List<String> names, int totalCount) {
        String joined = String.join(", ", names);
        int hidden = Math.max(0, totalCount - names.size());
        return hidden > 0 ? joined + " +" + hidden : joined;
    }

    private static String formatDate(LocalDate date, Locale locale) {
        DateTimeFormatter formatter = "de".equals(locale.getLanguage()) ? DATE_DE : DATE_EN;
        return date.format(formatter);
    }

    private String msg(String code, Locale locale, Object... args) {
        return notificationMessageSource.getMessage(code, args, locale);
    }
}
