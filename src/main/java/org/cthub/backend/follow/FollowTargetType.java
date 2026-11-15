package org.cthub.backend.follow;

/** What a {@link Follow} points at. Matches the {@code target_type} CHECK constraint in V21. */
public enum FollowTargetType {
    COMPETITION,
    SEASON_TEAM,
    TEAM_PROFILE
}
