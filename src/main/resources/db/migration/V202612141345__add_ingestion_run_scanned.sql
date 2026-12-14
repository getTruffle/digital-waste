-- Rows an incremental source read before its scope filter, so a feed that silently stops answering can be told
-- apart from quiet days. Null for full-list sources and for runs before this column.
alter table ingestion_run
    add column scanned integer,
    add constraint ck_ingestion_run_scanned check (scanned is null or scanned >= 0);
