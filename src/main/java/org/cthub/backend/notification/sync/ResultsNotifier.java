package org.cthub.backend.notification.sync;

import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.follow.FollowService;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Nomination;
import org.cthub.backend.model.Place;
import org.cthub.backend.model.RobotGameResult;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.notification.NotificationRequest;
import org.cthub.backend.notification.NotificationService;
import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.notification.params.EventResultsParams;
import org.cthub.backend.repository.CompetitionRepository;
import org.cthub.backend.repository.NominationRepository;
import org.cthub.backend.repository.PlaceRepository;
import org.cthub.backend.repository.RobotGameResultRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Turns newly persisted results of a competition into {@code EVENT_RESULTS} notifications:
 * competition followers get the podium plus a line per team they follow, followers of a
 * participating team only get that team's line. Called by the result sync right after the results
 * are committed; every detected change of the evaluation pages (first publication or correction)
 * triggers one run.
 */
@Component
@Slf4j
public class ResultsNotifier {

    private final CompetitionRepository competitionRepository;
    private final PlaceRepository placeRepository;
    private final RobotGameResultRepository robotGameResultRepository;
    private final NominationRepository nominationRepository;
    private final FollowService followService;
    private final NotificationService notificationService;
    private final boolean enabled;

    public ResultsNotifier(
        CompetitionRepository competitionRepository,
        PlaceRepository placeRepository,
        RobotGameResultRepository robotGameResultRepository,
        NominationRepository nominationRepository,
        FollowService followService,
        NotificationService notificationService,
        @Value("${app.notifications.sync.enabled:true}") boolean enabled) {
        this.competitionRepository = competitionRepository;
        this.placeRepository = placeRepository;
        this.robotGameResultRepository = robotGameResultRepository;
        this.nominationRepository = nominationRepository;
        this.followService = followService;
        this.notificationService = notificationService;
        this.enabled = enabled;
    }

    /**
     * @param firstPublication whether the competition had no results before this sync run
     */
    @Transactional
    public void notifyResults(long competitionId, boolean firstPublication) {
        if (!enabled) {
            return;
        }
        Competition comp = competitionRepository.findById(competitionId).orElse(null);
        if (comp == null) {
            return;
        }

        List<Place> places = placeRepository.findAllByCompetitionId(competitionId);
        List<RobotGameResult> robotGame = robotGameResultRepository.findAllByCompetitionId(competitionId);
        Map<Long, TeamAccumulator> teams = collectTeams(places, robotGame,
            nominationRepository.findAllByCompetitionId(competitionId));
        if (teams.isEmpty()) {
            return; // the pages changed, but nothing could be matched - nothing worth telling anyone
        }

        Set<Long> competitionFollowers = followService.competitionFollowers(competitionId);
        Map<Long, Set<Long>> teamFollowers = followService.teamFollowers(teams.keySet());

        EventResultsParams.Kind kind = firstPublication ? EventResultsParams.Kind.PUBLISHED : EventResultsParams.Kind.UPDATED;
        List<EventResultsParams.PodiumEntry> podium = places.stream()
            .filter(p -> p.getPlace() >= 1 && p.getPlace() <= EventResultsParams.MAX_PODIUM)
            .sorted(Comparator.comparingInt(Place::getPlace))
            .map(p -> new EventResultsParams.PodiumEntry(p.getPlace(), p.getSeasonTeam().getName()))
            .toList();

        // Groups recipients that end up with identical params, so each distinct text is persisted
        // (and mailed/pushed) once per recipient group instead of once per recipient.
        Map<Map<String, String>, List<Long>> grouped = new LinkedHashMap<>();
        for (Long userId : competitionFollowers) {
            EventResultsParams params = params(comp, kind, EventResultsParams.Scope.FULL, podium,
                followedResults(teams, teamFollowers.getOrDefault(userId, Set.of())));
            grouped.computeIfAbsent(params.toParams(), k -> new ArrayList<>()).add(userId);
        }
        for (Map.Entry<Long, Set<Long>> entry : teamFollowers.entrySet()) {
            if (competitionFollowers.contains(entry.getKey())) {
                continue; // already notified in full above
            }
            EventResultsParams params = params(comp, kind, EventResultsParams.Scope.TEAM, List.of(),
                followedResults(teams, entry.getValue()));
            grouped.computeIfAbsent(params.toParams(), k -> new ArrayList<>()).add(entry.getKey());
        }

        String link = "/competition/" + comp.getSeason().getId() + "/" + comp.getUrlPart()
            + (places.isEmpty() ? "?tab=robot-game" : "?tab=awards");
        grouped.forEach((params, recipients) -> notificationService.notify(
            NotificationRequest.builder()
                .type(NotificationType.EVENT_RESULTS)
                .params(params)
                .link(link)
                .build(),
            recipients));
    }

    private static EventResultsParams params(
        Competition comp, EventResultsParams.Kind kind, EventResultsParams.Scope scope,
        List<EventResultsParams.PodiumEntry> podium, List<EventResultsParams.TeamResult> teams) {
        return EventResultsParams.builder()
            .competitionId(comp.getId())
            .competitionName(comp.getName())
            .seasonId(comp.getSeason().getId())
            .kind(kind)
            .scope(scope)
            .podium(podium)
            .teams(teams)
            .build();
    }

    /** Best placed first, so the recipient's strongest teams survive the cap. */
    private static List<EventResultsParams.TeamResult> followedResults(Map<Long, TeamAccumulator> teams, Set<Long> followedTeamIds) {
        return followedTeamIds.stream()
            .map(teams::get)
            .filter(Objects::nonNull)
            .sorted(Comparator
                .comparing((TeamAccumulator t) -> t.place, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(t -> t.robotGameRank, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(t -> t.name, Comparator.nullsLast(Comparator.naturalOrder())))
            .map(TeamAccumulator::toResult)
            .toList();
    }

    /** Season team id -> its results at this competition, for every team that has any. */
    private static Map<Long, TeamAccumulator> collectTeams(
        List<Place> places, List<RobotGameResult> robotGame, List<Nomination> nominations) {

        Map<Long, TeamAccumulator> teams = new LinkedHashMap<>();
        for (Place place : places) {
            TeamAccumulator team = teams.computeIfAbsent(place.getSeasonTeam().getId(), id -> new TeamAccumulator(place.getSeasonTeam()));
            team.place = place.getPlace();
            team.advancing = place.isAdvancing();
        }
        for (RobotGameResult result : robotGame) {
            TeamAccumulator team = teams.computeIfAbsent(result.getSeasonTeam().getId(), id -> new TeamAccumulator(result.getSeasonTeam()));
            if (result.getRank() > 0) {
                team.robotGameRank = result.getRank();
            }
        }
        // Only trophies; the champion trophy is already expressed by the place.
        nominations.stream()
            .filter(Nomination::isAwardWinner)
            .filter(n -> n.getCategory() != Nomination.AwardCategory.CHAMPION)
            .sorted(Comparator.comparing(Nomination::getCategory))
            .forEach(n -> teams.computeIfAbsent(n.getSeasonTeam().getId(), id -> new TeamAccumulator(n.getSeasonTeam()))
                .awards.add(n.getCategory().name()));
        return teams;
    }

    private static final class TeamAccumulator {
        private final String name;
        private Integer place;
        private Integer robotGameRank;
        private boolean advancing;
        private final List<String> awards = new ArrayList<>();

        private TeamAccumulator(SeasonTeam team) {
            this.name = team.getName();
        }

        private EventResultsParams.TeamResult toResult() {
            return new EventResultsParams.TeamResult(name, place, robotGameRank, advancing, awards);
        }
    }
}
