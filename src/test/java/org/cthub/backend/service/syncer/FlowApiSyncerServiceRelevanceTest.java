package org.cthub.backend.service.syncer;

import org.cthub.backend.model.Season;
import org.cthub.backend.service.syncer.dto.DrahtVenueDto;
import org.cthub.backend.service.syncer.dto.FlowEventLinkDto;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FlowApiSyncerServiceRelevanceTest {

    private final Season season = Season.builder().id("2026-27").startYear(2026).active(true).build();

    @Test
    void keepsPlacesContainingHause() {
        assertThat(FlowApiSyncerService.isRelevant(season,
            venue("Qualifikation Deutschland - Rockenhausen", "2027-03-04"), link("quali-rockenhausen"))).isTrue();
        assertThat(FlowApiSyncerService.isRelevant(season,
            venue("Rockenhausen", "2027-03-03"), link("rockenhausen"))).isTrue();
    }

    @Test
    void excludesAtHomeEventsOtherProgramsAndOtherSeasons() {
        assertThat(FlowApiSyncerService.isRelevant(season, venue("Zu Hause - DE", ""), null)).isFalse();
        assertThat(FlowApiSyncerService.isRelevant(season, venue("Remote", ""), link("zu-hause-de"))).isFalse();
        assertThat(FlowApiSyncerService.isRelevant(season, venue("Chur", "2026-07-31"), null)).isFalse();

        DrahtVenueDto explore = venue("Chur", "2026-12-01");
        explore.setProgram("explore");
        assertThat(FlowApiSyncerService.isRelevant(season, explore, null)).isFalse();
    }

    private DrahtVenueDto venue(String name, String date) {
        DrahtVenueDto dto = new DrahtVenueDto();
        dto.setId(1);
        dto.setName(name);
        dto.setProgram("challenge");
        dto.setDate(date);
        return dto;
    }

    private FlowEventLinkDto link(String slug) {
        FlowEventLinkDto dto = new FlowEventLinkDto();
        dto.setEventId(1);
        dto.setSlug(slug);
        return dto;
    }
}
