package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.StartupStage
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import org.springframework.core.io.ClassPathResource
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AnalysisOutputsTest {
    @Test
    fun `정상 출력에서 요약과 조건을 읽고 모두 AI 추출로 표시한다`() {
        val output = AnalysisOutputs.parse(fixture("llm/valid.json"), TEST_JSON)

        assertEquals("공고일 기준 만 39세 이하 예비창업자", output.summary.target)
        assertEquals(LocalDate.parse("2026-12-31"), output.summary.deadline)
        assertEquals(listOf("사업계획서", "신분증 사본"), output.summary.documents)
        val age = checkNotNull(output.conditions.age)
        assertEquals(ConditionStatus.SPECIFIED, age.status)
        assertEquals(39, age.maxAge)
        assertEquals(Provenance.LLM, age.provenance)
        assertEquals(ConditionStatus.NOT_MENTIONED, output.conditions.region?.status)
        assertEquals(listOf(StartupStage.PRE_FOUNDING), output.conditions.stage?.allowed)
        assertEquals(
            "소득",
            output.conditions.others
                .single()
                .label,
        )
    }

    @Test
    fun `깨진 JSON, 모르는 값, 뒤집힌 나이, 잘못된 날짜와 스키마 버전은 받지 않는다`() {
        val cases =
            mapOf(
                fixture("llm/broken.json") to "json",
                fixture("llm/unknown-enum.json") to "region.regions",
                fixture("llm/range-error.json") to "age.range",
                fixture("llm/valid.json").replace("\"2026-12-31\"", "\"2026-13-40\"") to "summary.deadline",
                fixture("llm/valid.json").replace("\"schemaVersion\": 1", "\"schemaVersion\": 2") to "schemaVersion",
                fixture("llm/valid.json").replace("\"maxAge\": 39", "\"maxAge\": 140") to "age.range",
                fixture("llm/valid.json").replace("\"not_mentioned\"", "\"NOT_MENTIONED\"") to "region.status",
            )

        cases.forEach { (text, problem) ->
            assertEquals(
                problem,
                assertFailsWith<InvalidAnalysisOutput> { AnalysisOutputs.parse(text, TEST_JSON) }.problem,
            )
        }
    }

    @Test
    fun `지정이 아닌 조건에 붙은 값은 버린다`() {
        val text =
            fixture(
                "llm/valid.json",
            ).replace("\"status\": \"specified\", \"minAge\"", "\"status\": \"ambiguous\", \"minAge\"")

        val age = checkNotNull(AnalysisOutputs.parse(text, TEST_JSON).conditions.age)

        assertEquals(ConditionStatus.AMBIGUOUS, age.status)
        assertNull(age.maxAge)
        assertNull(age.evidence)
    }

    @Test
    fun `스텁 모델의 출력도 v1 스키마를 통과하고 모든 조건이 모호하다`() {
        val output = AnalysisOutputs.parse(StubLanguageModel.OUTPUT, TEST_JSON)

        assertEquals(ConditionStatus.AMBIGUOUS, output.conditions.age?.status)
        assertEquals(ConditionStatus.AMBIGUOUS, output.conditions.region?.status)
        assertEquals(ConditionStatus.AMBIGUOUS, output.conditions.stage?.status)
        assertNull(output.summary.target)
    }

    @Test
    fun `프롬프트 v1 스키마의 지역·창업 단계 값은 판정 어휘와 같다`() {
        val schema =
            TEST_JSON.readTree(
                ClassPathResource("prompts/analysis/v1.schema.json").getContentAsString(Charsets.UTF_8),
            )
        val conditions = schema.path("properties").path("conditions").path("properties")

        val regions =
            conditions
                .path(
                    "region",
                ).path("properties")
                .path("regions")
                .path("items")
                .path("enum")
                .toList()
                .map {
                    it.asString()
                }
        val stages =
            conditions
                .path(
                    "stage",
                ).path("properties")
                .path("allowed")
                .path("items")
                .path("enum")
                .toList()
                .map {
                    it.asString()
                }

        assertEquals(Region.entries.map { it.json() }, regions)
        assertEquals(StartupStage.entries.map { it.json() }, stages)
    }
}
