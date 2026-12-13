-- Filter keys for the public list, lifted out of the document so they can be indexed.
alter table announcement_profile
    add column interest_fields varchar(30)[] not null default '{}',
    add column regions varchar(30)[] not null default '{}';

update announcement_profile
set interest_fields = array(select jsonb_array_elements_text(document -> 'interestFields')),
    regions = array(select distinct place ->> 'region' from jsonb_array_elements(document -> 'places') as place);

alter table announcement_profile
    alter column interest_fields drop default,
    alter column regions drop default;

create index idx_announcement_profile_interest_fields on announcement_profile using gin (interest_fields);
create index idx_announcement_profile_regions on announcement_profile using gin (regions);
