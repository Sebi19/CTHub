package org.cthub.backend.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.dto.competition.CompetitionDetailDto;
import org.cthub.backend.dto.competition.CompetitionResultsDto;
import org.cthub.backend.dto.competition.CompetitionShortInfoDto;
import org.cthub.backend.mapper.CompetitionMapper;
import org.cthub.backend.mapper.SeasonTeamMapper;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Nomination;
import org.cthub.backend.model.Place;
import org.cthub.backend.model.RobotGameResult;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.repository.CompetitionRepository;
import org.cthub.backend.repository.NominationRepository;
import org.cthub.backend.repository.PlaceRepository;
import org.cthub.backend.repository.RobotGameResultRepository;
import org.cthub.backend.repository.SeasonTeamRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class CompetitionService {

    private static final Pattern DRAHT_ID_PATTERN = Pattern.compile("\\d{1,9}");

    private final CompetitionRepository competitionRepository;
    private final SeasonTeamRepository seasonTeamRepository;
    private final PlaceRepository placeRepository;
    private final NominationRepository nominationRepository;
    private final RobotGameResultRepository robotGameResultRepository;
    private final CompetitionMapper competitionMapper;
    private final SeasonTeamMapper teamMapper;


    @Transactional(readOnly = true)
    public CompetitionDetailDto getCompetitionDetails(String seasonId, String urlPart) {

        // 1. Get the base competition using BOTH identifiers. Numeric URL parts are also resolved as
        // Draht id, so links created before a competition had a Flow slug keep working (the frontend
        // redirects to the returned urlPart).
        Competition competition = competitionRepository.findByUrlPartAndSeasonId(urlPart, seasonId)
            .or(() -> findByDrahtId(seasonId, urlPart))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Competition not found"));

        Long compId = competition.getId();
        CompetitionDetailDto detailDto = competitionMapper.toBaseDetailDto(competition);

        // 2. Fetch SeasonTeams and map them to TeamDtos
        List<SeasonTeam> seasonTeams = seasonTeamRepository.findRegisteredTeamsByCompetitionId(compId);
        detailDto.setRegisteredTeams(teamMapper.toTeamDtoList(seasonTeams));

        // Fetch next competition
        if (competition.getQualificationUrlPart() != null) {
            competitionRepository.findByUrlPartAndSeasonId(competition.getQualificationUrlPart(), seasonId)
                .ifPresentOrElse(
                    nextComp -> detailDto.setNextCompetition(competitionMapper.toShortInfoDto(nextComp)),
                    () -> log.warn("Next competition '{}' of {} not found in season {}",
                        competition.getQualificationUrlPart(), competition.getName(), seasonId));
        }

        // Fetch previous competitions
        if (competition.getType() != Competition.CompetitionType.REGIONAL) {
            List<Competition> relatedComps = competitionRepository.findAllBySeasonIdAndQualificationUrlPart(seasonId, competition.getUrlPart());
            detailDto.setPreviousCompetitions(relatedComps.stream()
                .filter(c -> !c.getId().equals(compId)) // Exclude current comp
                .map(competitionMapper::toShortInfoDto)
                .toList());
        }

        if (competition.isResultsAvailable()) {
            List<Place> places = placeRepository.findAllByCompetitionId(compId);
            List<Nomination> nominations = nominationRepository.findAllByCompetitionId(compId);
            List<RobotGameResult> robotGames = robotGameResultRepository.findAllByCompetitionId(compId);

            CompetitionResultsDto resultsDto = CompetitionResultsDto.builder()
                .places(places.stream().map(competitionMapper::toPlaceDto).toList())
                .nominations(nominations.stream().map(competitionMapper::toNominationDto).toList())
                .robotGameEntries(robotGames.stream().map(competitionMapper::toRobotGameEntryDto).toList())
                .build();

            detailDto.setResults(resultsDto);

            long advancing = places.stream().filter(Place::isAdvancing).count();
            if (advancing > 0 && competition.getType() != Competition.CompetitionType.FINAL) {
                detailDto.setQualificationSpots((int) advancing);
            }
        }

        return detailDto;
    }

    private Optional<Competition> findByDrahtId(String seasonId, String urlPart) {
        if (!DRAHT_ID_PATTERN.matcher(urlPart).matches()) return Optional.empty();
        return competitionRepository.findAllByDrahtIdAndSeasonId(Integer.parseInt(urlPart), seasonId)
            .stream()
            .findFirst();
    }

    @Transactional(readOnly = true)
    public List<CompetitionShortInfoDto> getCompetitionsForSeason(String seasonId) {
        List<Competition> competitions = competitionRepository.findAllBySeasonId(seasonId);
        return competitions.stream()
                .map(competitionMapper::toShortInfoDto)
                .toList();
    }
}
