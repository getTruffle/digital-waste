create table announcement_profile (
    id               uuid primary key,
    announcement_id  uuid          not null references announcement (id) on delete cascade,
    profile_version  integer       not null,
    content_hash     char(64)      not null,
    kind             varchar(20)   not null,
    applicant_type   varchar(20)   not null,
    period_type      varchar(20)   not null,
    link_kind        varchar(20)   not null,
    loan             boolean       not null,
    document         jsonb         not null,
    created_at       timestamptz   not null,
    updated_at       timestamptz   not null,
    constraint uq_announcement_profile_announcement unique (announcement_id),
    constraint ck_announcement_profile_version check (profile_version > 0)
);

create index idx_announcement_profile_kind on announcement_profile (kind);
