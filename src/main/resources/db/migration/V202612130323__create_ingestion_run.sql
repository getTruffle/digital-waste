create table ingestion_run (
    id            uuid primary key,
    source        varchar(20)  not null,
    started_at    timestamptz  not null,
    finished_at   timestamptz,
    status        varchar(12)  not null,
    fetched       integer      not null,
    created       integer      not null,
    updated       integer      not null,
    failed        integer      not null,
    api_calls     integer      not null,
    error_message varchar(1000),
    created_at    timestamptz  not null,
    updated_at    timestamptz  not null,
    constraint ck_ingestion_run_counts
        check (fetched >= 0 and created >= 0 and updated >= 0 and failed >= 0 and api_calls >= 0)
);

create index idx_ingestion_run_source_started_at on ingestion_run (source, started_at desc);
create index idx_ingestion_run_started_at on ingestion_run (started_at);
