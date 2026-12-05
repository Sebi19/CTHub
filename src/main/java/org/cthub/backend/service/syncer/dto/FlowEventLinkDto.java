package org.cthub.backend.service.syncer.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/** An entry of Flow's {@code /public/event-links}: a published Flow event and the Draht venues it belongs to. */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowEventLinkDto {
    @JsonProperty("event_id")
    private Integer eventId; // Competition.flowId
    private String name;
    private String slug;
    // All Draht venues of the event (every program and also past seasons), e.g. [729, 618, 666]
    @JsonProperty("draht_ids")
    private List<Integer> drahtIds;
}
