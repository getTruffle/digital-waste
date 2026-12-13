-- Region filter keys exclude event venues and non-government agency seats. Until the profile rebuild sets them, keep
-- only listed areas so no announcement is hidden by a venue or an association's seat.
update announcement_profile
set regions = array(
    select distinct place ->> 'region' from jsonb_array_elements(document -> 'places') as place
    where place ->> 'basis' = 'coverage'
);
