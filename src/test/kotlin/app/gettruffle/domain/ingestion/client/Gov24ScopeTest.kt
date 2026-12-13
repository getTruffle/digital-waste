package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Gov24ScopeTest {
    private val services = byId("gov24/service-list-page1.json")
    private val conditions = byId("gov24/support-conditions-page1.json")

    @Test
    fun `저장한 첫 페이지 300건 중 32건이 범위에 든다`() {
        assertEquals(32, services.count { (id, service) -> Gov24Scope.includes(service, conditions[id]) })
    }

    @Test
    fun `이름이나 대상에 청년, 이름에 창업이 있으면 받는다`() {
        assertFalse(includes(TAX_CREDIT))
        assertTrue(includes(TAX_CREDIT, service = { put("서비스명", "청년 근로장려금") }))
        assertTrue(includes(TAX_CREDIT, service = { put("지원대상", "만 19~34세 청년") }))
        assertTrue(includes(TAX_CREDIT, service = { put("서비스명", "창업 장려금") }))
        assertFalse(includes(TAX_CREDIT, service = { put("지원대상", "창업 3년 이내 기업") }))
    }

    @Test
    fun `예비창업자 플래그가 있으면 받는다`() {
        assertTrue(includes(TAX_CREDIT, conditions = { put("JA1101", "Y") }))
    }

    @Test
    fun `대학생 대상이어도 근로자·구직자·해당없음과 함께면 일반 서비스로 본다`() {
        assertEquals("Y", conditions.getValue(TAX_CREDIT).path("JA0320").asString())
        assertEquals("Y", conditions.getValue(TAX_CREDIT).path("JA0327").asString())

        assertTrue(includes(TAX_CREDIT, conditions = { listOf("JA0326", "JA0327", "JA0322").forEach { putNull(it) } }))
        assertFalse(includes(TAX_CREDIT, conditions = { listOf("JA0326", "JA0327").forEach { putNull(it) } }))
    }

    @Test
    fun `나이가 14세 이상이고 상한이 19~39세면 받되 임신·출산 분야는 뺀다`() {
        assertFalse(includes(NUTRITION_PLUS))

        assertTrue(includes(NUTRITION_PLUS, conditions = ages(18, 39)))
        assertTrue(includes(NUTRITION_PLUS, conditions = ages(14, 19)))
        assertFalse(includes(NUTRITION_PLUS, conditions = ages(13, 39)))
        assertFalse(includes(NUTRITION_PLUS, conditions = ages(18, 40)))
        assertFalse(
            includes(NUTRITION_PLUS, conditions = {
                ages(18, 39)()
                putNull("JA0110")
            }),
        )
        assertFalse(includes(NUTRITION_PLUS, service = { put("서비스분야", "임신·출산") }, conditions = ages(18, 39)))
    }

    @Test
    fun `지원조건이 없으면 이름과 대상으로만 판단한다`() {
        val service = services.getValue(TAX_CREDIT)

        assertFalse(Gov24Scope.includes(service, null))
        assertTrue(Gov24Scope.includes((service.deepCopy() as ObjectNode).put("서비스명", "청년 장려금"), null))
    }

    private fun includes(
        id: String,
        service: ObjectNode.() -> Unit = {},
        conditions: ObjectNode.() -> Unit = {},
    ): Boolean =
        Gov24Scope.includes(
            (services.getValue(id).deepCopy() as ObjectNode).apply(service),
            (this.conditions.getValue(id).deepCopy() as ObjectNode).apply(conditions),
        )

    private fun ages(
        from: Int,
        to: Int,
    ): ObjectNode.() -> Unit =
        {
            put("JA0110", from)
            put("JA0111", to)
        }

    private fun byId(path: String): Map<String, JsonNode> =
        Gov24Response
            .parse(TEST_JSON, 200, fixture(path))
            .items
            .associateBy { it.path(Gov24Response.SERVICE_ID).asString() }

    private companion object {
        // Out of scope as captured: students listed next to workers, job seekers and "none", ages 18~65.
        const val TAX_CREDIT = "105100000001"

        // Out of scope as captured: ages 18~44 in the health field.
        const val NUTRITION_PLUS = "135200000005"
    }
}
