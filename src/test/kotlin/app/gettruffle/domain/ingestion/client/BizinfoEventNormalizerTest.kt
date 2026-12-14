package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.bizinfoEventBatch
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BizinfoEventNormalizerTest {
    private val batch = bizinfoEventBatch("bizinfo-event/events-page1.json")

    @Test
    fun `저장한 행사 73건이 빠짐없이 정규화되고 외부 id가 겹치지 않는다`() {
        assertEquals(73, batch.drafts.size)
        assertEquals(emptyList(), batch.rejectedIds)
        assertEquals(
            73,
            batch.drafts
                .map { it.externalId }
                .toSet()
                .size,
        )
        assertTrue(batch.drafts.all { it.source == Source.BIZINFO_EVENT })
    }

    @Test
    fun `행사 하나를 출처 필드에 맞게 옮기고 기업마당 상세 페이지로 링크한다`() {
        val draft = draft(K_EXPORT_STAR)

        assertEquals("[전국] 2027년 K-수출스타500 사업설명회", draft.title)
        assertEquals("무역투자24", draft.organization)
        assertEquals("경영", draft.category)
        assertEquals(
            "https://www.bizinfo.go.kr/web/lay1/bbs/S1T122C127/AX/210/view.do?eventInfoId=EVEN_000000000069976",
            draft.originalUrl,
        )
        assertTrue(draft.bodyText.contains("[행사 유형]\n사업설명회"))
        assertTrue(draft.bodyText.contains("[행사 기간]\n20261217 ~ 20261217"))
        assertEquals("2026-12-02 ~ 2026-12-16", draft.sourceHints["rceptPd"])
        assertEquals("사업설명회", draft.sourceHints["eventInfoTyNm"])
        assertFalse(draft.sourceHints.containsKey("orginlUrlAdres"))
    }

    @Test
    fun `접수기간이 있으면 그것을, 마감일이 없으면 행사 종료일을 마감으로 본다`() {
        assertPeriod(draft(K_EXPORT_STAR), "2026-12-02", "2026-12-16", rolling = false)
        assertPeriod(draft(K_GOODS), null, "2026-11-14", rolling = false)
        assertPeriod(draft(ENVIRONMENT_FUND), null, "2026-11-20", rolling = false)
        assertPeriod(draft(GENERATIVE_AI), null, "2026-12-17", rolling = false)
        assertPeriod(draft(ROBOT_FIRST_COME), null, "2026-12-18", rolling = false)
        assertPeriod(draft(FABLESS_ALWAYS), null, "2026-12-31", rolling = false)
        assertEquals("registration", draft(K_EXPORT_STAR).sourceHints["deadlineBasis"])
        assertEquals("eventEnd", draft(GENERATIVE_AI).sourceHints["deadlineBasis"])
        assertEquals("eventEnd", draft(ROBOT_FIRST_COME).sourceHints["deadlineBasis"])
        assertEquals(null, draft(VILLAGE_ALWAYS).sourceHints["deadlineBasis"])
    }

    @Test
    fun `행사도 상시이면 접수 문구로 상시 여부를 정한다`() {
        assertPeriod(draft(VILLAGE_ALWAYS), null, null, rolling = true)
        assertPeriod(draft(WORK_AI), null, null, rolling = true)
        assertPeriod(draft(MAINBIZ_BUDGET), null, null, rolling = true)
        assertPeriod(draft(RESTART_ACADEMY), "2026-06-08", "2026-06-17", rolling = false)
        assertPeriod(draft(LABOR_EDUCATION), "2026-04-20", null, rolling = true)
    }

    @Test
    fun `뒤집힌 접수기간은 날짜 없는 것으로 보고 행사 종료일로 닫는다`() {
        assertPeriod(normalize(K_EXPORT_STAR) { put("rceptPd", "2026-12-16 ~ 2026-12-02") }, null, "2026-12-17", false)
    }

    @Test
    fun `행사 id가 없으면 실패이고 상세 경로가 없으면 규칙으로 링크를 만든다`() {
        assertFailsWith<IllegalArgumentException> { normalize(K_EXPORT_STAR) { put("eventInfoId", " ") } }

        val rule = "https://www.bizinfo.go.kr/web/lay1/bbs/S1T122C127/AX/210/view.do?eventInfoId=EVEN_000000000069976"
        assertEquals(rule, normalize(K_EXPORT_STAR) { remove("bizinfoUrl") }.originalUrl)
        listOf(
            "https://evil.example/web/lay1/view.do",
            "https://www.bizinfo.go.kr@evil.example/web/lay1/view.do",
            "http://www.bizinfo.go.kr/web/lay1/view.do",
            "//evil.example/web/lay1/view.do",
        ).forEach { url ->
            assertEquals(rule, normalize(K_EXPORT_STAR) { put("bizinfoUrl", url) }.originalUrl, url)
        }
    }

    @Test
    fun `첨부 경로는 저장하지 않고 본문 속 연락처는 자리표시로 바꾼다`() {
        val draft =
            normalize(K_EXPORT_STAR) {
                put("nttCn", "<p>문의: staff@kotra.or.kr / 010-1234-5678</p>")
                put("flpthNm", "/download?token=abc")
            }

        assertTrue(draft.bodyText.startsWith("[행사 내용]\n문의: [이메일] / [휴대전화]"))
        val payload = TEST_JSON.readTree(draft.rawPayload)
        listOf("flpthNm", "fileNm", "printFlpthNm", "printFileNm", "nttCn").forEach { assertFalse(payload.has(it), it) }
        assertFalse(draft.rawPayload.contains("staff@kotra.or.kr") || draft.rawPayload.contains("010-1234-5678"))
    }

    private fun draft(id: String): AnnouncementDraft = batch.drafts.single { it.externalId == id }

    private fun normalize(
        id: String,
        change: ObjectNode.() -> Unit,
    ): AnnouncementDraft {
        val node =
            BizinfoEventResponse
                .parse(TEST_JSON, 200, fixture("bizinfo-event/events-page1.json"))
                .items
                .single { it.path("eventInfoId").asString() == id }
        return BizinfoEventNormalizer.normalize((node.deepCopy() as ObjectNode).apply(change), TEST_JSON)
    }

    private fun assertPeriod(
        draft: AnnouncementDraft,
        start: String?,
        end: String?,
        rolling: Boolean,
    ) {
        assertEquals(start?.let(LocalDate::parse), draft.applyStartDate, draft.externalId)
        assertEquals(end?.let(LocalDate::parse), draft.applyEndDate, draft.externalId)
        assertEquals(rolling, draft.rolling, draft.externalId)
    }

    private companion object {
        const val GENERATIVE_AI = "EVEN_000000000069977"
        const val K_EXPORT_STAR = "EVEN_000000000069976"
        const val K_GOODS = "EVEN_000000000069973"
        const val ROBOT_FIRST_COME = "EVEN_000000000069945"
        const val ENVIRONMENT_FUND = "EVEN_000000000069716"
        const val VILLAGE_ALWAYS = "EVEN_000000000069206"
        const val FABLESS_ALWAYS = "EVEN_000000000069102"
        const val WORK_AI = "EVEN_000000000068756"
        const val RESTART_ACADEMY = "EVEN_000000000068707"
        const val LABOR_EDUCATION = "EVEN_000000000068457"
        const val MAINBIZ_BUDGET = "EVEN_000000000068374"
    }
}
