package app.gettruffle.domain.announcement.repository

import app.gettruffle.domain.announcement.entity.AnnouncementProfile
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.util.UUID

interface AnnouncementProfileRepository : JpaRepository<AnnouncementProfile, UUID> {
    fun findByAnnouncementId(announcementId: UUID): AnnouncementProfile?

    fun findAllByAnnouncementIdIn(announcementIds: Collection<UUID>): List<AnnouncementProfile>

    @Modifying
    @Query(
        value = """
            insert into announcement_profile (
                id, announcement_id, profile_version, content_hash, kind, applicant_type, period_type, link_kind, loan,
                interest_fields, regions, document, created_at, updated_at
            )
            values (
                :id, :announcementId, :profileVersion, :contentHash, :kind, :applicantType, :periodType, :linkKind, :loan,
                string_to_array(:interestFields, ','), string_to_array(:regions, ','), cast(:document as jsonb), :now, :now
            )
            on conflict (announcement_id) do update set
                profile_version = excluded.profile_version,
                content_hash = excluded.content_hash,
                kind = excluded.kind,
                applicant_type = excluded.applicant_type,
                period_type = excluded.period_type,
                link_kind = excluded.link_kind,
                loan = excluded.loan,
                interest_fields = excluded.interest_fields,
                regions = excluded.regions,
                document = excluded.document,
                updated_at = excluded.updated_at
        """,
        nativeQuery = true,
    )
    fun upsert(
        id: UUID,
        announcementId: UUID,
        profileVersion: Int,
        contentHash: String,
        kind: String,
        applicantType: String,
        periodType: String,
        linkKind: String,
        loan: Boolean,
        interestFields: String,
        regions: String,
        document: String,
        now: Instant,
    ): Int
}
