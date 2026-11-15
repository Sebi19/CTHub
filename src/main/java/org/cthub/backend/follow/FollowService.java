package org.cthub.backend.follow;

import lombok.RequiredArgsConstructor;
import org.cthub.backend.dto.follow.FollowDto;
import org.cthub.backend.exception.ApiException;
import org.cthub.backend.mapper.FollowMapper;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.model.TeamProfile;
import org.cthub.backend.repository.CompetitionRepository;
import org.cthub.backend.repository.SeasonTeamRepository;
import org.cthub.backend.repository.TeamProfileRepository;
import org.cthub.backend.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Follows of competitions, season teams, and team profiles. A season team that is linked to a
 * {@link TeamProfile} always follows/unfollows through the profile instead (one click on either
 * page controls the same follow) - see §1.6 of the notifications spec.
 */
@Service
@RequiredArgsConstructor
public class FollowService {

    /** Keeps IN-lists well below Postgres' bind-parameter limit on broadcasts. */
    private static final int LOOKUP_CHUNK = 1000;

    private final FollowRepository followRepository;
    private final CompetitionRepository competitionRepository;
    private final SeasonTeamRepository seasonTeamRepository;
    private final TeamProfileRepository teamProfileRepository;
    private final UserRepository userRepository;
    private final FollowMapper followMapper;

    @Transactional
    public FollowDto followCompetition(long userId, long competitionId) {
        Competition competition = findCompetition(competitionId);
        Follow follow = followRepository.findByUserIdAndCompetitionId(userId, competitionId)
            .orElseGet(() -> followRepository.save(Follow.builder()
                .user(userRepository.getReferenceById(userId))
                .targetType(FollowTargetType.COMPETITION)
                .competition(competition)
                .build()));
        return followMapper.toDto(follow);
    }

    @Transactional
    public void unfollowCompetition(long userId, long competitionId) {
        findCompetition(competitionId);
        followRepository.deleteByUserIdAndCompetitionId(userId, competitionId);
    }

    /** Follows the linked {@link TeamProfile} when the season team is linked, else the season team itself. */
    @Transactional
    public FollowDto followTeam(long userId, String seasonId, String fllId) {
        SeasonTeam team = findSeasonTeam(seasonId, fllId);
        TeamProfile linkedProfile = linkedProfileOf(team);
        return linkedProfile != null ? followProfileEntity(userId, linkedProfile) : followSeasonTeamEntity(userId, team);
    }

    @Transactional
    public void unfollowTeam(long userId, String seasonId, String fllId) {
        SeasonTeam team = findSeasonTeam(seasonId, fllId);
        TeamProfile linkedProfile = linkedProfileOf(team);
        if (linkedProfile != null) {
            followRepository.deleteByUserIdAndTeamProfileId(userId, linkedProfile.getId());
        } else {
            followRepository.deleteByUserIdAndSeasonTeamId(userId, team.getId());
        }
    }

    @Transactional
    public FollowDto followProfile(long userId, String customUrl) {
        return followProfileEntity(userId, findProfile(customUrl));
    }

    @Transactional
    public void unfollowProfile(long userId, String customUrl) {
        TeamProfile profile = findProfile(customUrl);
        followRepository.deleteByUserIdAndTeamProfileId(userId, profile.getId());
    }

    @Transactional(readOnly = true)
    public List<FollowDto> list(long userId) {
        return followMapper.toDtos(followRepository.findByUserIdWithDetails(userId));
    }

    @Transactional(readOnly = true)
    public Set<Long> competitionFollowers(long competitionId) {
        return new LinkedHashSet<>(followRepository.findUserIdsByCompetitionId(competitionId));
    }

    /**
     * Followers of any of {@code seasonTeamIds}, direct or via a linked profile: {@code userId ->
     * the subset of seasonTeamIds they follow}.
     */
    @Transactional(readOnly = true)
    public Map<Long, Set<Long>> teamFollowers(Collection<Long> seasonTeamIds) {
        if (seasonTeamIds == null || seasonTeamIds.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(seasonTeamIds));
        Map<Long, Set<Long>> result = new HashMap<>();
        for (int i = 0; i < ids.size(); i += LOOKUP_CHUNK) {
            List<Long> chunk = ids.subList(i, Math.min(i + LOOKUP_CHUNK, ids.size()));
            addPairs(result, followRepository.findDirectSeasonTeamFollowers(chunk));
            addPairs(result, followRepository.findProfileFollowersForSeasonTeams(chunk));
        }
        return result;
    }

    private FollowDto followSeasonTeamEntity(long userId, SeasonTeam team) {
        Follow follow = followRepository.findByUserIdAndSeasonTeamId(userId, team.getId())
            .orElseGet(() -> followRepository.save(Follow.builder()
                .user(userRepository.getReferenceById(userId))
                .targetType(FollowTargetType.SEASON_TEAM)
                .seasonTeam(team)
                .build()));
        return followMapper.toDto(follow);
    }

    private FollowDto followProfileEntity(long userId, TeamProfile profile) {
        Follow follow = followRepository.findByUserIdAndTeamProfileId(userId, profile.getId())
            .orElseGet(() -> followRepository.save(Follow.builder()
                .user(userRepository.getReferenceById(userId))
                .targetType(FollowTargetType.TEAM_PROFILE)
                .teamProfile(profile)
                .build()));
        return followMapper.toDto(follow);
    }

    private static TeamProfile linkedProfileOf(SeasonTeam team) {
        return team.getSeasonTeamProfile() != null ? team.getSeasonTeamProfile().getTeamProfile() : null;
    }

    private Competition findCompetition(long competitionId) {
        return competitionRepository.findById(competitionId)
            .orElseThrow(() -> ApiException.notFound("COMPETITION_NOT_FOUND", "Unknown competition: " + competitionId));
    }

    private SeasonTeam findSeasonTeam(String seasonId, String fllId) {
        return seasonTeamRepository.findBySeasonIdAndFllIdWithDetails(seasonId, fllId)
            .orElseThrow(() -> ApiException.notFound("SEASON_TEAM_NOT_FOUND", "Unknown team: " + seasonId + "/" + fllId));
    }

    private TeamProfile findProfile(String customUrl) {
        return teamProfileRepository.findByCustomUrl(customUrl)
            .orElseThrow(() -> ApiException.notFound("TEAM_PROFILE_NOT_FOUND", "Unknown team profile: " + customUrl));
    }

    private static void addPairs(Map<Long, Set<Long>> result, List<Object[]> pairs) {
        for (Object[] pair : pairs) {
            Long userId = (Long) pair[0];
            Long seasonTeamId = (Long) pair[1];
            result.computeIfAbsent(userId, k -> new LinkedHashSet<>()).add(seasonTeamId);
        }
    }
}
