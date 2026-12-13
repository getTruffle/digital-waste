-- Announcements a member saved; both sides cascade so withdrawal and announcement cleanup leave no orphans.
create table bookmark (
    id              uuid primary key,
    user_id         uuid        not null references app_user (id) on delete cascade,
    announcement_id uuid        not null references announcement (id) on delete cascade,
    created_at      timestamptz not null,
    updated_at      timestamptz not null,
    constraint uq_bookmark unique (user_id, announcement_id)
);

create index idx_bookmark_user_created on bookmark (user_id, created_at desc);
create index idx_bookmark_announcement on bookmark (announcement_id);
