-- New-event alerts: one simple rule per user (spec sect;1.1/sect;P5). Empty countries/stages means
-- "all". competition.new_event_notified_at marks a competition as already processed by
-- NewEventNotifier so it is never alerted on twice; existing rows are backfilled so nothing alerts
-- retroactively on deploy.
create table if not exists new_event_alert
(
    user_id    bigint      not null
        primary key
        constraint fk_new_event_alert_user_id
            references app_user
            on delete cascade,
    enabled    boolean     not null default true,
    countries  text[],
    stages     text[],
    updated_at timestamptz not null default now()
);

alter table competition
    add column if not exists new_event_notified_at timestamptz;

update competition
set new_event_notified_at = now()
where new_event_notified_at is null;
