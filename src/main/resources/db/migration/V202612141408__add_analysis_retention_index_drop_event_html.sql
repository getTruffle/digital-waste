-- The retention purge looks up each announcement's real successes by completion time (09: index what a purge reads).
create index idx_announcement_analysis_succeeded_completed
    on announcement_analysis (announcement_id, completed_at)
    where status = 'SUCCEEDED';

-- Event rows stored before the HTML body left the raw payload: entities and links in it could hide contacts that text
-- redaction misses. The plain text stays in body_text, and the content hash does not read the raw payload.
update announcement
set raw_payload = raw_payload - 'nttCn'
where source = 'BIZINFO_EVENT' and raw_payload ? 'nttCn';
