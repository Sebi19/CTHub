package org.cthub.backend.service;

import org.cthub.backend.follow.Follow;
import org.cthub.backend.follow.FollowRepository;
import org.cthub.backend.follow.FollowTargetType;
import org.cthub.backend.model.Season;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.model.SeasonTeamProfile;
import org.cthub.backend.model.TeamProfile;
import org.cthub.backend.model.User;
import org.cthub.backend.notification.NotificationRequest;
import org.cthub.backend.notification.NotificationService;
import org.cthub.backend.notification.model.NotificationType;
import org.cthub.backend.notification.params.TeamUpdateParams;
import org.cthub.backend.repository.SeasonRepository;
import org.cthub.backend.repository.SeasonTeamProfileRepository;
import org.cthub.backend.repository.SeasonTeamRepository;
import org.cthub.backend.repository.TeamProfileRepository;
import org.cthub.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Runs against the local Postgres so the follow-migration queries (spec &sect;1.6) are exercised for
 * real. {@link NotificationService} is mocked: these tests only need to assert who gets notified and
 * with what, not how a notification is persisted/delivered.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("local")
@Import(TeamProfileLinkService.class)
class TeamProfileLinkServiceTest {

    @TestConfiguration
    static class NoCaching {
        @Bean
        CacheManager cacheManager() {
            return new NoOpCacheManager();
        }
    }

    @MockitoBean
    private NotificationService notificationService;

    @Autowired
    private TeamProfileLinkService linkService;
    @Autowired
    private FollowRepository followRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private SeasonRepository seasonRepository;
    @Autowired
    private SeasonTeamRepository seasonTeamRepository;
    @Autowired
    private SeasonTeamProfileRepository seasonTeamProfileRepository;
    @Autowired
    private TeamProfileRepository teamProfileRepository;

    private Season season;
    private User user1;

    @BeforeEach
    void setUp() {
        season = seasonRepository.save(Season.builder()
            .id("2025-2026-" + UUID.randomUUID())
            .name("Unearthed")
            .startYear(Math.abs(UUID.randomUUID().hashCode()) % 100_000 + 2000)
            .active(false)
            .build());
        user1 = userRepository.save(user("user1"));
    }

    private User user(String name) {
        return userRepository.save(User.builder()
            .email(name + "-" + UUID.randomUUID() + "@team-profile-link-test.invalid")
            .role(User.Role.USER)
            .build());
    }

    private SeasonTeam team(String fllId, String name) {
        return seasonTeamRepository.save(SeasonTeam.builder()
            .season(season)
            .active(true)
            .fllId(fllId)
            .name(name)
            .build());
    }

    private TeamProfile profile(String displayName) {
        return teamProfileRepository.save(TeamProfile.builder()
            .customUrl(displayName.toLowerCase() + "-" + UUID.randomUUID())
            .displayName(displayName)
            .build());
    }

    private void followSeasonTeam(User user, SeasonTeam team) {
        followRepository.save(Follow.builder()
            .user(user)
            .targetType(FollowTargetType.SEASON_TEAM)
            .seasonTeam(team)
            .build());
    }

    private void followProfile(User user, TeamProfile profile) {
        followRepository.save(Follow.builder()
            .user(user)
            .targetType(FollowTargetType.TEAM_PROFILE)
            .teamProfile(profile)
            .build());
    }

    @Test
    void linkingAnIndependentSeasonTeamMigratesItsFollowToTheProfileAndNotifies() {
        SeasonTeam a = team("1001", "Team A");
        TeamProfile x = profile("Profile X");
        followSeasonTeam(user1, a);

        linkService.link(a, x, null, false);

        List<Follow> follows = followRepository.findByUserIdWithDetails(user1.getId());
        assertThat(follows).hasSize(1);
        assertThat(follows.getFirst().getTargetType()).isEqualTo(FollowTargetType.TEAM_PROFILE);
        assertThat(follows.getFirst().getTeamProfile().getId()).isEqualTo(x.getId());

        ArgumentCaptorHolder<NotificationRequest> request = captureRequest();
        assertThat(request.value.type()).isEqualTo(NotificationType.TEAM_UPDATE);
        assertThat(request.value.link()).isEqualTo("/" + x.getCustomUrl());
        TeamUpdateParams params = TeamUpdateParams.fromParams(request.value.params());
        assertThat(params.kind()).isEqualTo(TeamUpdateParams.Kind.LINKED);
        assertThat(params.seasonTeamName()).isEqualTo("Team A");
        assertThat(request.recipients).containsExactly(user1.getId());
    }

