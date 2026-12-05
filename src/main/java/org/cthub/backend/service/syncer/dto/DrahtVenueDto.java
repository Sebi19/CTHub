package org.cthub.backend.service.syncer.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.List;

/**
 * A venue from Draht's {@code /venues?types=regio,quali,final}, the source of truth for which
 * competitions exist. Flow events reference it via {@code FlowEventLinkDto.drahtIds}.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class DrahtVenueDto {
    private Integer id; // Competition.drahtId
    private String name;
    private String program; // "challenge", "explore", ...
    private String type; // "regio", "quali", "final"
    private String country;
    private String address;
    private String location;
    private List<DrahtContactDto> contacts;
    private Double lat;
    private Double lon;
    private String date;
    private String endDate;
    private Integer capacity;
    private Integer registered;
    private DrahtVenueRefDto qualifiesTo; // next competition (regional -> qualification, qualification -> final)
    private Integer qualiSpots; // nullable
}