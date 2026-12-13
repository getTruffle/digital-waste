package app.gettruffle.domain.analysis.entity

import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import java.time.LocalDate

// LLM calls and tokens for one Seoul day, failed calls included; written only by AnalysisUsageRepository upserts.
@Entity
@Table(name = "analysis_usage")
class AnalysisUsage(
    @Column(nullable = false, updatable = false)
    val usageDate: LocalDate,
    @Column(nullable = false)
    val calls: Int,
    @Column(nullable = false)
    val inputTokens: Int,
    @Column(nullable = false)
    val outputTokens: Int,
) : BaseEntity()
