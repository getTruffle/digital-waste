-- One LLM analysis per announcement content and prompt version; also the work queue (status + lease).
create table announcement_analysis (
    id              uuid primary key,
    announcement_id uuid          not null references announcement (id) on delete cascade,
    content_hash    char(64)      not null,
    prompt_version  varchar(20)   not null,
    status          varchar(12)   not null,
    lease_until     timestamptz,
    attempts        integer       not null,
    failure_reason  varchar(20),
    last_error      varchar(1000),
    summary         jsonb,
    conditions      jsonb,
    flags           jsonb         not null,
    model           varchar(100),
    input_tokens    integer,
    output_tokens   integer,
    latency_ms      integer,
    completed_at    timestamptz,
    created_at      timestamptz   not null,
    updated_at      timestamptz   not null,
    constraint uq_announcement_analysis_version unique (announcement_id, content_hash, prompt_version),
    constraint ck_announcement_analysis_status check (status in ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED')),
    constraint ck_announcement_analysis_attempts check (attempts >= 0)
);

create index idx_announcement_analysis_status_lease on announcement_analysis (status, lease_until);
