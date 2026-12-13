package app.gettruffle.domain.announcement.entity

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.LinkKind
import app.gettruffle.domain.announcement.dto.PeriodType
import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.util.UUID

// The common-format copy of one announcement, rebuilt from the original by analysis; written only by
// AnnouncementProfileRepository.upsert.
@Entity
@Table(name = "announcement_profile")
class AnnouncementProfile(
    @Column(nullable = false, updatable = false)
    val announcementId: UUID,
    @Column(nullable = false)
    val profileVersion: Int,
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 64)
    val contentHash: String,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val kind: AnnouncementKind,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val applicantType: ApplicantType,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val periodType: PeriodType,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val linkKind: LinkKind,
    @Column(nullable = false)
    val loan: Boolean,
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "varchar(30)[]")
    val interestFields: List<String>,
    // Distinct place regions, "nationwide" included; empty when the source gives no place.
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "varchar(30)[]")
    val regions: List<String>,
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    val document: Map<String, Any?>,
) : BaseEntity()
