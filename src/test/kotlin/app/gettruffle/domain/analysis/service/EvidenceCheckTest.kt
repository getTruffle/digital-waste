package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.dto.AnalysisOutput
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.support.ANALYSIS_BODY
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.ObjectNode
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EvidenceCheckTest {
    private val valid = AnalysisOutputs.parse(fixture("llm/valid.json"), TEST_JSON, 2)

    @Test
    fun `공백만 다른 근거는 원문에 있는 것으로 본다`() {
        val source = ANALYSIS_BODY.replace(" ", "  ").replace("\n", " \n ")

        val result = EvidenceCheck.apply(valid, source)

        assertEquals(emptyList(), result.failures)
        assertEquals(valid, result.output)
    }

    @Test
    fun `원문에 없는 근거의 조건은 모호함으로 바꾸고 값을 버리며 그 밖의 조건은 뺀다`() {
        val output = AnalysisOutputs.parse(fixture("llm/invented-evidence.json"), TEST_JSON, 2)

        val result = EvidenceCheck.apply(output, ANALYSIS_BODY)

        assertEquals(listOf("age", "region", "others[0]"), result.failures)
        val age = checkNotNull(result.output.conditions.age)
        assertEquals(ConditionStatus.AMBIGUOUS, age.status)
        assertNull(age.maxAge)
        assertNull(age.evidence)
        assertTrue(checkNotNull(result.output.conditions.region).regions.isEmpty())
        assertEquals(
            ConditionStatus.NOT_MENTIONED,
            result.output.conditions.stage
                ?.status,
        )
        assertTrue(
            result.output.conditions.others
                .isEmpty(),
        )
    }

    @Test
    fun `근거에 나이 숫자가 없거나 너무 짧으면 받지 않는다`() {
        val wrongNumber = with(valid, "age", "maxAge" to 34)
        val tooShort = with(valid, "age", "evidence" to "39세")

        assertEquals(listOf("age"), EvidenceCheck.apply(wrongNumber, ANALYSIS_BODY).failures)
        assertEquals(listOf("age"), EvidenceCheck.apply(tooShort, ANALYSIS_BODY + " 39세").failures)
    }

    @Test
    fun `지역은 근거에 그 시도 이름이 있어야 하고 경기 광주시는 전남광주가 아니다`() {
        val body = "$ANALYSIS_BODY\n\n경기도 광주시에 사업장을 둔 기업\n\n광주광역시에 주민등록을 둔 청년"
        val gyeonggiCity = region(valid, Region.JEONNAM_GWANGJU, "경기도 광주시에 사업장을 둔 기업")
        val gwangju = region(valid, Region.JEONNAM_GWANGJU, "광주광역시에 주민등록을 둔 청년")

        assertEquals(listOf("region"), EvidenceCheck.apply(gyeonggiCity, body).failures)
        assertEquals(emptyList(), EvidenceCheck.apply(gwangju, body).failures)
        assertTrue(Region.GYEONGGI.mentionedIn("경기도 광주시"))
    }

    @Test
    fun `대출이라는 판단에 본문 근거가 없으면 모름으로 바꾼다`() {
        val claimed = valid.copy(attributes = valid.attributes.copy(newLoan = true, newLoanEvidence = "연 2% 저금리 융자 지원"))

        val result = EvidenceCheck.apply(claimed, ANALYSIS_BODY)

        assertEquals(listOf("newLoan"), result.failures)
        assertNull(result.output.attributes.newLoan)
        assertEquals(emptyList(), EvidenceCheck.apply(claimed, ANALYSIS_BODY + "\n연 2% 저금리 융자 지원").failures)
    }

    private fun with(
        output: AnalysisOutput,
        condition: String,
        change: Pair<String, Any>,
    ): AnalysisOutput {
        val tree = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        val node = tree.path("conditions").path(condition) as ObjectNode
        when (val value = change.second) {
            is Int -> node.put(change.first, value)
            else -> node.put(change.first, value.toString())
        }
        return AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2).also { check(it.summary == output.summary) }
    }

    private fun region(
        output: AnalysisOutput,
        region: Region,
        evidence: String,
    ): AnalysisOutput {
        val tree = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        val node = tree.path("conditions").path("region") as ObjectNode
        node.put("status", "specified").put("basis", "residence").put("evidence", evidence)
        node.putArray("regions").add(region.json())
        return AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2).also { check(it.summary == output.summary) }
    }
}
