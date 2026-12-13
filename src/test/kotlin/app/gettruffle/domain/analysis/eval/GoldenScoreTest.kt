package app.gettruffle.domain.analysis.eval

import app.gettruffle.domain.analysis.client.ModelResponse
import app.gettruffle.domain.analysis.dto.AnalysisAttributes
import app.gettruffle.domain.analysis.dto.AnalysisFailureReason
import app.gettruffle.domain.analysis.dto.AnalysisFlags
import app.gettruffle.domain.analysis.dto.AnalysisOutput
import app.gettruffle.domain.analysis.dto.AnalysisSummary
import app.gettruffle.domain.analysis.service.CallOutcome
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.RegionCondition
import app.gettruffle.domain.eligibility.dto.StageCondition
import app.gettruffle.domain.eligibility.dto.StartupStage
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GoldenScoreTest {
    private val expected =
        GoldenExpected(
            age = GoldenCondition(ConditionStatus.SPECIFIED, maxAge = 39),
            region = GoldenCondition(ConditionStatus.SPECIFIED, regions = setOf(Region.SEOUL, Region.GYEONGGI)),
            stage =
                GoldenCondition(
                    ConditionStatus.SPECIFIED,
                    allowed = setOf(StartupStage.PRE_FOUNDING, StartupStage.UNDER_1_YEAR),
                ),
            newLoan = false,
            applicantType = ApplicantType.INDIVIDUAL,
            hasAmount = true,
            deadline = LocalDate.parse("2026-12-31"),
            notes = "",
        )
    private val matching =
        AnalysisOutput(
            summary = AnalysisSummary("만 39세 이하 예비창업자", "최대 1억 원", LocalDate.parse("2026-12-31"), emptyList()),
            attributes =
                AnalysisAttributes(
                    newLoan = false,
                    newLoanEvidence = null,
                    applicantType = ApplicantType.INDIVIDUAL,
                ),
            conditions =
                ExtractedConditions(
                    age = AgeCondition(ConditionStatus.SPECIFIED, maxAge = 39, provenance = Provenance.LLM),
                    region =
                        RegionCondition(
                            ConditionStatus.SPECIFIED,
                            regions = listOf(Region.SEOUL, Region.GYEONGGI),
                            provenance = Provenance.LLM,
                        ),
                    stage =
                        StageCondition(
                            ConditionStatus.SPECIFIED,
                            allowed = listOf(StartupStage.PRE_FOUNDING, StartupStage.UNDER_1_YEAR),
                            provenance = Provenance.LLM,
                        ),
                ),
        )

    @Test
    fun `정답과 같으면 모든 필드가 맞고 좁은 추출이 없다`() {
        val score = GoldenScore.score(entry(), succeeded(matching))

        assertTrue(score.correct.values.all { it })
        assertEquals(emptyList(), score.narrowing)
        assertEquals(emptyList(), score.missedLimits)
    }

    @Test
    fun `정답보다 좁은 나이, 빠진 지역과 단계, 정답에 없는 지정은 잘못된 불가 위험으로 센다`() {
        val narrowed =
            matching.copy(
                conditions =
                    matching.conditions.copy(
                        age = AgeCondition(ConditionStatus.SPECIFIED, maxAge = 34, provenance = Provenance.LLM),
                        region =
                            RegionCondition(
                                ConditionStatus.SPECIFIED,
                                regions = listOf(Region.SEOUL),
                                provenance = Provenance.LLM,
                            ),
                        stage =
                            StageCondition(
                                ConditionStatus.SPECIFIED,
                                allowed = listOf(StartupStage.UNDER_1_YEAR),
                                provenance = Provenance.LLM,
                            ),
                    ),
            )
        val notLimited = expected.copy(region = GoldenCondition(ConditionStatus.AMBIGUOUS))

        val score = GoldenScore.score(entry(), succeeded(narrowed))

        assertEquals(3, score.narrowing.size)
        assertTrue(score.narrowing[0].startsWith("나이"))
        assertTrue("gyeonggi" in score.narrowing[1])
        assertTrue("pre_founding" in score.narrowing[2])
        assertTrue(GoldenScore.narrowing(matching, notLimited).single().startsWith("지역: 정답은 ambiguous"))
    }

    @Test
    fun `정답에 있는 제한을 언급 없음으로 내면 놓친 제한이다`() {
        val missed =
            matching.copy(
                conditions =
                    matching.conditions.copy(
                        age = AgeCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
                    ),
            )

        assertEquals(listOf("나이"), GoldenScore.score(entry(), succeeded(missed)).missedLimits)
    }

    @Test
    fun `실패한 호출은 모든 필드가 틀리고 보고서는 초안과 검토 완료를 나눠 센다`() {
        val failed =
            GoldenScore.score(
                entry(reviewed = false),
                CallOutcome.Failed(AnalysisFailureReason.INVALID_OUTPUT, "json", null, 0),
            )
        val good = GoldenScore.score(entry(), succeeded(matching))

        val report = GoldenScore.report(listOf(good, failed), "v2", "stub")

        assertTrue(failed.correct.values.none { it })
        assertTrue("항목 2건 (검토 완료 1, 초안 1)" in report)
        assertTrue("| 나이 | 1/1 | 1/2 |" in report)
        assertTrue("- golden: INVALID_OUTPUT: json" in report)
    }

    private fun entry(reviewed: Boolean = true) =
        GoldenEntry(
            id = "golden",
            why = "",
            reviewed = reviewed,
            labeledBy = "owner",
            input =
                ProfileInput(
                    UUID.randomUUID(),
                    Source.K_STARTUP,
                    "공고",
                    null,
                    null,
                    null,
                    null,
                    false,
                    "",
                    emptyMap(),
                    "0".repeat(64),
                ),
            expected = expected,
        )

    private fun succeeded(output: AnalysisOutput) =
        CallOutcome.Succeeded(output, AnalysisFlags(), ModelResponse("{}", "fake-model", 100, 50), 0)
}
