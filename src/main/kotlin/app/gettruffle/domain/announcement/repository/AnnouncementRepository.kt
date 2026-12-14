package app.gettruffle.domain.announcement.repository

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.MatchingRow
import app.gettruffle.domain.announcement.dto.SitemapEntry
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.announcement.entity.Announcement
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

// Public list filters on the common-format copy. Each filter is off unless its flag is set, so an announcement whose copy
// is not built yet still lists when no filter is given. A region also matches nationwide and place-less copies.
private const val PROFILE_JOIN = "left join AnnouncementProfile p on p.announcementId = a.id"
private const val PROFILE_FILTER = """
    (:filterKinds = false or p.kind in :kinds)
    and (:filterFields = false or array_intersects(p.interestFields, :fields))
    and (:filterRegions = false or array_intersects(p.regions, :regions) or array_length(p.regions) = 0)
"""

private const val MATCHING_SELECT = """
    select a.id as id, a.source as source, a.external_id as externalId, a.title as title, a.apply_end_date as applyEndDate, a.content_hash as contentHash,
           p.kind as kind, p.applicant_type as applicantType,
           array_to_string(p.interest_fields, ',') as interestFields,
           array_to_string(p.regions, ',') as regions,
           array_to_string(array(select jsonb_array_elements_text(coalesce(p.document -> 'audience', '[]'::jsonb))), ',')
               as audience,
           cast(p.document -> 'conditions' as text) as conditions,
           coalesce(cast(p.document ->> 'applicable' as boolean), true) as applicable
    from announcement a
    left join announcement_profile p on p.announcement_id = a.id
"""

private const val OPEN_ON_DAY = """
    (a.apply_start_date is null or a.apply_start_date <= :today)
    and (a.apply_end_date is null or a.apply_end_date >= :today)
    and a.closed_on is null
"""

private const val WITHOUT_CURRENT_PROFILE = """
    not exists (
        select 1 from AnnouncementProfile p
        where p.announcementId = a.id and p.contentHash = a.contentHash and p.profileVersion = :profileVersion
    )
"""

interface AnnouncementRepository : JpaRepository<Announcement, UUID> {
    @Query("select a from Announcement a $PROFILE_JOIN where $PROFILE_FILTER order by a.firstSeenAt desc, a.id desc")
    fun findLatest(
        filterKinds: Boolean,
        kinds: Collection<AnnouncementKind>,
        filterFields: Boolean,
        fields: Array<String>,
        filterRegions: Boolean,
        regions: Array<String>,
        pageable: Pageable,
    ): Page<Announcement>

    @Query(
        """
        select a from Announcement a $PROFILE_JOIN
        where a.applyStartDate > :today and a.closedOn is null and $PROFILE_FILTER
        order by a.applyStartDate asc, a.id desc
        """,
    )
    fun findUpcoming(
        today: LocalDate,
        filterKinds: Boolean,
        kinds: Collection<AnnouncementKind>,
        filterFields: Boolean,
        fields: Array<String>,
        filterRegions: Boolean,
        regions: Array<String>,
        pageable: Pageable,
    ): Page<Announcement>

    @Query(
        """
        select a from Announcement a $PROFILE_JOIN
        where (a.applyStartDate is null or a.applyStartDate <= :today)
          and (a.applyEndDate is null or a.applyEndDate >= :today)
          and a.closedOn is null
          and $PROFILE_FILTER
        order by a.applyEndDate asc nulls last, a.id desc
        """,
    )
    fun findOpen(
        today: LocalDate,
        filterKinds: Boolean,
        kinds: Collection<AnnouncementKind>,
        filterFields: Boolean,
        fields: Array<String>,
        filterRegions: Boolean,
        regions: Array<String>,
        pageable: Pageable,
    ): Page<Announcement>

    @Query(
        """
        select a from Announcement a $PROFILE_JOIN
        where (a.applyEndDate < :today or a.closedOn is not null) and $PROFILE_FILTER
        order by least(a.closedOn, a.applyEndDate) desc, a.id desc
        """,
    )
    fun findClosed(
        today: LocalDate,
        filterKinds: Boolean,
        kinds: Collection<AnnouncementKind>,
        filterFields: Boolean,
        fields: Array<String>,
        filterRegions: Boolean,
        regions: Array<String>,
        pageable: Pageable,
    ): Page<Announcement>

    // Announcements whose common-format copy is missing or was built from other content or an older mapping, after
    // a keyset cursor so a run moves past the ones that fail.
    @Query(
        """
        select a from Announcement a
        where (a.firstSeenAt > :afterSeenAt or (a.firstSeenAt = :afterSeenAt and a.id > :afterId))
          and $WITHOUT_CURRENT_PROFILE
        order by a.firstSeenAt asc, a.id asc
        """,
    )
    fun findWithoutCurrentProfile(
        profileVersion: Int,
        afterSeenAt: Instant,
        afterId: UUID,
        pageable: Pageable,
    ): List<Announcement>

