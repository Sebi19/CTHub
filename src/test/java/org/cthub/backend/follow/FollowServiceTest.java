package org.cthub.backend.follow;

import org.cthub.backend.dto.follow.FollowDto;
import org.cthub.backend.dto.follow.FollowTargetTypeDto;
import org.cthub.backend.exception.ApiException;
import org.cthub.backend.mapper.FollowMapperImpl;
import org.cthub.backend.model.Competition;
import org.cthub.backend.model.Season;
import org.cthub.backend.model.SeasonTeam;
import org.cthub.backend.model.SeasonTeamProfile;
import org.cthub.backend.model.TeamProfile;
import org.cthub.backend.model.User;
import org.cthub.backend.repository.CompetitionRepository;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs against the local Postgres so V21 and the recipient-lookup queries are exercised for real. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("local")
@Import({FollowService.class, FollowMapperImpl.class})
class FollowServiceTest {

    @TestConfiguration
    static class NoCaching {
        @Bean
        CacheManager cacheManager() {
            return new NoOpCacheManager();
        }
    }

    @Autowired
    private FollowService service;
    @Autowired
    private FollowRepository followRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private SeasonRepository seasonRepository;
    @Autowired
    private CompetitionRepository competitionRepository;
    @Autowired
    private SeasonTeamRepository seasonTeamRepository;
    @Autowired
    private SeasonTeamProfileRepository seasonTeamProfileRepository;
    @Autowired
    private TeamProfileRepository teamProfileRepository;

    private User alice;
    private User bob;
    private Season season;
    private Competition competition;
    private SeasonTeam independentTeam;
    private SeasonTeam linkedTeam;
    private TeamProfile profile;

    @BeforeEach
    void setUp() {
        alice = userRepository.save(user("alice"));
        bob = userRepository.save(user("bob"));

        season = seasonRepository.save(Season.builder()
            .id("2025-2026-" + UUID.randomUUID())
            .name("Unearthed")
            .startYear(Math.abs(UUID.randomUUID().hashCode()) % 100_000 + 2000)
            .active(false)
            .build());

        competition = competitionRepository.save(Competition.builder()
            .season(season)
            .active(true)
            .name("Weinviertel")
            .type(Competition.CompetitionType.REGIONAL)
            .country("at")
            .date(LocalDate.of(2026, 1, 16))
            .urlPart("weinviertel")
            .build());

        independentTeam = seasonTeamRepository.save(SeasonTeam.builder()
            .season(season)
            .active(true)
            .fllId("1011")
            .name("Robo Kids")
            .build());

        linkedTeam = seasonTeamRepository.save(SeasonTeam.builder()
            .season(season)
            .active(true)
            .fllId("1012")
            .name("Brick Busters")
            .build());

        profile = teamProfileRepository.save(TeamProfile.builder()
            .customUrl("brick-busters-" + UUID.randomUUID())
            .displayName("Brick Busters")
            .build());

        SeasonTeamProfile link = seasonTeamProfileRepository.save(SeasonTeamProfile.builder()
            .seasonTeam(linkedTeam)
            .teamProfile(profile)
            .avatarMode(SeasonTeamProfile.AvatarMode.INHERIT)
            .build());
        // The inverse (mappedBy) side is eagerly loaded only when an entity is first read from the
        // database, so the already-managed in-memory instance needs the back-reference set by hand.
        linkedTeam.setSeasonTeamProfile(link);
    }

    @Test
    void followingACompetitionIsIdempotent() {
        FollowDto first = service.followCompetition(alice.getId(), competition.getId());
        FollowDto second = service.followCompetition(alice.getId(), competition.getId());

        assertThat(first.getId()).isEqualTo(second.getId());
        assertThat(first.getTargetType()).isEqualTo(FollowTargetTypeDto.COMPETITION);
        assertThat(first.getCompetition().getName()).isEqualTo("Weinviertel");
        assertThat(first.getCompetition().getSeasonId()).isEqualTo(season.getId());
        assertThat(followRepository.findByUserIdWithDetails(alice.getId())).hasSize(1);
    }