    @Test
    void linkingMergesAwayADuplicateFollowWhenTheUserAlreadyFollowsTheProfile() {
        SeasonTeam a = team("1001", "Team A");
        TeamProfile x = profile("Profile X");
        followSeasonTeam(user1, a);
        followProfile(user1, x);

        linkService.link(a, x, null, false);

        List<Follow> follows = followRepository.findByUserIdWithDetails(user1.getId());
        assertThat(follows).hasSize(1);
        assertThat(follows.getFirst().getTargetType()).isEqualTo(FollowTargetType.TEAM_PROFILE);

        ArgumentCaptorHolder<NotificationRequest> request = captureRequest();
        assertThat(request.recipients).containsExactly(user1.getId());
    }

    @Test
    void theActorIsNeverNotifiedAboutTheirOwnLink() {
        SeasonTeam a = team("1001", "Team A");
        TeamProfile x = profile("Profile X");
        followSeasonTeam(user1, a);

        linkService.link(a, x, user1.getId(), false);

        verify(notificationService, never()).notify(org.mockito.ArgumentMatchers.any(NotificationRequest.class), anyCollection());
    }

    @Test
    void silentLinkPerformsTheFollowTransitionButNotifiesNobody() {
        SeasonTeam a = team("1001", "Team A");
        TeamProfile x = profile("Profile X");
        followSeasonTeam(user1, a);

        linkService.link(a, x, null, true);

        assertThat(followRepository.findByUserIdWithDetails(user1.getId()).getFirst().getTargetType())
            .isEqualTo(FollowTargetType.TEAM_PROFILE);
        verifyNoInteractions(notificationService);
    }

    @Test
    void unlinkingGivesProfileFollowersASeasonTeamFollowTooAndNotifiesThemOnce() {
        SeasonTeam b = team("1002", "Team B");
        TeamProfile x = profile("Profile X");
        SeasonTeamProfile link = seasonTeamProfileRepository.save(SeasonTeamProfile.builder()
            .seasonTeam(b).teamProfile(x).avatarMode(SeasonTeamProfile.AvatarMode.INHERIT).build());
        b.setSeasonTeamProfile(link);
        followProfile(user1, x);

        linkService.unlink(b, null, false);

        List<Follow> follows = followRepository.findByUserIdWithDetails(user1.getId());
        assertThat(follows).hasSize(2);
        assertThat(follows).anySatisfy(f -> assertThat(f.getTargetType()).isEqualTo(FollowTargetType.TEAM_PROFILE));
        assertThat(follows).anySatisfy(f -> assertThat(f.getTargetType()).isEqualTo(FollowTargetType.SEASON_TEAM));

        ArgumentCaptorHolder<NotificationRequest> request = captureRequest();
        TeamUpdateParams params = TeamUpdateParams.fromParams(request.value.params());
        assertThat(params.kind()).isEqualTo(TeamUpdateParams.Kind.UNLINKED);
        assertThat(request.recipients).containsExactly(user1.getId());
    }