    @Query(
        """
        select a from Announcement a
        where a.updatedAt < :changedBefore and $WITHOUT_CURRENT_PROFILE
        order by a.updatedAt asc, a.id asc
        """,
    )
    fun findStaleWithoutCurrentProfile(
        profileVersion: Int,
        changedBefore: Instant,
        pageable: Pageable,
    ): Page<Announcement>

    @Query(value = "$MATCHING_SELECT where $OPEN_ON_DAY", nativeQuery = true)
    fun findOpenForMatching(today: LocalDate): List<MatchingRow>

    @Query(value = "$MATCHING_SELECT where a.id = :id", nativeQuery = true)
    fun findForMatching(id: UUID): MatchingRow?

    @Query(
        """
        select new app.gettruffle.domain.announcement.dto.SitemapEntry(a.id, a.updatedAt)
        from Announcement a
        order by a.updatedAt desc, a.id desc
        """,
    )
    fun findSitemap(pageable: Pageable): List<SitemapEntry>

    @Query(
        """
        select a from Announcement a
        where a.source <> :source and a.organization = :organization and a.applyEndDate = :applyEndDate
          and a.duplicateOfId is null
        order by a.firstSeenAt asc, a.id asc
        """,
    )
    fun findDuplicateCandidates(
        source: Source,
        organization: String,
        applyEndDate: LocalDate,
    ): List<Announcement>

    @Modifying
    @Query("update Announcement a set a.duplicateOfId = :originalId where a.id = :id and a.duplicateOfId is null")
    fun markDuplicate(
        id: UUID,
        originalId: UUID,
    ): Int

    // Stored announcements a source now reports closed; ids never stored are ignored. The content did not change, so
    // updated_at stays.
    @Modifying
    @Query(
        value = """
            update announcement set closed_on = :on
            where source = :source and external_id in (:externalIds) and closed_on is null
        """,
        nativeQuery = true,
    )
    fun markClosed(
        source: String,
        externalIds: Collection<String>,
        on: LocalDate,
    ): Int

    // Stored programmes seen at or after `seenSince` (the baseline run) whose application period ended on or after
    // `since` and before `today`.
    @Query(
        value = """
            select count(*) from announcement
            where source = :source and apply_end_date >= :since and apply_end_date < :today
              and last_seen_at >= :seenSince
        """,
        nativeQuery = true,
    )
    fun countEndedBetween(
        source: String,
        since: LocalDate,
        today: LocalDate,
        seenSince: Instant,
    ): Long

    @Query(
        value = """
            select count(*) from announcement
            where source = :source and apply_end_date >= :since and apply_end_date < :today
              and last_seen_at >= :seenSince and external_id not in (:listed)
        """,
        nativeQuery = true,
    )
    fun countEndedBetweenExcept(
        source: String,
        since: LocalDate,
        today: LocalDate,
        seenSince: Instant,
        listed: Collection<String>,
    ): Long

    @Query(value = "select count(*) from announcement a where a.source = :source and $OPEN_ON_DAY", nativeQuery = true)
    fun countOpen(
        source: String,
        today: LocalDate,
    ): Long

    // Returns the hash stored before this call: null for a new row. updated_at moves only when the content does. Being
    // listed again clears a closure.
    @Query(
        value = """
            with previous as (
                select content_hash from announcement where source = :source and external_id = :externalId
            )
            insert into announcement (
                id, source, external_id, title, organization, category, apply_start_date, apply_end_date, rolling,
                original_url, body_text, source_hints, raw_payload, content_hash, first_seen_at, last_seen_at,
                created_at, updated_at
            )
            values (
                :id, :source, :externalId, :title, :organization, :category, :applyStartDate, :applyEndDate, :rolling,
                :originalUrl, :bodyText, cast(:sourceHints as jsonb), cast(:rawPayload as jsonb), :contentHash, :now, :now,
                :now, :now
            )
            on conflict (source, external_id) do update set
                title = excluded.title,
                organization = excluded.organization,
                category = excluded.category,
                apply_start_date = excluded.apply_start_date,
                apply_end_date = excluded.apply_end_date,
                rolling = excluded.rolling,
                original_url = excluded.original_url,
                body_text = excluded.body_text,
                source_hints = excluded.source_hints,
                raw_payload = excluded.raw_payload,
                content_hash = excluded.content_hash,
                last_seen_at = excluded.last_seen_at,
                closed_on = null,
                updated_at = case
                    when announcement.content_hash = excluded.content_hash then announcement.updated_at
                    else excluded.updated_at
                end
            returning (select content_hash from previous)
        """,
        nativeQuery = true,
    )
    fun upsert(
        id: UUID,
        source: String,
        externalId: String,
        title: String,
        organization: String?,
        category: String?,
        applyStartDate: LocalDate?,
        applyEndDate: LocalDate?,
        rolling: Boolean,
        originalUrl: String,
        bodyText: String,
        sourceHints: String,
        rawPayload: String,
        contentHash: String,
        now: Instant,
    ): String?
}
