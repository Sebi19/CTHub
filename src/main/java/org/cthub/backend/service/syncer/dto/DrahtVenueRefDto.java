package org.cthub.backend.service.syncer.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class DrahtVenueRefDto {
    private Integer id; // Draht venue id (Competition.drahtId)
    private String name;
    private String nameEn;
}
