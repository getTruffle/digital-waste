package app.gettruffle.domain.analysis.eval

import app.gettruffle.domain.eligibility.dto.ConditionStatus
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GoldenSetTest {
    private val entries = GoldenSet.load()

    @Test
    fun `골든셋은 모든 출처를 담고 항목마다 정답과 작성자가 있다`() {
        assertTrue(entries.size >= MINIMUM, "golden set has ${entries.size} entries")
        assertEquals(8, entries.map { it.input.source }.toSet().size)
        entries.forEach { entry ->
            assertTrue(entry.expected != null, "${entry.id} has no answer")
            assertTrue(entry.labeledBy != null, "${entry.id} has no labeledBy")
            assertTrue(entry.input.bodyText.isNotBlank(), "${entry.id} has no body")
        }
    }

    @Test
    fun `정답은 지정일 때만 값을 갖고 나이 범위가 바르다`() {
        entries.mapNotNull { entry -> entry.expected?.let { entry.id to it } }.forEach { (id, expected) ->
            listOf(expected.age, expected.region, expected.stage).forEach { condition ->
                if (condition.status != ConditionStatus.SPECIFIED) {
                    assertTrue(
                        condition.minAge == null && condition.maxAge == null && condition.regions.isEmpty() &&
                            condition.allowed.isEmpty(),
                        id,
                    )
                }
            }
            val age = expected.age
            if (age.status == ConditionStatus.SPECIFIED) {
                assertTrue(age.minAge != null || age.maxAge != null, id)
                assertTrue((age.minAge ?: 0) <= (age.maxAge ?: MAX_AGE), id)
            }
            if (expected.region.status ==
                ConditionStatus.SPECIFIED
            ) {
                assertTrue(expected.region.regions.isNotEmpty(), id)
            }
            if (expected.stage.status == ConditionStatus.SPECIFIED) assertTrue(expected.stage.allowed.isNotEmpty(), id)
            assertTrue(expected.notes.isNotBlank(), "$id has no notes")
        }
    }

    private companion object {
        const val MINIMUM = 30
        const val MAX_AGE = 100
    }
}
