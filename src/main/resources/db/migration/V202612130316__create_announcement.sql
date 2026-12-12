create table announcement (
    id               uuid primary key,
    source           varchar(20)   not null,
    external_id      varchar(100)  not null,
    title            varchar(500)  not null,
    organization     varchar(200),
    category         varchar(50),
    apply_start_date date,
    apply_end_date   date,
    rolling          boolean       not null,
    original_url     varchar(2000) not null,
    body_text        text          not null,
    source_hints     jsonb         not null,
    raw_payload      jsonb         not null,
    content_hash     char(64)      not null,
    duplicate_of_id  uuid references announcement (id) on delete set null,
    first_seen_at    timestamptz   not null,
    last_seen_at     timestamptz   not null,
    created_at       timestamptz   not null,
    updated_at       timestamptz   not null,
    constraint uq_announcement_source_external_id unique (source, external_id),
    constraint ck_announcement_apply_period
        check (apply_start_date is null or apply_end_date is null or apply_start_date <= apply_end_date)
);

create index idx_announcement_apply_end_date on announcement (apply_end_date);
create index idx_announcement_source_last_seen_at on announcement (source, last_seen_at);
