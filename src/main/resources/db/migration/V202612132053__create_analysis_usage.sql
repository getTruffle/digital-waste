-- LLM calls and tokens per Seoul day, failed calls included, for the daily caps and cost figures.
create table analysis_usage (
    id            uuid primary key,
    usage_date    date        not null,
    calls         integer     not null,
    input_tokens  integer     not null,
    output_tokens integer     not null,
    created_at    timestamptz not null,
    updated_at    timestamptz not null,
    constraint uq_analysis_usage_date unique (usage_date),
    constraint ck_analysis_usage_counts check (calls >= 0 and input_tokens >= 0 and output_tokens >= 0)
);
