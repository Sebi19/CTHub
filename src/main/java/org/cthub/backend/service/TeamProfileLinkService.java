package org.cthub.backend.service;

import lombok.RequiredArgsConstructor;
import org.cthub.backend.follow.Follow;
import org.cthub.backend.follow.FollowRepository;
import org.cthub.backend.follow.FollowTargetType;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.model.SeasonTeamProfile;
import org.cthub.backend.model.TeamProfile;
import org.cthub.backend.notification.NotificationRequest;
import org.cthub.backend.notification.NotificationService;
import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.notification.params.TeamUpdateParams;
import org.cthub.backend.repository.SeasonTeamProfileRepository;
import org.cthub.backend.repository.SeasonTeamRepository;
import org.cthub.backend.repository.TeamProfileRepository;
import org.cthub.backend.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The only code allowed to create/delete {@link SeasonTeamProfile} rows or delete {@link TeamProfile}s
 * (spec &sect;1.6, Phase 6). Every structural change also migrates {@link Follow}s so that nobody
 * silently stops following a team, and - unless {@code silent} - sends exactly one
 * {@code TEAM_UPDATE} notification per affected follower, excluding the actor who performed the
 * change.
 */
@Service
@RequiredArgsConstructor
public class TeamProfileLinkService {

    private final FollowRepository followRepository;
    private final SeasonTeamProfileRepository seasonTeamProfileRepository;
    private final SeasonTeamRepository seasonTeamRepository;
    private final TeamProfileRepository teamProfileRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;

    /**
     * Links {@code seasonTeam} to {@code profile}. Every follow of the season team becomes a follow
     * of the profile (merged away if the user already follows the profile); everyone who followed
     * either gets one {@code TEAM_UPDATE(LINKED)}.
     */
    @Transactional
    public SeasonTeamProfile link(SeasonTeam seasonTeam, TeamProfile profile, Long actorId, boolean silent) {
        if (seasonTeam.getSeasonTeamProfile() != null) {
            throw new IllegalStateException("Season team " + seasonTeam.getId() + " is already linked to a profile.");
        }

        SeasonTeamProfile link = seasonTeamProfileRepository.save(SeasonTeamProfile.builder()
            .seasonTeam(seasonTeam)
            .teamProfile(profile)
            .avatarMode(SeasonTeamProfile.AvatarMode.INHERIT)
            .build());
        seasonTeam.setSeasonTeamProfile(link);

        Set<Long> recipients = migrateSeasonTeamFollowsIntoProfile(seasonTeam, profile);

        if (!silent) {
            recipients.remove(actorId);
            notify(recipients, TeamUpdateParams.builder()
                .kind(TeamUpdateParams.Kind.LINKED)
                .profileId(profile.getId())
                .profileName(profile.getDisplayName())
                .profileUrl(profile.getCustomUrl())
                .seasonTeamName(seasonTeam.getName())
                .seasonId(seasonTeam.getSeason().getId())
                .fllId(seasonTeam.getFllId())
                .build(), "/" + profile.getCustomUrl());
        }

        return link;
    }

    /**
     * Removes the link between {@code seasonTeam} and its profile. Every follower of the profile
     * keeps that follow and additionally gets a follow of the season team (if they don't already have
     * one); they get one {@code TEAM_UPDATE(UNLINKED)}.
     */
    @Transactional
    public void unlink(SeasonTeam seasonTeam, Long actorId, boolean silent) {
        SeasonTeamProfile link = seasonTeam.getSeasonTeamProfile();
        if (link == null) {
            throw new IllegalStateException("Season team " + seasonTeam.getId() + " is not linked to a profile.");
        }
        TeamProfile profile = link.getTeamProfile();

        seasonTeam.setSeasonTeamProfile(null);
        seasonTeamProfileRepository.delete(link);

        List<Follow> profileFollows = followRepository.findByTeamProfileId(profile.getId());
        Set<Long> recipients = new LinkedHashSet<>();
        for (Follow follow : profileFollows) {
            Long userId = follow.getUser().getId();
            recipients.add(userId);
            if (!followRepository.existsByUserIdAndSeasonTeamId(userId, seasonTeam.getId())) {
                followRepository.save(Follow.builder()
                    .user(userRepository.getReferenceById(userId))
                    .targetType(FollowTargetType.SEASON_TEAM)
                    .seasonTeam(seasonTeam)
                    .build());
            }
        }

        if (!silent) {
            recipients.remove(actorId);
            notify(recipients, TeamUpdateParams.builder()
                .kind(TeamUpdateParams.Kind.UNLINKED)
                .profileId(profile.getId())
                .profileName(profile.getDisplayName())
                .profileUrl(profile.getCustomUrl())
                .seasonTeamName(seasonTeam.getName())
                .seasonId(seasonTeam.getSeason().getId())
                .fllId(seasonTeam.getFllId())
                .build(), "/team/" + seasonTeam.getSeason().getId() + "/" + seasonTeam.getFllId());
        }
    }

