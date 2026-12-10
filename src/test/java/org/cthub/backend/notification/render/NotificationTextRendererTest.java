package org.cthub.backend.notification.render;

import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.notification.params.CompetitionUpdateParams;
import org.cthub.backend.notification.params.EventResultsParams;
import org.cthub.backend.notification.params.NewEventParams;
import org.cthub.backend.notification.params.TeamUpdateParams;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Covers every {@code EVENT_UPDATE}/{@code NEW_EVENT}/{@code TEAM_UPDATE} shape from spec &sect;2 in
 * both locales, round-tripping the typed params through {@code toParams()}/{@code fromParams()} like
 * the real pipeline does.
 */
class NotificationTextRendererTest {

    private final NotificationTextRenderer renderer = new NotificationTextRenderer(messageSource());

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("notifications/i18n/notifications");
        messageSource.setDefaultLocale(Locale.GERMAN);
        messageSource.setFallbackToSystemLocale(false);
        messageSource.setUseCodeAsDefaultMessage(true);
        return messageSource;
    }

    private RenderedNotification render(NotificationType type, Map<String, String> params, Locale locale) {
        return renderer.render(type, params, locale);
    }

    @Test
    void rendersEventUpdateDateAndLocationChangesInGerman() {
        CompetitionUpdateParams params = baseEventUpdateParams()
            .dateChange(CompetitionUpdateParams.DateChange.CHANGED)
            .dateOld(LocalDate.of(2026, 1, 10))
            .dateNew(LocalDate.of(2026, 1, 17))
            .locationChange(CompetitionUpdateParams.LocationChange.CHANGED)
            .locationNew("Messe Berlin")
            .build();

        RenderedNotification rendered = render(NotificationType.EVENT_UPDATE, params.toParams(), Locale.GERMAN);

        assertThat(rendered.title()).isEqualTo("FLL Regional Berlin");
        assertThat(rendered.bodyLines()).containsExactly(
            "Datum geändert: 10.01.2026 → 17.01.2026",
            "Neuer Ort: Messe Berlin");
    }

    @Test
    void rendersEventUpdateRemovedAndRelistedInEnglish() {
        Map<String, String> removed = baseEventUpdateParams().status(CompetitionUpdateParams.Status.REMOVED).build().toParams();
        Map<String, String> relisted = baseEventUpdateParams().status(CompetitionUpdateParams.Status.RELISTED).build().toParams();

        assertThat(render(NotificationType.EVENT_UPDATE, removed, Locale.ENGLISH).bodyLines())
            .containsExactly("This event is no longer listed.");
        assertThat(render(NotificationType.EVENT_UPDATE, relisted, Locale.ENGLISH).bodyLines())
            .containsExactly("This event is listed again.");
    }

    @Test
    void rendersEventUpdateFollowedTeamsSeparatelyFromTheGenericCount() {
        CompetitionUpdateParams params = baseEventUpdateParams()
            .addedTeams(List.of("Robo Rangers", "Code Crafters", "Byte Busters"))
            .addedCount(5)
            .followedTeams(List.of("Robo Rangers"))
            .build();

        RenderedNotification rendered = render(NotificationType.EVENT_UPDATE, params.toParams(), Locale.ENGLISH);

        assertThat(rendered.bodyLines()).containsExactly(
            "⭐ Robo Rangers registered",
            "5 new teams: Code Crafters, Byte Busters +3");
    }

    @Test
    void omitsGenericTeamsLineWhenOnlyFollowedTeamsAreLeft() {
        CompetitionUpdateParams params = baseEventUpdateParams()
            .addedTeams(List.of("Robo Rangers"))
            .addedCount(1)
            .followedTeams(List.of("Robo Rangers"))
            .build();

        RenderedNotification rendered = render(NotificationType.EVENT_UPDATE, params.toParams(), Locale.ENGLISH);

        assertThat(rendered.bodyLines()).containsExactly("⭐ Robo Rangers registered");
    }

    @Test
    void rendersSingleTeamWithdrewLineInGerman() {
        CompetitionUpdateParams params = baseEventUpdateParams()
            .removedTeams(List.of("Robo Rangers"))
            .removedCount(1)
            .build();

        RenderedNotification rendered = render(NotificationType.EVENT_UPDATE, params.toParams(), Locale.GERMAN);

        assertThat(rendered.bodyLines()).containsExactly("1 Team abgemeldet: Robo Rangers");
    }

    @Test
    void rendersSingleNewEventInBothLocales() {
        NewEventParams params = NewEventParams.builder()
            .competitionId(7L)
            .competitionName("FLL Regional Hamburg")
            .seasonId("2025-2026")
            .competitionType("REGIONAL")
            .country("Germany")
            .date(LocalDate.of(2026, 3, 1))
            .build();

        RenderedNotification de = render(NotificationType.NEW_EVENT, params.toParams(), Locale.GERMAN);
        assertThat(de.title()).isEqualTo("Neues Event: FLL Regional Hamburg");
        assertThat(de.bodyLines()).containsExactly("Regionalwettbewerb · Germany · 01.03.2026");

        RenderedNotification en = render(NotificationType.NEW_EVENT, params.toParams(), Locale.ENGLISH);
        assertThat(en.title()).isEqualTo("New event: FLL Regional Hamburg");
        assertThat(en.bodyLines()).containsExactly("Regional Competition · Germany · 1 Mar 2026");
    }

    @Test
    void rendersNewEventSummaryWithHiddenCount() {
        NewEventParams params = NewEventParams.builder()
            .seasonId("2025-2026")
            .count(8)
            .names(List.of("A", "B", "C", "D", "E"))
            .build();

        RenderedNotification rendered = render(NotificationType.NEW_EVENT, params.toParams(), Locale.ENGLISH);

        assertThat(rendered.title()).isEqualTo("8 new events");
        assertThat(rendered.bodyLines()).containsExactly("A, B, C, D, E +3");
    }

    @Test
    void rendersTeamUpdateLinkedAndUnlinked() {
        TeamUpdateParams linked = TeamUpdateParams.builder()
            .kind(TeamUpdateParams.Kind.LINKED)
            .profileId(42)
            .profileName("Robo Rangers")
            .profileUrl("/teams/42")
            .seasonTeamName("Robo Rangers")
            .seasonId("2025-2026")
            .fllId("DE-123")
            .build();

        RenderedNotification rendered = render(NotificationType.TEAM_UPDATE, linked.toParams(), Locale.ENGLISH);
        assertThat(rendered.title()).isEqualTo("Robo Rangers");
        assertThat(rendered.bodyLines())
            .containsExactly("Robo Rangers (2025-2026) was added to the team profile Robo Rangers.");

        TeamUpdateParams unlinked = TeamUpdateParams.builder()
            .kind(TeamUpdateParams.Kind.UNLINKED)
            .profileId(42)
            .profileName("Robo Rangers")
            .profileUrl("/teams/42")
            .seasonTeamName("Robo Rangers")
            .seasonId("2025-2026")
            .fllId("DE-123")
            .build();

        assertThat(render(NotificationType.TEAM_UPDATE, unlinked.toParams(), Locale.ENGLISH).bodyLines())
            .containsExactly("Robo Rangers (2025-2026) is no longer part of the team profile Robo Rangers. You still follow both.");
    }

    @Test
    void rendersTeamUpdateProfileDeletedInGerman() {
        TeamUpdateParams params = TeamUpdateParams.builder()
            .kind(TeamUpdateParams.Kind.PROFILE_DELETED)
            .profileId(42)
            .profileName("Robo Rangers")
            .profileUrl("/teams/42")
            .teamNames(List.of("Robo Rangers 2024", "Robo Rangers 2025"))
            .teamCount(2)
            .build();

        RenderedNotification rendered = render(NotificationType.TEAM_UPDATE, params.toParams(), Locale.GERMAN);

        assertThat(rendered.bodyLines()).containsExactly(
            "Das Teamprofil Robo Rangers wurde gelöscht. Du folgst jetzt den einzelnen Teams: Robo Rangers 2024, Robo Rangers 2025");
    }

    @Test
    void rendersEventResultsForCompetitionFollowersInGerman() {
        EventResultsParams params = EventResultsParams.builder()
            .competitionId(1)
            .competitionName("FLL Regional Berlin")
            .seasonId("2025-2026")
            .kind(EventResultsParams.Kind.PUBLISHED)
            .scope(EventResultsParams.Scope.FULL)
            .podium(List.of(
                new EventResultsParams.PodiumEntry(1, "Robo Rangers"),
                new EventResultsParams.PodiumEntry(2, "Code Crafters"),
                new EventResultsParams.PodiumEntry(3, "Byte Busters")))
            .teams(List.of(
                new EventResultsParams.TeamResult("Robo Rangers", 1, 2, true, List.of("RESEARCH")),
                new EventResultsParams.TeamResult("Lego Lions", null, null, false, List.of())))
            .build();

        RenderedNotification rendered = render(NotificationType.EVENT_RESULTS, params.toParams(), Locale.GERMAN);

        assertThat(rendered.title()).isEqualTo("FLL Regional Berlin");
        assertThat(rendered.bodyLines()).containsExactly(
            "Die Ergebnisse sind da!",
            "🏆 1. Robo Rangers · 2. Code Crafters · 3. Byte Busters",
            "⭐ Robo Rangers: 1. Platz · qualifiziert · Pokal Forschung · Robot-Game: 2. Platz",
            "⭐ Lego Lions");
    }

    @Test
    void rendersUpdatedEventResultsForTeamFollowersInEnglish() {
        EventResultsParams params = EventResultsParams.builder()
            .competitionId(1)
            .competitionName("FLL Regional Berlin")
            .seasonId("2025-2026")
            .kind(EventResultsParams.Kind.UPDATED)
            .scope(EventResultsParams.Scope.TEAM)
            .teams(List.of(new EventResultsParams.TeamResult("Robo Rangers", 12, 1000, false, List.of("CORE_VALUES"))))
            .build();

        RenderedNotification rendered = render(NotificationType.EVENT_RESULTS, params.toParams(), Locale.ENGLISH);

        assertThat(rendered.bodyLines()).containsExactly(
            "The results were updated.",
            "⭐ Robo Rangers: Place 12 · Core Values award · Robot Game: place 1000");
    }

    @Test
    void authoredTypesAreNotRendered() {
        assertThatThrownBy(() -> renderer.render(NotificationType.ANNOUNCEMENT, Map.of(), Locale.GERMAN))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> renderer.render(NotificationType.WELCOME, Map.of(), Locale.GERMAN))
            .isInstanceOf(IllegalStateException.class);
    }

    private static CompetitionUpdateParams.CompetitionUpdateParamsBuilder baseEventUpdateParams() {
        return CompetitionUpdateParams.builder()
            .competitionId(1)
            .competitionName("FLL Regional Berlin")
            .seasonId("2025-2026")
            .scope(CompetitionUpdateParams.Scope.FULL)
            .addedTeams(List.of())
            .addedCount(0)
            .removedTeams(List.of())
            .removedCount(0)
            .followedTeams(List.of());
    }
}
