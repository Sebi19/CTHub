package org.cthub.backend.controller;

import lombok.RequiredArgsConstructor;
import org.cthub.backend.dto.follow.FollowDto;
import org.cthub.backend.follow.FollowService;
import org.cthub.backend.model.User;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The signed-in user's follows of competitions, season teams, and team profiles. */
@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@RequestMapping("/api/follows")
public class FollowController {

    private final FollowService followService;

    // GET /api/follows
    @GetMapping
    public List<FollowDto> listFollows(@AuthenticationPrincipal User user) {
        return followService.list(user.getId());
    }

    // PUT /api/follows/competitions/{competitionId}
    @PutMapping("/competitions/{competitionId}")
    public FollowDto followCompetition(@AuthenticationPrincipal User user, @PathVariable long competitionId) {
        return followService.followCompetition(user.getId(), competitionId);
    }

    // DELETE /api/follows/competitions/{competitionId}
    @DeleteMapping("/competitions/{competitionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unfollowCompetition(@AuthenticationPrincipal User user, @PathVariable long competitionId) {
        followService.unfollowCompetition(user.getId(), competitionId);
    }

    // PUT /api/follows/teams/{seasonId}/{fllId}
    @PutMapping("/teams/{seasonId}/{fllId}")
    public FollowDto followTeam(
        @AuthenticationPrincipal User user, @PathVariable String seasonId, @PathVariable String fllId) {
        return followService.followTeam(user.getId(), seasonId, fllId);
    }

    // DELETE /api/follows/teams/{seasonId}/{fllId}
    @DeleteMapping("/teams/{seasonId}/{fllId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unfollowTeam(
        @AuthenticationPrincipal User user, @PathVariable String seasonId, @PathVariable String fllId) {
        followService.unfollowTeam(user.getId(), seasonId, fllId);
    }

    // PUT /api/follows/profiles/{customUrl}
    @PutMapping("/profiles/{customUrl}")
    public FollowDto followProfile(@AuthenticationPrincipal User user, @PathVariable String customUrl) {
        return followService.followProfile(user.getId(), customUrl);
    }

    // DELETE /api/follows/profiles/{customUrl}
    @DeleteMapping("/profiles/{customUrl}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unfollowProfile(@AuthenticationPrincipal User user, @PathVariable String customUrl) {
        followService.unfollowProfile(user.getId(), customUrl);
    }
}
