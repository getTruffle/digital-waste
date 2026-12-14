package app.gettruffle.domain.announcement.entity

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

// Rows are written only by AnnouncementRepository.upsert; raw_payload stays unmapped so reads never load it.
@Entity
@Table(name = "announcement")
class Announcement(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    val source: Source,
    @Column(nullable = false, updatable = false, length = AnnouncementDraft.MAX_EXTERNAL_ID)
    val externalId: String,
    @Column(nullable = false, length = AnnouncementDraft.MAX_TITLE)
    val title: String,
    @Column(length = AnnouncementDraft.MAX_ORGANIZATION)
    val organization: String?,
    @Column(length = AnnouncementDraft.MAX_CATEGORY)
    val category: String?,
    val applyStartDate: LocalDate?,
    val applyEndDate: LocalDate?,
    @Column(nullable = false)
    val rolling: Boolean,
    @Column(nullable = false, length = AnnouncementDraft.MAX_URL)
    val originalUrl: String,
    @Column(nullable = false, columnDefinition = "text")
    val bodyText: String,
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    val sourceHints: Map<String, Any?>,
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 64)
    val contentHash: String,
    val duplicateOfId: UUID?,
    @Column(nullable = false)
    val firstSeenAt: Instant,
    @Column(nullable = false)
    val lastSeenAt: Instant,
    val closedOn: LocalDate? = null,
) : BaseEntity()
