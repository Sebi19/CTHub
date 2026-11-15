-- Follows: a user following a competition (event), a team profile, or a season team. Exactly one
-- of the three target columns is set, matching target_type. Follows never expire; they are only
-- removed explicitly by the user (or cascaded when the target or the user is deleted).
create sequence follow_seq
    increment by 50;

create table if not exists follow
(
    id              bigint      not null
        primary key,
    user_id         bigint      not null
        constraint fk_follow_user_id
            references app_user
            on delete cascade,
    target_type     varchar(32) not null,
    competition_id  bigint
        constraint fk_follow_competition_id
            references competition
            on delete cascade,
    season_team_id  bigint
        constraint fk_follow_season_team_id
            references season_team
            on delete cascade,
    team_profile_id bigint
        constraint fk_follow_team_profile_id
            references team_profile
            on delete cascade,
    created_at      timestamptz not null default now(),
    constraint ck_follow_single_target check (
        (case when competition_id is not null then 1 else 0 end) +
        (case when season_team_id is not null then 1 else 0 end) +
        (case when team_profile_id is not null then 1 else 0 end) = 1
        ),
    constraint ck_follow_target_type_matches_column check (
        (target_type = 'COMPETITION' and competition_id is not null) or
        (target_type = 'SEASON_TEAM' and season_team_id is not null) or
        (target_type = 'TEAM_PROFILE' and team_profile_id is not null)
        )
);

create unique index if not exists uk_follow_user_id_competition_id
    on follow (user_id, competition_id) where competition_id is not null;

create unique index if not exists uk_follow_user_id_season_team_id
    on follow (user_id, season_team_id) where season_team_id is not null;

create unique index if not exists uk_follow_user_id_team_profile_id
    on follow (user_id, team_profile_id) where team_profile_id is not null;

create index if not exists idx_follow_competition_id on follow (competition_id) where competition_id is not null;
create index if not exists idx_follow_season_team_id on follow (season_team_id) where season_team_id is not null;
create index if not exists idx_follow_team_profile_id on follow (team_profile_id) where team_profile_id is not null;
create index if not exists idx_follow_user_id on follow (user_id);
