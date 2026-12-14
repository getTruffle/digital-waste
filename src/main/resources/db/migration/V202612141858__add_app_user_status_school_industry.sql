-- Optional profile answers that settle conditions age, province and stage cannot (owner decision 2026-12-14): what the
-- member is doing now (several may apply), school level and business industry. Collected in production only after the
-- privacy policy lists them.
alter table app_user
    add column statuses     varchar(20)[] not null default '{}',
    add column school_level varchar(20),
    add column industry     varchar(30);
