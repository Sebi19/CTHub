package org.cthub.backend.follow;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface FollowRepository extends JpaRepository<Follow, Long> {

    Optional<Follow> findByUserIdAndCompetitionId(long userId, long competitionId);

    Optional<Follow> findByUserIdAndSeasonTeamId(long userId, long seasonTeamId);

    Optional<Follow> findByUserIdAndTeamProfileId(long userId, long teamProfileId);

    boolean existsByUserIdAndSeasonTeamId(long userId, long seasonTeamId);

    List<Follow> findBySeasonTeamId(long seasonTeamId);

    List<Follow> findByTeamProfileId(long teamProfileId);

    @Modifying
    @Query("delete from Follow f where f.user.id = :userId and f.competition.id = :competitionId")
    void deleteByUserIdAndCompetitionId(@Param("userId") long userId, @Param("competitionId") long competitionId);

    @Modifying
    @Query("delete from Follow f where f.user.id = :userId and f.seasonTeam.id = :seasonTeamId")
    void deleteByUserIdAndSeasonTeamId(@Param("userId") long userId, @Param("seasonTeamId") long seasonTeamId);

    @Modifying
    @Query("delete from Follow f where f.user.id = :userId and f.teamProfile.id = :teamProfileId")
    void deleteByUserIdAndTeamProfileId(@Param("userId") long userId, @Param("teamProfileId") long teamProfileId);

    @Query("""
        select f from Follow f
        left join fetch f.competition c
        left join fetch c.season
        left join fetch f.seasonTeam st
        left join fetch st.season
        left join fetch f.teamProfile
        where f.user.id = :userId
        order by f.createdAt desc
        """)
    List<Follow> findByUserIdWithDetails(@Param("userId") long userId);

    @Query("select f.user.id from Follow f where f.competition.id = :competitionId")
    List<Long> findUserIdsByCompetitionId(@Param("competitionId") long competitionId);

    /** Direct SEASON_TEAM follows among {@code seasonTeamIds}: {@code [userId, seasonTeamId]} pairs. */
    @Query("select f.user.id, f.seasonTeam.id from Follow f where f.seasonTeam.id in :seasonTeamIds")
    List<Object[]> findDirectSeasonTeamFollowers(@Param("seasonTeamIds") Collection<Long> seasonTeamIds);

    /**
     * TEAM_PROFILE follows that reach {@code seasonTeamIds} via their profile link:
     * {@code [userId, seasonTeamId]} pairs.
     */
    @Query("""
        select f.user.id, stp.seasonTeam.id from Follow f
        join SeasonTeamProfile stp on stp.teamProfile.id = f.teamProfile.id
        where stp.seasonTeam.id in :seasonTeamIds
        """)
    List<Object[]> findProfileFollowersForSeasonTeams(@Param("seasonTeamIds") Collection<Long> seasonTeamIds);
}
