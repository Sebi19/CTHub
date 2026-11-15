package org.cthub.backend.notification.params;

import lombok.Builder;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.cthub.backend.notification.params.ParamsCodec.*;

/**
 * Typed view of the {@code EVENT_UPDATE} notification params (spec &sect;2.1). Producers (the sync
 * change-detection pipeline, Phase 4) build one of these per recipient with {@link #builder()} and
 * convert it with {@link #toParams()}; {@link org.cthub.backend.notification.render.NotificationTextRenderer}
 * reads it back with {@link #fromParams(Map)}.
 *
 * <p>{@code addedTeams}/{@code removedTeams}/{@code followedTeams} are capped to
 * {@value ParamsCodec#MAX_NAMES} entries here; the matching {@code *Count} field always carries the
 * true total, even when it exceeds the capped list.
 */
@Builder
public record CompetitionUpdateParams(
    long competitionId,
    String competitionName,
    String seasonId,
    Scope scope,
    DateChange dateChange,
    LocalDate dateOld,
    LocalDate endDateOld,
    LocalDate dateNew,
    LocalDate endDateNew,
    LocationChange locationChange,
    String locationNew,
    Status status,
    List<String> addedTeams,
    int addedCount,
    List<String> removedTeams,
    int removedCount,
    List<String> followedTeams
) {

    public enum Scope { FULL, TEAM }

    public enum DateChange { ANNOUNCED, CHANGED }

    public enum LocationChange { ANNOUNCED, CHANGED }

    public enum Status { REMOVED, RELISTED }

    public CompetitionUpdateParams {
        addedTeams = capNames(addedTeams);
        removedTeams = capNames(removedTeams);
        followedTeams = capNames(followedTeams);
    }

    public Map<String, String> toParams() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("competitionId", String.valueOf(competitionId));
        map.put("competitionName", competitionName);
        map.put("seasonId", seasonId);
        map.put("scope", scope.name());

        if (dateChange != null) {
            map.put("dateChange", dateChange.name());
            putIfPresent(map, "dateOld", dateOld);
            putIfPresent(map, "endDateOld", endDateOld);
            putIfPresent(map, "dateNew", dateNew);
            putIfPresent(map, "endDateNew", endDateNew);
        }

        if (locationChange != null) {
            map.put("locationChange", locationChange.name());
            map.put("locationNew", locationNew);
        }

        if (status != null) {
            map.put("status", status.name());
        }

        if (!addedTeams.isEmpty() || addedCount > 0) {
            map.put("addedTeams", joinNames(addedTeams));
            map.put("addedCount", String.valueOf(addedCount));
        }

        if (!removedTeams.isEmpty() || removedCount > 0) {
            map.put("removedTeams", joinNames(removedTeams));
            map.put("removedCount", String.valueOf(removedCount));
        }

        if (!followedTeams.isEmpty()) {
            map.put("followedTeams", joinNames(followedTeams));
        }

        return map;
    }

    public static CompetitionUpdateParams fromParams(Map<String, String> params) {
        return CompetitionUpdateParams.builder()
            .competitionId(Long.parseLong(params.get("competitionId")))
            .competitionName(params.get("competitionName"))
            .seasonId(params.get("seasonId"))
            .scope(Scope.valueOf(params.get("scope")))
            .dateChange(enumOrNull(params.get("dateChange"), DateChange::valueOf))
            .dateOld(dateOrNull(params.get("dateOld")))
            .endDateOld(dateOrNull(params.get("endDateOld")))
            .dateNew(dateOrNull(params.get("dateNew")))
            .endDateNew(dateOrNull(params.get("endDateNew")))
            .locationChange(enumOrNull(params.get("locationChange"), LocationChange::valueOf))
            .locationNew(params.get("locationNew"))
            .status(enumOrNull(params.get("status"), Status::valueOf))
            .addedTeams(splitNames(params.get("addedTeams")))
            .addedCount(intOrZero(params.get("addedCount")))
            .removedTeams(splitNames(params.get("removedTeams")))
            .removedCount(intOrZero(params.get("removedCount")))
            .followedTeams(splitNames(params.get("followedTeams")))
            .build();
    }

    private static void putIfPresent(Map<String, String> map, String key, LocalDate value) {
        if (value != null) {
            map.put(key, value.toString());
        }
    }
}
