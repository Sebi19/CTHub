package org.cthub.backend.notification.params;

import lombok.Builder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.cthub.backend.notification.params.ParamsCodec.*;

/**
 * Typed view of the {@code TEAM_UPDATE} notification params (spec &sect;2.3). Fields that apply only
 * to specific {@link Kind}s are {@code null}/absent otherwise: {@code seasonTeamName}/{@code seasonId}/
 * {@code fllId} for {@link Kind#LINKED}/{@link Kind#UNLINKED}, {@code teamNames}/{@code teamCount} for
 * {@link Kind#PROFILE_DELETED}.
 */
@Builder
public record TeamUpdateParams(
    Kind kind,
    long profileId,
    String profileName,
    String profileUrl,
    String seasonTeamName,
    String seasonId,
    String fllId,
    List<String> teamNames,
    Integer teamCount
) {

    public enum Kind { LINKED, UNLINKED, PROFILE_DELETED }

    public TeamUpdateParams {
        teamNames = capNames(teamNames);
    }

    public Map<String, String> toParams() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("kind", kind.name());
        map.put("profileId", String.valueOf(profileId));
        map.put("profileName", profileName);
        map.put("profileUrl", profileUrl);

        switch (kind) {
            case LINKED, UNLINKED -> {
                map.put("seasonTeamName", seasonTeamName);
                map.put("seasonId", seasonId);
                map.put("fllId", fllId);
            }
            case PROFILE_DELETED -> {
                map.put("teamNames", joinNames(teamNames));
                map.put("teamCount", String.valueOf(teamCount));
            }
        }

        return map;
    }

    public static TeamUpdateParams fromParams(Map<String, String> params) {
        Kind kind = Kind.valueOf(params.get("kind"));

        return TeamUpdateParams.builder()
            .kind(kind)
            .profileId(Long.parseLong(params.get("profileId")))
            .profileName(params.get("profileName"))
            .profileUrl(params.get("profileUrl"))
            .seasonTeamName(params.get("seasonTeamName"))
            .seasonId(params.get("seasonId"))
            .fllId(params.get("fllId"))
            .teamNames(splitNames(params.get("teamNames")))
            .teamCount(kind == Kind.PROFILE_DELETED ? intOrZero(params.get("teamCount")) : null)
            .build();
    }
}
