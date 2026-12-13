package app.gettruffle.domain.analysis.entity

import app.gettruffle.domain.analysis.dto.AnalysisFailureReason
import app.gettruffle.domain.analysis.dto.AnalysisStatus
import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant
import java.util.UUID

// One analysis per announcement content and prompt version, doubling as the work queue. State changes go through
// AnnouncementAnalysisRepository's conditional updates only, so this mapping is read-only.
@Entity
@Table(name = "announcement_analysis")
class AnnouncementAnalysis(
    @Column(nullable = false, updatable = false)
    val announcementId: UUID,
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 64, updatable = false)
    val contentHash: String,
    @Column(nullable = false, length = 20, updatable = false)
    val promptVersion: String,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    val status: AnalysisStatus,
    val leaseUntil: Instant?,
    @Column(nullable = false)
    val attempts: Int,
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    val failureReason: AnalysisFailureReason?,
    @Column(length = 1000)
    val lastError: String?,
    @JdbcTypeCode(SqlTypes.JSON)
    val summary: Map<String, Any?>?,
    @JdbcTypeCode(SqlTypes.JSON)
    val conditions: Map<String, Any?>?,
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    val flags: Map<String, Any?>,
    @Column(length = 100)
    val model: String?,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val latencyMs: Int?,
    val completedAt: Instant?,
) : BaseEntity()
