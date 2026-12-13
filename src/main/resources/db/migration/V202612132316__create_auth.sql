-- Opaque sessions and one-time magic links; only SHA-256 hashes of their tokens are stored.
create table user_session (
    id           uuid primary key,
    user_id      uuid        not null references app_user (id) on delete cascade,
    token_hash   bytea       not null,
    last_used_at timestamptz not null,
    expires_at   timestamptz not null,
    created_at   timestamptz not null,
    updated_at   timestamptz not null,
    constraint uq_user_session_token unique (token_hash)
);

create index idx_user_session_user on user_session (user_id);
create index idx_user_session_expires on user_session (expires_at);

-- No foreign key: links exist before the account does. Withdrawal deletes them by email.
create table magic_link (
    id         uuid primary key,
    email      varchar(254) not null,
    token_hash bytea        not null,
    expires_at timestamptz  not null,
    used_at    timestamptz,
    closed_at  timestamptz,
    created_at timestamptz  not null,
    updated_at timestamptz  not null,
    constraint uq_magic_link_token unique (token_hash)
);

create index idx_magic_link_email_created on magic_link (email, created_at desc);
