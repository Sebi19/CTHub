package org.cthub.backend.notification.params;

import lombok.Builder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Typed view of the {@code EVENT_RESULTS} notification params. {@link Scope#FULL} (competition
 * followers) carries the {@code podium}; both scopes carry one {@link TeamResult} per followed team
 * that has a result. Both lists use indexed keys ({@code podium0Place}, {@code team0Name}, ...), as
 * each entry has several fields.
 *
 * <p>{@code teams} is capped to {@value ParamsCodec#MAX_NAMES} entries, {@code podium} to
 * {@value #MAX_PODIUM}.
 */
@Builder
public record EventResultsParams(
    long competitionId,
    String competitionName,
    String seasonId,
    Kind kind,
    Scope scope,
    List<PodiumEntry> podium,
    List<TeamResult> teams
) {

    public static final int MAX_PODIUM = 3;

    /** {@link #PUBLISHED} the first time results show up for the competition, {@link #UPDATED} for corrections. */
    public enum Kind { PUBLISHED, UPDATED }

    public enum Scope { FULL, TEAM }

    public record PodiumEntry(int place, String name) {
    }

    /**
     * @param place         overall (champion) place, or {@code null} if the team isn't ranked
     * @param robotGameRank or {@code null} if the team has no robot game result
     * @param awards        {@code Nomination.AwardCategory} names of the trophies won, besides the place
     */
    public record TeamResult(String name, Integer place, Integer robotGameRank, boolean advancing, List<String> awards) {
        public TeamResult {
            awards = awards == null ? List.of() : List.copyOf(awards);
        }
    }

    public EventResultsParams {
        podium = cap(podium, MAX_PODIUM);
        teams = cap(teams, ParamsCodec.MAX_NAMES);
    }

    public Map<String, String> toParams() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("competitionId", String.valueOf(competitionId));
        map.put("competitionName", competitionName);
        map.put("seasonId", seasonId);
        map.put("kind", kind.name());
        map.put("scope", scope.name());

        for (int i = 0; i < podium.size(); i++) {
            map.put("podium" + i + "Place", String.valueOf(podium.get(i).place()));
            map.put("podium" + i + "Name", podium.get(i).name());
        }

        for (int i = 0; i < teams.size(); i++) {
            TeamResult team = teams.get(i);
            String prefix = "team" + i;
            map.put(prefix + "Name", team.name());
            if (team.place() != null) {
                map.put(prefix + "Place", String.valueOf(team.place()));
            }
            if (team.robotGameRank() != null) {
                map.put(prefix + "RobotGameRank", String.valueOf(team.robotGameRank()));
            }
            if (team.advancing()) {
                map.put(prefix + "Advancing", "true");
            }
            if (!team.awards().isEmpty()) {
                map.put(prefix + "Awards", String.join(",", team.awards()));
            }
        }

        return map;
    }

    public static EventResultsParams fromParams(Map<String, String> params) {
        List<PodiumEntry> podium = new ArrayList<>();
        for (int i = 0; params.containsKey("podium" + i + "Name"); i++) {
            podium.add(new PodiumEntry(Integer.parseInt(params.get("podium" + i + "Place")), params.get("podium" + i + "Name")));
        }

        List<TeamResult> teams = new ArrayList<>();
        for (int i = 0; params.containsKey("team" + i + "Name"); i++) {
            String prefix = "team" + i;
            String awards = params.get(prefix + "Awards");
            teams.add(new TeamResult(
                params.get(prefix + "Name"),
                intOrNull(params.get(prefix + "Place")),
                intOrNull(params.get(prefix + "RobotGameRank")),
                Boolean.parseBoolean(params.get(prefix + "Advancing")),
                awards == null || awards.isBlank() ? List.of() : Arrays.asList(awards.split(","))));
        }

        return EventResultsParams.builder()
            .competitionId(Long.parseLong(params.get("competitionId")))
            .competitionName(params.get("competitionName"))
            .seasonId(params.get("seasonId"))
            .kind(Kind.valueOf(params.get("kind")))
            .scope(Scope.valueOf(params.get("scope")))
            .podium(podium)
            .teams(teams)
            .build();
    }

    private static <T> List<T> cap(List<T> list, int max) {
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        return list.size() <= max ? List.copyOf(list) : List.copyOf(list.subList(0, max));
    }

    private static Integer intOrNull(String value) {
        return value == null ? null : Integer.valueOf(value);
    }
}
