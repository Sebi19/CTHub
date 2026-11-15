package org.cthub.backend.notification.params;

import lombok.Builder;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.cthub.backend.notification.params.ParamsCodec.*;

/**
 * Typed view of the {@code NEW_EVENT} notification params (spec &sect;2.2). Exactly one of the two
 * shapes applies per notification: {@link #isSingle()} true means a single matching competition
 * ({@code competitionId}/{@code competitionName}/{@code competitionType}/{@code country}/{@code date}
 * are set), false means a summary of more than one match ({@code count}/{@code names} are set).
 */
@Builder
public record NewEventParams(
    Long competitionId,
    String competitionName,
    String seasonId,
    String competitionType,
    String country,
    LocalDate date,
    Integer count,
    List<String> names
) {

    public NewEventParams {
        names = capNames(names);
    }

    public boolean isSingle() {
        return competitionId != null;
    }

    public Map<String, String> toParams() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("seasonId", seasonId);

        if (isSingle()) {
            map.put("competitionId", String.valueOf(competitionId));
            map.put("competitionName", competitionName);
            map.put("competitionType", competitionType);
            map.put("country", country);
            map.put("date", date.toString());
        } else {
            map.put("count", String.valueOf(count));
            map.put("names", joinNames(names));
        }

        return map;
    }

    public static NewEventParams fromParams(Map<String, String> params) {
        boolean single = params.containsKey("competitionId");

        return NewEventParams.builder()
            .seasonId(params.get("seasonId"))
            .competitionId(single ? Long.valueOf(params.get("competitionId")) : null)
            .competitionName(single ? params.get("competitionName") : null)
            .competitionType(single ? params.get("competitionType") : null)
            .country(single ? params.get("country") : null)
            .date(single ? dateOrNull(params.get("date")) : null)
            .count(single ? null : Integer.valueOf(params.get("count")))
            .names(single ? List.of() : splitNames(params.get("names")))
            .build();
    }
}
