package app.gettruffle.domain.analysis.repository

import app.gettruffle.domain.analysis.entity.AnalysisUsage
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

interface AnalysisUsageRepository : JpaRepository<AnalysisUsage, UUID> {
    fun findByUsageDate(usageDate: LocalDate): AnalysisUsage?

    @Modifying
    @Query(
        value = """
            insert into analysis_usage (id, usage_date, calls, input_tokens, output_tokens, created_at, updated_at)
            values (:id, :usageDate, :calls, :inputTokens, :outputTokens, :now, :now)
            on conflict (usage_date) do update set
                calls = analysis_usage.calls + excluded.calls,
                input_tokens = analysis_usage.input_tokens + excluded.input_tokens,
                output_tokens = analysis_usage.output_tokens + excluded.output_tokens,
                updated_at = excluded.updated_at
        """,
        nativeQuery = true,
    )
    fun add(
        id: UUID,
        usageDate: LocalDate,
        calls: Int,
        inputTokens: Int,
        outputTokens: Int,
        now: Instant,
    ): Int

    @Modifying
    @Query(
        value = "update analysis_usage set calls = calls - 1 where usage_date = :usageDate and calls > 0",
        nativeQuery = true,
    )
    fun forgetCall(usageDate: LocalDate): Int
}