    @Test
    void unlinkingAnUnlinkedTeamThrows() {
        SeasonTeam a = team("1001", "Team A");
        assertThatThrownBy(() -> linkService.unlink(a, null, false)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void deletingAProfileGivesFollowersFollowsForEveryLinkedTeamAndNotifiesOnce() {
        SeasonTeam a = team("1001", "Team A");
        SeasonTeam b = team("1002", "Team B");
        TeamProfile x = profile("Profile X");
        linkNoNotify(a, x);
        linkNoNotify(b, x);
        followProfile(user1, x);

        linkService.deleteProfile(x, null, false);

        List<Follow> follows = followRepository.findByUserIdWithDetails(user1.getId());
        assertThat(follows).hasSize(2);
        assertThat(follows).extracting(f -> f.getSeasonTeam().getId())
            .containsExactlyInAnyOrder(a.getId(), b.getId());
        assertThat(teamProfileRepository.findById(x.getId())).isEmpty();

        ArgumentCaptorHolder<NotificationRequest> request = captureRequest();
        TeamUpdateParams params = TeamUpdateParams.fromParams(request.value.params());
        assertThat(params.kind()).isEqualTo(TeamUpdateParams.Kind.PROFILE_DELETED);
        assertThat(params.teamCount()).isEqualTo(2);
        assertThat(request.recipients).containsExactly(user1.getId());
    }

    @Test
    void movingUnlinksFromTheOldProfileAndLinksToTheNewOneInOneGo() {
        SeasonTeam a = team("1001", "Team A");
        TeamProfile oldProfile = profile("Old Profile");
        TeamProfile newProfile = profile("New Profile");
        linkNoNotify(a, oldProfile);
        User oldFollower = user("oldFollower");
        User newFollower = user("newFollower");
        followProfile(oldFollower, oldProfile);
        followProfile(newFollower, newProfile);

        linkService.move(a, newProfile, null, false);

        org.mockito.ArgumentCaptor<NotificationRequest> requestCaptor = forClass(NotificationRequest.class);
        org.mockito.ArgumentCaptor<Collection> recipientsCaptor = forClass(Collection.class);
        verify(notificationService, times(2)).notify(requestCaptor.capture(), recipientsCaptor.capture());

        List<NotificationRequest> requests = requestCaptor.getAllValues();
        assertThat(requests).extracting(r -> TeamUpdateParams.fromParams(r.params()).kind())
            .containsExactlyInAnyOrder(TeamUpdateParams.Kind.UNLINKED, TeamUpdateParams.Kind.LINKED);
    }

    /** The &sect;1.6 acceptance scenario, verbatim. */
    @Test
    void section1Dot6Scenario() {
        TeamProfile x = profile("Profile X");
        SeasonTeam b = team("1002", "Team B");
        SeasonTeamProfile link = seasonTeamProfileRepository.save(SeasonTeamProfile.builder()
            .seasonTeam(b).teamProfile(x).avatarMode(SeasonTeamProfile.AvatarMode.INHERIT).build());
        b.setSeasonTeamProfile(link);
        SeasonTeam a = team("1001", "Team A");

        // User 1 follows A.
        followSeasonTeam(user1, a);

        // X links A -> User 1 now has follow(X) only; User 1 gets LINKED.
        linkService.link(a, x, null, false);
        List<Follow> afterLink = followRepository.findByUserIdWithDetails(user1.getId());
        assertThat(afterLink).hasSize(1);
        assertThat(afterLink.getFirst().getTargetType()).isEqualTo(FollowTargetType.TEAM_PROFILE);
        assertThat(afterLink.getFirst().getTeamProfile().getId()).isEqualTo(x.getId());
        ArgumentCaptorHolder<NotificationRequest> linkedRequest = captureRequest();
        assertThat(TeamUpdateParams.fromParams(linkedRequest.value.params()).kind())
            .isEqualTo(TeamUpdateParams.Kind.LINKED);

        // X unlinks B -> User 1 has follow(X) and follow(B); exactly one UNLINKED.
        linkService.unlink(b, null, false);
        List<Follow> afterUnlink = followRepository.findByUserIdWithDetails(user1.getId());
        assertThat(afterUnlink).hasSize(2);
        assertThat(afterUnlink).anySatisfy(f -> {
            assertThat(f.getTargetType()).isEqualTo(FollowTargetType.TEAM_PROFILE);
            assertThat(f.getTeamProfile().getId()).isEqualTo(x.getId());
        });
        assertThat(afterUnlink).anySatisfy(f -> {
            assertThat(f.getTargetType()).isEqualTo(FollowTargetType.SEASON_TEAM);
            assertThat(f.getSeasonTeam().getId()).isEqualTo(b.getId());
        });

        org.mockito.ArgumentCaptor<NotificationRequest> requestCaptor = forClass(NotificationRequest.class);
        verify(notificationService, times(2)).notify(requestCaptor.capture(), anyCollection());
        assertThat(requestCaptor.getAllValues()).extracting(r -> TeamUpdateParams.fromParams(r.params()).kind())
            .containsExactly(TeamUpdateParams.Kind.LINKED, TeamUpdateParams.Kind.UNLINKED);
    }

    private void linkNoNotify(SeasonTeam team, TeamProfile profile) {
        linkService.link(team, profile, null, true);
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptorHolder<NotificationRequest> captureRequest() {
        org.mockito.ArgumentCaptor<NotificationRequest> requestCaptor = forClass(NotificationRequest.class);
        org.mockito.ArgumentCaptor<Collection> recipientsCaptor = forClass(Collection.class);
        verify(notificationService).notify(requestCaptor.capture(), recipientsCaptor.capture());
        ArgumentCaptorHolder<NotificationRequest> holder = new ArgumentCaptorHolder<>();
        holder.value = requestCaptor.getValue();
        holder.recipients = recipientsCaptor.getValue();
        return holder;
    }

    private static class ArgumentCaptorHolder<T> {
        T value;
        Collection<Long> recipients;
    }
}
