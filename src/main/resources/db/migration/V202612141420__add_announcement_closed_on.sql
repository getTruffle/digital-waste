-- The Seoul day a source first reported a stored announcement closed. Some sources close a rolling programme with a
-- code and no date; this records the closure without inventing a deadline. Cleared when the source lists it again.
alter table announcement
    add column closed_on date;
