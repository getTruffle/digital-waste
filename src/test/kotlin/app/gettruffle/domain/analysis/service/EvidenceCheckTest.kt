package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.support.ANALYSIS_BODY
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EvidenceCheckTest {
    @Test
    fun `공백만 다른 근거는 원문에 있는 것으로 본다`() {
        val conditions = AnalysisOutputs.parse(fixture("llm/valid.json"), TEST_JSON).conditions
        val source = ANALYSIS_BODY.replace(" ", "  ").replace("\n", " \n ")

        val result = EvidenceCheck.apply(conditions, source)

        assertEquals(emptyList(), result.failures)
        assertEquals(conditions, result.conditions)
    }

    @Test
    fun `원문에 없는 근거의 조건은 모호함으로 바꾸고 값을 버리며 그 밖의 조건은 뺀다`() {
        val conditions = AnalysisOutputs.parse(fixture("llm/invented-evidence.json"), TEST_JSON).conditions

        val result = EvidenceCheck.apply(conditions, ANALYSIS_BODY)

        assertEquals(listOf("age", "region", "others[0]"), result.failures)
        val age = checkNotNull(result.conditions.age)
        assertEquals(ConditionStatus.AMBIGUOUS, age.status)
        assertNull(age.maxAge)
        assertNull(age.evidence)
        assertTrue(checkNotNull(result.conditions.region).regions.isEmpty())
        assertEquals(ConditionStatus.NOT_MENTIONED, result.conditions.stage?.status)
        assertTrue(result.conditions.others.isEmpty())
    }
}