    @Test
    void followingAnUnknownCompetitionIs404() {
        assertThatThrownBy(() -> service.followCompetition(alice.getId(), -1L))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void unfollowingACompetitionIsIdempotent() {
        service.followCompetition(alice.getId(), competition.getId());
        service.unfollowCompetition(alice.getId(), competition.getId());
        service.unfollowCompetition(alice.getId(), competition.getId());

        assertThat(followRepository.findByUserIdWithDetails(alice.getId())).isEmpty();
    }

    @Test
    void followingAnIndependentTeamCreatesASeasonTeamFollow() {
        FollowDto dto = service.followTeam(alice.getId(), season.getId(), independentTeam.getFllId());

        assertThat(dto.getTargetType()).isEqualTo(FollowTargetTypeDto.SEASON_TEAM);
        assertThat(dto.getSeasonTeam().getFllId()).isEqualTo("1011");
        assertThat(dto.getTeamProfile()).isNull();
    }

    @Test
    void followingALinkedTeamResolvesToAProfileFollow() {
        FollowDto dto = service.followTeam(alice.getId(), season.getId(), linkedTeam.getFllId());

        assertThat(dto.getTargetType()).isEqualTo(FollowTargetTypeDto.TEAM_PROFILE);
        assertThat(dto.getTeamProfile().getCustomUrl()).isEqualTo(profile.getCustomUrl());
        assertThat(dto.getSeasonTeam()).isNull();
    }

    @Test
    void followingAProfileDirectlyAndThroughItsLinkedTeamIsTheSameFollow() {
        FollowDto viaTeam = service.followTeam(alice.getId(), season.getId(), linkedTeam.getFllId());
        FollowDto viaProfile = service.followProfile(alice.getId(), profile.getCustomUrl());

        assertThat(viaTeam.getId()).isEqualTo(viaProfile.getId());
        assertThat(followRepository.findByUserIdWithDetails(alice.getId())).hasSize(1);
    }

    @Test
    void unfollowingALinkedTeamRemovesTheProfileFollow() {
        service.followTeam(alice.getId(), season.getId(), linkedTeam.getFllId());
        service.unfollowTeam(alice.getId(), season.getId(), linkedTeam.getFllId());

        assertThat(followRepository.findByUserIdWithDetails(alice.getId())).isEmpty();
    }

    @Test
    void followingAnUnknownTeamOrProfileIs404() {
        assertThatThrownBy(() -> service.followTeam(alice.getId(), season.getId(), "nope"))
            .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.followProfile(alice.getId(), "nope"))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void competitionFollowersReturnsEveryFollower() {
        service.followCompetition(alice.getId(), competition.getId());
        service.followCompetition(bob.getId(), competition.getId());

        assertThat(service.competitionFollowers(competition.getId()))
            .containsExactlyInAnyOrder(alice.getId(), bob.getId());
    }

    @Test
    void teamFollowersCombinesDirectAndProfileFollows() {
        service.followTeam(alice.getId(), season.getId(), independentTeam.getFllId()); // direct
        service.followTeam(bob.getId(), season.getId(), linkedTeam.getFllId()); // via profile

        Map<Long, Set<Long>> followers = service.teamFollowers(List.of(independentTeam.getId(), linkedTeam.getId()));

        assertThat(followers.get(alice.getId())).containsExactly(independentTeam.getId());
        assertThat(followers.get(bob.getId())).containsExactly(linkedTeam.getId());
    }

    @Test
    void teamFollowersIsEmptyForNoIds() {
        assertThat(service.teamFollowers(List.of())).isEmpty();
    }

    @Test
    void listReturnsEveryFollowOfTheUser() {
        service.followCompetition(alice.getId(), competition.getId());
        service.followTeam(alice.getId(), season.getId(), independentTeam.getFllId());

        assertThat(service.list(alice.getId())).hasSize(2);
        assertThat(service.list(bob.getId())).isEmpty();
    }

    private static User user(String name) {
        return User.builder()
            .email(name + "-" + UUID.randomUUID() + "@follow-test.invalid")
            .role(User.Role.USER)
            .build();
    }
}
