package org.cthub.backend.notification.sync;

import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.follow.FollowService;
import org.cthub.backend.notification.NotificationRequest;
import org.cthub.backend.notification.NotificationService;
import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.notification.params.CompetitionUpdateParams;
import org.cthub.backend.service.syncer.change.CompetitionChangeSet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Turns a {@link CompetitionChangedEvent} into {@code EVENT_UPDATE} notifications (spec &sect;2.1,
 * &sect;4 Phase 4). Runs after the sync transaction commits, in its own
 * {@link Propagation#REQUIRES_NEW} transaction - Spring requires that combination for a
 * transactional after-commit listener that itself writes data. A failure here is logged and
 * swallowed: the sync data is never rolled back because a notification could not be built.
 */
@Component
@Slf4j
public class CompetitionUpdateNotifier {

    private final FollowService followService;
    private final NotificationService notificationService;
    private final boolean enabled;

    public CompetitionUpdateNotifier(
        FollowService followService,
        NotificationService notificationService,
        @Value("${app.notifications.sync.enabled:true}") boolean enabled) {
        this.followService = followService;
        this.notificationService = notificationService;
        this.enabled = enabled;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onCompetitionChanged(CompetitionChangedEvent event) {
        if (!enabled) {
            return;
        }
        try {
            notify(event.changes());
        } catch (RuntimeException e) {
            log.error("Could not send EVENT_UPDATE notifications for competition {}.",
                event.changes().competitionId(), e);
        }
    }

    private void notify(CompetitionChangeSet changes) {
        Set<Long> relevantTeamIds = Stream.concat(
                changes.addedSeasonTeams().stream(), changes.removedSeasonTeams().stream())
            .map(CompetitionChangeSet.TeamRef::id)
            .collect(Collectors.toCollection(LinkedHashSet::new));

        Map<Long, Set<Long>> teamFollowers = followService.teamFollowers(relevantTeamIds);

        // Brand-new competitions have no followers yet; only their teams' followers can be notified.
        Set<Long> competitionFollowers = changes.created()
            ? Set.of()
            : followService.competitionFollowers(changes.competitionId());

        // Groups recipients that end up with byte-for-byte identical params, so each distinct summary
        // is persisted (and mailed/pushed) exactly once instead of once per recipient.
        Map<Map<String, String>, List<Long>> grouped = new LinkedHashMap<>();

        for (Long userId : competitionFollowers) {
            addToGroup(grouped, changes, Scope.FULL, teamFollowers.getOrDefault(userId, Set.of()), userId);
        }
        for (Map.Entry<Long, Set<Long>> entry : teamFollowers.entrySet()) {
            Long userId = entry.getKey();
            if (competitionFollowers.contains(userId)) {
                continue; // already notified in full above - never two notifications for the same run
            }
            addToGroup(grouped, changes, Scope.TEAM, entry.getValue(), userId);
        }

        grouped.forEach((params, recipients) -> notificationService.notify(
            NotificationRequest.builder()
                .type(NotificationType.EVENT_UPDATE)
                .params(params)
                .link(linkFor(changes, params))
                .build(),
            recipients));
    }

    private void addToGroup(
        Map<Map<String, String>, List<Long>> grouped, CompetitionChangeSet changes,
        Scope scope, Set<Long> followedTeamIds, Long userId) {

        Map<String, String> params = buildParams(changes, scope, followedTeamIds).toParams();
        if (scope == Scope.TEAM && !params.containsKey("addedTeams") && !params.containsKey("removedTeams")) {
            return; // nothing this team-only follower would see
        }
        grouped.computeIfAbsent(params, k -> new ArrayList<>()).add(userId);
    }

    private CompetitionUpdateParams buildParams(CompetitionChangeSet changes, Scope scope, Set<Long> followedTeamIds) {
        List<CompetitionChangeSet.TeamRef> added = changes.addedSeasonTeams();
        List<CompetitionChangeSet.TeamRef> removed = changes.removedSeasonTeams();

        List<String> addedNames = scope == Scope.FULL
            ? followedFirst(added, followedTeamIds)
            : onlyFollowed(added, followedTeamIds);
        List<String> removedNames = scope == Scope.FULL
            ? followedFirst(removed, followedTeamIds)
            : onlyFollowed(removed, followedTeamIds);

        List<String> followedNames = Stream.concat(
                added.stream().filter(team -> followedTeamIds.contains(team.id())),
                removed.stream().filter(team -> followedTeamIds.contains(team.id())))
            .map(CompetitionChangeSet.TeamRef::name)
            .toList();

        CompetitionUpdateParams.CompetitionUpdateParamsBuilder builder = CompetitionUpdateParams.builder()
            .competitionId(changes.competitionId())
            .competitionName(changes.competitionName())
            .seasonId(changes.seasonId())
            .scope(scope == Scope.FULL ? CompetitionUpdateParams.Scope.FULL : CompetitionUpdateParams.Scope.TEAM)
            .addedTeams(addedNames)
            .addedCount(scope == Scope.FULL ? added.size() : addedNames.size())
            .removedTeams(removedNames)
            .removedCount(scope == Scope.FULL ? removed.size() : removedNames.size())
            .followedTeams(followedNames);

        if (scope == Scope.FULL) {
            applyFullScopeFields(builder, changes);
        }

        return builder.build();
    }

    private void applyFullScopeFields(CompetitionUpdateParams.CompetitionUpdateParamsBuilder builder, CompetitionChangeSet changes) {
        CompetitionChangeSet.DateChange dateChange = changes.dateChange();
        if (dateChange != null) {
            builder.dateChange(dateChange.kind() == CompetitionChangeSet.DateChange.Kind.ANNOUNCED
                    ? CompetitionUpdateParams.DateChange.ANNOUNCED : CompetitionUpdateParams.DateChange.CHANGED)
                .dateOld(dateChange.oldDate())
                .endDateOld(dateChange.oldEndDate())
                .dateNew(dateChange.newDate())
                .endDateNew(dateChange.newEndDate());
        }

        CompetitionChangeSet.LocationChange locationChange = changes.locationChange();
        if (locationChange != null) {
            builder.locationChange(locationChange.kind() == CompetitionChangeSet.LocationChange.Kind.ANNOUNCED
                    ? CompetitionUpdateParams.LocationChange.ANNOUNCED : CompetitionUpdateParams.LocationChange.CHANGED)
                .locationNew(locationChange.newLocation());
        }

        if (changes.status() != null) {
            builder.status(changes.status() == CompetitionChangeSet.Status.REMOVED
                ? CompetitionUpdateParams.Status.REMOVED : CompetitionUpdateParams.Status.RELISTED);
        }
    }

    /** All names, but with the recipient's own followed teams moved first so they survive the 5-entry cap. */
    private static List<String> followedFirst(List<CompetitionChangeSet.TeamRef> teams, Set<Long> followedTeamIds) {
        return teams.stream()
            .sorted(Comparator.comparing(team -> !followedTeamIds.contains(team.id())))
            .map(CompetitionChangeSet.TeamRef::name)
            .toList();
    }

    private static List<String> onlyFollowed(List<CompetitionChangeSet.TeamRef> teams, Set<Long> followedTeamIds) {
        return teams.stream()
            .filter(team -> followedTeamIds.contains(team.id()))
            .map(CompetitionChangeSet.TeamRef::name)
            .toList();
    }

    /** {@code ?tab=teams} is appended whenever the rendered summary contains only team lines. */
    private static String linkFor(CompetitionChangeSet changes, Map<String, String> params) {
        String base = "/competition/" + changes.seasonId() + "/" + changes.urlPart();
        boolean onlyTeamLines = !params.containsKey("dateChange")
            && !params.containsKey("locationChange")
            && !params.containsKey("status");
        return onlyTeamLines ? base + "?tab=teams" : base;
    }

    private enum Scope { FULL, TEAM }
}
