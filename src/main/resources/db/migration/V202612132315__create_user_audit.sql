-- Withdrawn ids (no email) so a restored backup can be cleaned again, and anonymous sign-up/withdrawal counts.
create table withdrawal_log (
    id         uuid primary key,
    user_id    uuid        not null,
    deleted_at timestamptz not null,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create index idx_withdrawal_log_deleted_at on withdrawal_log (deleted_at);

create table activity_event (
    id          uuid primary key,
    type        varchar(20) not null,
    occurred_at timestamptz not null,
    created_at  timestamptz not null,
    updated_at  timestamptz not null
);

create index idx_activity_event_type_occurred on activity_event (type, occurred_at);