    /** Unlinks {@code seasonTeam} from its current profile and links it to {@code newProfile}, in one transaction. */
    @Transactional
    public void move(SeasonTeam seasonTeam, TeamProfile newProfile, Long actorId, boolean silent) {
        unlink(seasonTeam, actorId, silent);
        link(seasonTeam, newProfile, actorId, silent);
    }

    /**
     * Deletes {@code profile} and every {@link SeasonTeamProfile} link to it. Every follower of the
     * profile gets follows for every season team that was linked to it, and one
     * {@code TEAM_UPDATE(PROFILE_DELETED)}. The profile's own follows and the profile itself are then
     * deleted.
     */
    @Transactional
    public void deleteProfile(TeamProfile profile, Long actorId, boolean silent) {
        List<SeasonTeam> linkedTeams = seasonTeamRepository.findByTeamProfileId(profile.getId());
        List<Follow> profileFollows = followRepository.findByTeamProfileId(profile.getId());
        Set<Long> recipients = new LinkedHashSet<>();

        for (Follow follow : profileFollows) {
            recipients.add(follow.getUser().getId());
        }

        List<SeasonTeamProfile> links = linkedTeams.stream()
            .map(SeasonTeam::getSeasonTeamProfile)
            .filter(stp -> stp != null)
            .toList();

        for (SeasonTeam team : linkedTeams) {
            for (Follow follow : profileFollows) {
                Long userId = follow.getUser().getId();
                if (!followRepository.existsByUserIdAndSeasonTeamId(userId, team.getId())) {
                    followRepository.save(Follow.builder()
                        .user(userRepository.getReferenceById(userId))
                        .targetType(FollowTargetType.SEASON_TEAM)
                        .seasonTeam(team)
                        .build());
                }
            }
            team.setSeasonTeamProfile(null);
        }
        seasonTeamProfileRepository.deleteAll(links);

        if (!silent) {
            recipients.remove(actorId);
            notify(recipients, TeamUpdateParams.builder()
                .kind(TeamUpdateParams.Kind.PROFILE_DELETED)
                .profileId(profile.getId())
                .profileName(profile.getDisplayName())
                .profileUrl(profile.getCustomUrl())
                .teamNames(linkedTeams.stream().map(SeasonTeam::getName).toList())
                .teamCount(linkedTeams.size())
                .build(), "/account/notifications/settings");
        }

        followRepository.deleteAll(profileFollows);
        teamProfileRepository.delete(profile);
    }

    /**
     * Converts every direct follow of {@code seasonTeam} into a follow of {@code profile}, merging
     * away duplicates for users who already followed the profile. Returns every user who followed
     * either target (the {@code TEAM_UPDATE(LINKED)} audience).
     */
    private Set<Long> migrateSeasonTeamFollowsIntoProfile(SeasonTeam seasonTeam, TeamProfile profile) {
        List<Follow> seasonTeamFollows = followRepository.findBySeasonTeamId(seasonTeam.getId());
        Set<Long> profileFollowerIds = followRepository.findByTeamProfileId(profile.getId()).stream()
            .map(f -> f.getUser().getId())
            .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<Long> recipients = new LinkedHashSet<>(profileFollowerIds);

        for (Follow follow : seasonTeamFollows) {
            Long userId = follow.getUser().getId();
            recipients.add(userId);
            if (profileFollowerIds.contains(userId)) {
                followRepository.delete(follow);
            } else {
                follow.setTargetType(FollowTargetType.TEAM_PROFILE);
                follow.setTeamProfile(profile);
                follow.setSeasonTeam(null);
            }
        }

        return recipients;
    }

    private void notify(Set<Long> recipients, TeamUpdateParams params, String link) {
        if (recipients.isEmpty()) {
            return;
        }
        notificationService.notify(NotificationRequest.builder()
            .type(NotificationType.TEAM_UPDATE)
            .params(params.toParams())
            .link(link)
            .build(), recipients);
    }
}
