package org.cthub.backend.service.syncer;

import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Season;
import org.cthub.backend.repository.CompetitionRepository;
import org.cthub.backend.repository.SeasonTeamRepository;
import org.cthub.backend.service.syncer.dto.DrahtVenueDto;
import org.cthub.backend.service.syncer.dto.DrahtVenueRefDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FlowApiPersisterQualificationTest {

    @Mock CompetitionRepository competitionRepository;
    @Mock SeasonTeamRepository seasonTeamRepository;
    @Mock ApplicationEventPublisher eventPublisher;

    FlowApiPersister persister;
    Season season;

    @BeforeEach
    void setUp() {
        persister = new FlowApiPersister(competitionRepository, seasonTeamRepository, eventPublisher);
        season = Season.builder().id("2026-27").startYear(2026).active(true).build();
    }

    @Test
    void linksRegionalToQualificationAndQualificationToFinalByDrahtId() {
        Competition regional = comp(1L, 618, "chur", Competition.CompetitionType.REGIONAL);
        Competition quali = comp(2L, 729, "chur-quali", Competition.CompetitionType.QUALIFICATION);
        Competition fin = comp(3L, 653, "finale", Competition.CompetitionType.FINAL);
        when(competitionRepository.findAllBySeason(season)).thenReturn(List.of(regional, quali, fin));

        persister.linkQualifications(season, Map.of(
            618, venue(618, 729),
            729, venue(729, 653)));

        assertThat(regional.getQualificationUrlPart()).isEqualTo("chur-quali");
        assertThat(quali.getQualificationUrlPart()).isEqualTo("finale");
        assertThat(fin.getQualificationUrlPart()).isNull();
    }

    @Test
    void keepsExistingLinkWhenTargetIsUnknownOrMissing() {
        Competition regional = comp(1L, 618, "chur", Competition.CompetitionType.REGIONAL);
        regional.setQualificationUrlPart("old-quali");
        Competition other = comp(2L, 619, "eisenach", Competition.CompetitionType.REGIONAL);
        other.setQualificationUrlPart("other-quali");
        when(competitionRepository.findAllBySeason(season)).thenReturn(List.of(regional, other));

        persister.linkQualifications(season, Map.of(
            618, venue(618, 999),     // target not in DB
            619, venue(619, null)));  // no qualifiesTo

        assertThat(regional.getQualificationUrlPart()).isEqualTo("old-quali");
        assertThat(other.getQualificationUrlPart()).isEqualTo("other-quali");
        verify(competitionRepository, never()).saveAll(anyList());
    }

    private Competition comp(Long id, Integer drahtId, String urlPart, Competition.CompetitionType type) {
        return Competition.builder()
            .id(id).season(season).drahtId(drahtId).urlPart(urlPart).name(urlPart)
            .type(type).active(true).build();
    }

    private DrahtVenueDto venue(Integer id, Integer qualifiesTo) {
        DrahtVenueDto dto = new DrahtVenueDto();
        dto.setId(id);
        if (qualifiesTo != null) {
            DrahtVenueRefDto ref = new DrahtVenueRefDto();
            ref.setId(qualifiesTo);
            dto.setQualifiesTo(ref);
        }
        return dto;
    }
}
