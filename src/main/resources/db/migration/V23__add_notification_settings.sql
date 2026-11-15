-- Quiet hours (spec &sect;1.1, &sect;P7): per-user window that delays push delivery only - in-app
-- (SSE) and e-mail are unaffected. A missing row means the defaults (on, 22:00-07:00, Europe/Berlin).
create table if not exists notification_settings
(
    user_id             bigint      not null
        primary key
        constraint fk_notification_settings_user_id
            references app_user
            on delete cascade,
    quiet_hours_enabled boolean     not null default true,
    quiet_start         time        not null default '22:00',
    quiet_end           time        not null default '07:00',
    time_zone           varchar(64) not null default 'Europe/Berlin',
    updated_at          timestamptz not null default now()
);

-- Pushes deferred because their recipient is in quiet hours; redelivered by DeferredPushJob once
-- due_at passes. Deleted with the notification (read/unread state is checked against it before
-- redelivery), so rows for a deleted notification simply disappear with it.
create sequence push_deferral_seq
    increment by 50;

create table if not exists push_deferral
(
    id              bigint      not null
        primary key,
    notification_id bigint      not null
        constraint fk_push_deferral_notification_id
            references notification
            on delete cascade,
    user_id         bigint      not null,
    tag             varchar(32) not null,
    due_at          timestamptz not null
);

create index if not exists idx_push_deferral_due_at on push_deferral (due_at);
