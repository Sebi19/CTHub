package org.cthub.backend.mapper;

import org.cthub.backend.dto.follow.FollowCompetitionSummaryDto;
import org.cthub.backend.dto.follow.FollowDto;
import org.cthub.backend.dto.follow.FollowSeasonTeamSummaryDto;
import org.cthub.backend.dto.follow.FollowTeamProfileSummaryDto;
import org.cthub.backend.follow.Follow;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.model.TeamProfile;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(componentModel = "spring")
public interface FollowMapper {

    @Mapping(target = "competition", source = "competition")
    @Mapping(target = "seasonTeam", source = "seasonTeam")
    @Mapping(target = "teamProfile", source = "teamProfile")
    FollowDto toDto(Follow follow);

    List<FollowDto> toDtos(List<Follow> follows);

    @Mapping(target = "seasonId", source = "season.id")
    FollowCompetitionSummaryDto toCompetitionSummaryDto(Competition competition);

    @Mapping(target = "seasonId", source = "season.id")
    FollowSeasonTeamSummaryDto toSeasonTeamSummaryDto(SeasonTeam seasonTeam);

    FollowTeamProfileSummaryDto toTeamProfileSummaryDto(TeamProfile teamProfile);
}
