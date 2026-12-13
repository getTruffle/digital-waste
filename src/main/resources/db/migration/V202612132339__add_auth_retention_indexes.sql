-- Retention jobs delete by these columns in batches (09); without them each batch scans the whole table.
create index idx_magic_link_expires on magic_link (expires_at);
create index idx_user_session_last_used on user_session (last_used_at);
create index idx_activity_event_occurred on activity_event (occurred_at);
