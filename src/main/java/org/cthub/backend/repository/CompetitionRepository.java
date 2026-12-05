package org.cthub.backend.repository;

import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Season;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface CompetitionRepository extends JpaRepository<Competition, Long> {
    List<Competition> findAllBySeason(Season season);

    @Query("SELECT c FROM Competition c " +
            "JOIN FETCH c.season s " +
           "WHERE c.resultsAvailable = false " +
           "AND c.date <= :currentDate " +
           "AND s.id = :seasonId")
    List<Competition> findPendingResults(
        @Param("currentDate") LocalDate currentDate,
        @Param("seasonId") String seasonId);

    @Query("SELECT c FROM Competition c " +
        "JOIN FETCH c.season s " +
        "LEFT JOIN FETCH c.links " +
        "WHERE c.urlPart = :urlPart AND s.id = :seasonId")
    Optional<Competition> findByUrlPartAndSeasonId(
        @Param("urlPart") String urlPart,
        @Param("seasonId") String seasonId);

    /** Active ones first, so a stale duplicate never shadows the live competition. */
    @Query("SELECT c FROM Competition c " +
        "JOIN FETCH c.season s " +
        "LEFT JOIN FETCH c.links " +
        "WHERE c.drahtId = :drahtId AND s.id = :seasonId " +
        "ORDER BY c.active DESC, c.id DESC")
    List<Competition> findAllByDrahtIdAndSeasonId(
        @Param("drahtId") Integer drahtId,
        @Param("seasonId") String seasonId);

    // Flow events are reused across seasons, so the flow id is only unique within a season
    @Query("SELECT c FROM Competition c " +
        "JOIN FETCH c.season s " +
        "LEFT JOIN FETCH c.links " +
        "WHERE c.flowId = :flowId AND s.id = :seasonId")
    Optional<Competition> findByFlowIdAndSeasonId(
        @Param("flowId") Integer flowId,
        @Param("seasonId") String seasonId);

    /** Transitional match for competitions synced before draht_id existed (V24). */
    Optional<Competition> findFirstBySeason_IdAndDrahtIdIsNullAndNameIgnoreCase(String seasonId, String name);

    @Modifying
    @Query("UPDATE Competition c SET c.qualificationUrlPart = :newUrlPart " +
        "WHERE c.season.id = :seasonId AND c.qualificationUrlPart = :oldUrlPart")
    int renameQualificationUrlPart(
        @Param("seasonId") String seasonId,
        @Param("oldUrlPart") String oldUrlPart,
        @Param("newUrlPart") String newUrlPart);

    @Query("SELECT c FROM Competition c " +
        "JOIN FETCH c.season s " +
        "LEFT JOIN FETCH c.links " +
        "WHERE c.slug = :slug AND s.id = :seasonId")
    Optional<Competition> findBySlugAndSeasonId(
        @Param("slug") String slug,
        @Param("seasonId") String seasonId);

    @Query("SELECT c FROM Competition c " +
        "JOIN FETCH c.season s " +
        "WHERE c.active = true " +
        "AND c.qualificationUrlPart = :qualificationUrlPart AND s.id = :seasonId")
    List<Competition> findAllBySeasonIdAndQualificationUrlPart(
        @Param("seasonId") String seasonId,
        @Param("qualificationUrlPart") String qualificationUrlPart);

    @Query("SELECT c FROM Competition c " +
        "JOIN FETCH c.season s " +
        "WHERE c.active = true " +
        "AND c.urlPart IN :urlParts AND s.id = :seasonId")
    List<Competition> findAllBySeasonIdAndUrlPart(
        @Param("seasonId") String seasonId,
        @Param("urlParts") List<String> urlParts);

    @Query("SELECT c FROM Competition c " +
        "JOIN FETCH c.season s " +
        "WHERE s.id = :seasonId " +
        "AND c.active = true"
    )
    List<Competition> findAllBySeasonId(
        @Param("seasonId") String seasonId);

    @Query("SELECT c FROM Competition c " +
        "JOIN FETCH c.season s " +
        "WHERE c.active = true " +
        "AND CONCAT(s.id, '/', c.urlPart) IN :seasonAndUrlPairs")
    List<Competition> findAllByPairs(@Param("seasonAndUrlPairs") List<String> seasonAndUrlPairs);


    int countBySeasonAndActiveTrue(Season season);

    /** Active, API-synced competitions of the season that no new-event alert has considered yet (spec P5). */
    @Query("SELECT c FROM Competition c " +
        "JOIN FETCH c.season s " +
        "WHERE s.id = :seasonId " +
        "AND c.active = true " +
        "AND c.drahtId IS NOT NULL " +
        "AND c.newEventNotifiedAt IS NULL")
    List<Competition> findPendingNewEventAlerts(@Param("seasonId") String seasonId);

    @Query("""
        SELECT c,
        GREATEST(
            CASE
                WHEN LOWER(c.name) = LOWER(:query) THEN 1.0
                WHEN LOWER(c.name) LIKE LOWER(CONCAT(:query, '%')) THEN 0.9
                WHEN LOWER(c.name) LIKE LOWER(CONCAT('% ', :query, '%')) THEN 0.8
                WHEN LOWER(c.name) LIKE LOWER(CONCAT('%-', :query, '%')) THEN 0.8
                WHEN LOWER(c.name) LIKE LOWER(CONCAT('%', :query, '%')) THEN 0.7
                ELSE 0.0
            END,
            FUNCTION('similarity', c.name, :query)
        ) as match_score
        
        FROM Competition c
        JOIN FETCH c.season s
        WHERE c.active = true
        AND (:seasonId IS NULL OR s.id = :seasonId)
        
        AND GREATEST(
            CASE
                WHEN LOWER(c.name) = LOWER(:query) THEN 1.0
                WHEN LOWER(c.name) LIKE LOWER(CONCAT(:query, '%')) THEN 0.9
                WHEN LOWER(c.name) LIKE LOWER(CONCAT('% ', :query, '%')) THEN 0.8
                WHEN LOWER(c.name) LIKE LOWER(CONCAT('%-', :query, '%')) THEN 0.8
                WHEN LOWER(c.name) LIKE LOWER(CONCAT('%', :query, '%')) THEN 0.7
                ELSE 0.0
            END,
            FUNCTION('similarity', c.name, :query)
        ) >= :threshold
        
        ORDER BY GREATEST(
            CASE
                WHEN LOWER(c.name) = LOWER(:query) THEN 1.0
                WHEN LOWER(c.name) LIKE LOWER(CONCAT(:query, '%')) THEN 0.9
                WHEN LOWER(c.name) LIKE LOWER(CONCAT('% ', :query, '%')) THEN 0.8
                WHEN LOWER(c.name) LIKE LOWER(CONCAT('%-', :query, '%')) THEN 0.8
                WHEN LOWER(c.name) LIKE LOWER(CONCAT('%', :query, '%')) THEN 0.7
                ELSE 0.0
            END,
            FUNCTION('similarity', c.name, :query)
        ) DESC
        """)
    List<Object[]> searchFuzzyCompetitions(
        @Param("query") String query,
        @Param("seasonId") String seasonId,
        @Param("threshold") double threshold
    );
}