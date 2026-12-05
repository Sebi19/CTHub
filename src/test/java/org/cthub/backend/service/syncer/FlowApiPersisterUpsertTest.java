package org.cthub.backend.service.syncer;

import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Season;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.repository.CompetitionRepository;
import org.cthub.backend.repository.SeasonTeamRepository;
import org.cthub.backend.service.syncer.change.CompetitionChangeSet;
import org.cthub.backend.service.syncer.dto.DrahtContactDto;
import org.cthub.backend.service.syncer.dto.DrahtVenueDto;
import org.cthub.backend.service.syncer.dto.FlowEventLinkDto;
import org.cthub.backend.service.syncer.dto.FlowPublicInfoDto;
import org.cthub.backend.service.syncer.dto.FlowTeamsLaneDto;
import org.cthub.backend.service.syncer.dto.FlowTeamsWrapperDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FlowApiPersisterUpsertTest {

    @Mock CompetitionRepository competitionRepository;
    @Mock SeasonTeamRepository seasonTeamRepository;
    @Mock ApplicationEventPublisher eventPublisher;

    FlowApiPersister persister;
    Season season;

    @BeforeEach
    void setUp() {
        persister = new FlowApiPersister(competitionRepository, seasonTeamRepository, eventPublisher);
        season = Season.builder().id("2026-27").startYear(2026).active(true).build();
        lenient().when(competitionRepository.save(any(Competition.class))).thenAnswer(inv -> {
            Competition c = inv.getArgument(0);
            if (c.getId() == null) c.setId(42L);
            return c;
        });
    }

    @Test
    void drahtOnlyVenueGetsDrahtIdAsUrlPartAndDrahtData() {
        when(competitionRepository.findAllByDrahtIdAndSeasonId(726, "2026-27")).thenReturn(List.of());
        when(competitionRepository.findFirstBySeason_IdAndDrahtIdIsNullAndNameIgnoreCase(anyString(), anyString()))
            .thenReturn(Optional.empty());

        DrahtVenueDto venue = venue(726, "Qualifikation Österreich - Weinviertel", "quali", "de");
        venue.setCapacity(15);
        venue.setRegistered(3);
        venue.setAddress("Hauptstraße 1, Wolkersdorf");
        DrahtContactDto contact = new DrahtContactDto();
        contact.setName("Jane");
        contact.setEmail("jane@example.org");
        venue.setContacts(List.of(contact));

        UpsertResult result = persister.upsertCompetition(season, venue, null, null);

        Competition saved = captureSaved();
        assertThat(result.competitionId()).isEqualTo(42L);
        assertThat(result.changes().created()).isTrue();
        assertThat(saved.getUrlPart()).isEqualTo("726");
        assertThat(saved.getSlug()).isNull();
        assertThat(saved.getFlowId()).isNull();
        assertThat(saved.getType()).isEqualTo(Competition.CompetitionType.QUALIFICATION);
        assertThat(saved.getCountry()).isEqualTo("AT");
        assertThat(saved.getDate()).isEqualTo(LocalDate.of(2027, 2, 27));
        assertThat(saved.getEndDate()).isEqualTo(LocalDate.of(2027, 2, 27));
        assertThat(saved.getMaxTeamCount()).isEqualTo(15);
        assertThat(saved.getRegisteredTeamCount()).isEqualTo(3);
        assertThat(saved.getLocation()).isEqualTo("Hauptstraße 1, Wolkersdorf");
        assertThat(saved.getContact().getContactEmail()).isEqualTo("jane@example.org");
        verify(competitionRepository, never()).renameQualificationUrlPart(anyString(), anyString(), anyString());
    }

    @Test
    void existingDrahtOnlyCompetitionMovesToSlugUrlPartAndRenamesReferences() {
        Competition existing = Competition.builder()
            .id(7L).season(season).drahtId(726).urlPart("726").name("Weinviertel")
            .type(Competition.CompetitionType.QUALIFICATION).active(true).build();
        when(competitionRepository.findAllByDrahtIdAndSeasonId(726, "2026-27")).thenReturn(List.of(existing));
        when(competitionRepository.findByUrlPartAndSeasonId("quali-weinviertel", "2026-27")).thenReturn(Optional.empty());

        persister.upsertCompetition(season,
            venue(726, "Qualifikation Österreich - Weinviertel", "quali", "de"),
            link(999, "quali-weinviertel-c"), null);

        assertThat(existing.getUrlPart()).isEqualTo("quali-weinviertel");
        assertThat(existing.getSlug()).isEqualTo("quali-weinviertel-c");
        assertThat(existing.getFlowId()).isEqualTo(999);
        verify(competitionRepository).renameQualificationUrlPart("2026-27", "726", "quali-weinviertel");
    }

    @Test
    void keepsUrlPartWhenSlugUrlPartIsTakenByAnotherCompetition() {
        Competition existing = Competition.builder()
            .id(7L).season(season).drahtId(618).urlPart("618").name("Chur")
            .type(Competition.CompetitionType.REGIONAL).active(true).build();
        Competition other = Competition.builder().id(8L).season(season).urlPart("chur").build();
        when(competitionRepository.findAllByDrahtIdAndSeasonId(618, "2026-27")).thenReturn(List.of(existing));
        when(competitionRepository.findByUrlPartAndSeasonId("chur", "2026-27")).thenReturn(Optional.of(other));

        persister.upsertCompetition(season, venue(618, "Chur", "regio", "ch"), link(5, "chur"), null);

        assertThat(existing.getUrlPart()).isEqualTo("618");
        verify(competitionRepository, never()).renameQualificationUrlPart(anyString(), anyString(), anyString());
    }

    @Test
    void losingTheFlowLinkKeepsUrlPartAndFlowIdButClearsSlug() {
        Competition existing = Competition.builder()
            .id(7L).season(season).drahtId(618).flowId(5).slug("chur").urlPart("chur").name("Chur")
            .type(Competition.CompetitionType.REGIONAL).active(true).build();
        when(competitionRepository.findAllByDrahtIdAndSeasonId(618, "2026-27")).thenReturn(List.of(existing));

        persister.upsertCompetition(season, venue(618, "Chur", "regio", "ch"), null, null);

        assertThat(existing.getUrlPart()).isEqualTo("chur");
        assertThat(existing.getFlowId()).isEqualTo(5);
        assertThat(existing.getSlug()).isNull();
    }

    @Test
    void reactivatesDeactivatedCompetitionThatIsBackInDraht() {
        Competition existing = Competition.builder()
            .id(1004L).season(season).drahtId(754).flowId(253).slug("quali-rockenhausen").urlPart("quali-rockenhausen")
            .name("Qualifikation Deutschland - Rockenhausen").type(Competition.CompetitionType.QUALIFICATION)
            .active(false).build();
        when(competitionRepository.findAllByDrahtIdAndSeasonId(754, "2026-27")).thenReturn(List.of(existing));

        UpsertResult result = persister.upsertCompetition(season,
            venue(754, "Qualifikation Deutschland - Rockenhausen", "quali", "de"),
            link(253, "quali-rockenhausen"), null);

        assertThat(result.active()).isTrue();
        assertThat(existing.isActive()).isTrue();
        assertThat(result.changes().status()).isNotNull();
    }

    @Test
    void publicInfoWithoutChallengeLaneUnregistersTeams() {
        Competition existing = Competition.builder()
            .id(1004L).season(season).drahtId(754).flowId(253).slug("quali-rockenhausen").urlPart("quali-rockenhausen")
            .name("Qualifikation Deutschland - Rockenhausen").type(Competition.CompetitionType.QUALIFICATION)
            .registeredTeamCount(1).active(true).build();
        SeasonTeam team = SeasonTeam.builder().id(5L).season(season).fllId("1234").name("Bots")
            .registeredCompetitions(new HashSet<>(Set.of(existing))).active(true).build();
        when(competitionRepository.findAllByDrahtIdAndSeasonId(754, "2026-27")).thenReturn(List.of(existing));
        when(seasonTeamRepository.findByRegisteredCompetitionsContains(existing)).thenReturn(List.of(team));

        FlowPublicInfoDto publicInfo = new FlowPublicInfoDto();
        FlowTeamsWrapperDto teams = new FlowTeamsWrapperDto();
        teams.setLanes(new FlowTeamsLaneDto[0]);
        publicInfo.setTeams(teams);

        UpsertResult result = persister.upsertCompetition(season,
            venue(754, "Qualifikation Deutschland - Rockenhausen", "quali", "de"),
            link(253, "quali-rockenhausen"), publicInfo);

        assertThat(existing.getRegisteredTeamCount()).isZero();
        assertThat(team.getRegisteredCompetitions()).doesNotContain(existing);
        assertThat(team.isActive()).isFalse();
        assertThat(result.changes().removedSeasonTeams()).extracting(CompetitionChangeSet.TeamRef::id).containsExactly(5L);
    }

    @Test
    void mapsDrahtTypesAndSlugs() {
        assertThat(FlowApiPersister.mapType("regio")).isEqualTo(Competition.CompetitionType.REGIONAL);
        assertThat(FlowApiPersister.mapType("quali")).isEqualTo(Competition.CompetitionType.QUALIFICATION);
        assertThat(FlowApiPersister.mapType("final")).isEqualTo(Competition.CompetitionType.FINAL);
        assertThat(FlowApiPersister.mapType("other")).isNull();
        assertThat(FlowApiPersister.urlPartFromSlug("chur-c")).isEqualTo("chur");
        assertThat(FlowApiPersister.urlPartFromSlug("bonn-ec")).isEqualTo("bonn");
        assertThat(FlowApiPersister.urlPartFromSlug("finale")).isEqualTo("finale");
    }

    private Competition captureSaved() {
        ArgumentCaptor<Competition> captor = ArgumentCaptor.forClass(Competition.class);
        verify(competitionRepository).save(captor.capture());
        return captor.getValue();
    }

    private DrahtVenueDto venue(Integer id, String name, String type, String country) {
        DrahtVenueDto dto = new DrahtVenueDto();
        dto.setId(id);
        dto.setName(name);
        dto.setProgram("challenge");
        dto.setType(type);
        dto.setCountry(country);
        dto.setDate("2027-02-27");
        dto.setEndDate("");
        return dto;
    }

    private FlowEventLinkDto link(Integer eventId, String slug) {
        FlowEventLinkDto dto = new FlowEventLinkDto();
        dto.setEventId(eventId);
        dto.setSlug(slug);
        return dto;
    }
}
