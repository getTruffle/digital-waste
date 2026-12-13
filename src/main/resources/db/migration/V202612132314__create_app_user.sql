-- Members and the only personal data kept about them: email, age band, province, startup stage, interests, consents.
create table app_user (
    id               uuid primary key,
    email            varchar(254) not null,
    age_band         varchar(20),
    region           varchar(20),
    startup_stage    varchar(20),
    digest_enabled   boolean      not null,
    reminder_enabled boolean      not null,
    mail_status      varchar(12)  not null,
    last_active_at   timestamptz,
    created_at       timestamptz  not null,
    updated_at       timestamptz  not null,
    constraint uq_app_user_email unique (email)
);

create table user_interest (
    id         uuid primary key,
    user_id    uuid        not null references app_user (id) on delete cascade,
    interest   varchar(30) not null,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    constraint uq_user_interest unique (user_id, interest)
);

create table user_consent (
    id               uuid primary key,
    user_id          uuid        not null references app_user (id) on delete cascade,
    type             varchar(20) not null,
    document_version varchar(20) not null,
    agreed_at        timestamptz not null,
    created_at       timestamptz not null,
    updated_at       timestamptz not null
);

create index idx_user_consent_user on user_consent (user_id);
