package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.global.common.text.Contacts
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Gov24NormalizerTest {
    private val services = page("gov24/service-list-page1.json")
    private val details = page("gov24/service-detail-page1.json")
    private val conditions = page("gov24/support-conditions-page1.json")
    private val batch = Gov24Normalizer.normalizeAll(services, details, conditions, TEST_JSON)

    @Test
    fun `저장한 첫 페이지 300건 중 범위에 드는 32건이 빠짐없이 정규화된다`() {
        assertEquals(300, services.size)
        assertEquals(32, batch.drafts.size)
        assertEquals(emptyList(), batch.rejected)
        assertEquals(
            32,
            batch.drafts
                .map { it.externalId }
                .toSet()
                .size,
        )
        assertTrue(batch.drafts.all { it.source == Source.GOV24 })
    }

    @Test
    fun `서비스 하나를 출처 필드에 맞게 옮긴다`() {
        val draft = draft(YOUTH_STARTUP_FUND)

        assertEquals("청년전용창업자금", draft.title)
        assertEquals("중소벤처기업부", draft.organization)
        assertEquals("고용·창업", draft.category)
        assertEquals(
            "https://plus.gov.kr/portal/benefitV2/benefitTotalSrvcList/benefitSrvcDtl" +
                "?svcSeq=514311&bnefType=all&svcId=142000000099",
            draft.originalUrl,
        )
        assertTrue(draft.bodyText.startsWith("[서비스 목적]\n우수한 기술력과 사업성은 있으나"))
        assertTrue(draft.bodyText.contains("[지원 대상]\n○ 대표자가 만 39세 이하로"))
        assertTrue(draft.bodyText.contains("[구비 서류]\n중소기업 기업진단 및 정책자금 융자신청서 등"))
    }

    @Test
    fun `지원조건 플래그와 원문 신청기한은 힌트에 그대로 남긴다`() {
        val hints = draft(YOUTH_STARTUP_FUND).sourceHints

        assertEquals("현금(융자)", hints["지원유형"])
        assertEquals("소상공인||법인/시설/단체", hints["사용자구분"])
        assertEquals("접수기관별상이", hints["신청기한유형"])
        assertEquals("접수기관 별 상이", hints["신청기한"])
        assertFalse(hints.containsKey("온라인신청사이트URL"))
        assertEquals(
            mapOf("JA1101" to "Y", "JA1102" to "Y", "JA1202" to "Y", "JA2101" to "Y", "JA2201" to "Y"),
            hints["지원조건"],
        )
        val ages = draft(SAVINGS_ACCOUNT).sourceHints["지원조건"] as Map<*, *>
        assertEquals(15, ages["JA0110"])
        assertEquals(39, ages["JA0111"])
    }

    @Test
    fun `신청기한 유형별로 신청 기간을 읽는다`() {
        assertPeriod(draft(SELF_RELIANCE_CENTER), null, null, rolling = true)
        assertPeriod(draft(SAVINGS_ACCOUNT), "2026-05-04", "2026-05-20", rolling = false)
        assertPeriod(draft(ARTS_PASS), "2026-02-25", "2026-06-30", rolling = false)
        // The end date has no year of its own and a note in brackets after it: it takes the start's year.
        assertPeriod(draft(E_BOOK), "2026-02-02", "2026-11-30", rolling = false)
        assertPeriod(draft(YOUTH_STARTUP_FUND), null, null, rolling = false)
    }

    @Test
    fun `요일이 붙은 날짜, 뒤집힌 기간, 소진 시 마감을 처리한다`() {
        assertPeriod(
            normalize(SAVINGS_ACCOUNT) { put("신청기한", "2026.10.6.(화) ~ 2026.11.30.(월)") },
            "2026-10-06",
            "2026-11-30",
            rolling = false,
        )
        assertPeriod(normalize(SAVINGS_ACCOUNT) { put("신청기한", "2026.01.15.~2025.12.15.") }, null, null, false)
        assertPeriod(normalize(SAVINGS_ACCOUNT) { put("신청기한", "2026.03.02 ~ 예산 소진 시") }, "2026-03-02", null, true)
    }

    @Test
    fun `두 자리 연도, 연도 없는 마감일, 마감일 뒤에 붙은 메모도 신청 기간으로 읽는다`() {
        fun period(text: String) = normalize(SAVINGS_ACCOUNT) { put("신청기한", text) }

        assertPeriod(period("'25.12.22.~'26.12.11."), "2025-12-22", "2026-12-11", rolling = false)
        assertPeriod(period("2026. 8. 3.(월) ~ 9. 11.(금) 18:00"), "2026-08-03", "2026-09-11", rolling = false)
        assertPeriod(period("2025. 7. 4. ~ 12. 31.  ※ 단, 시 예산상황에 따라 조기 마감"), "2025-07-04", "2025-12-31", false)
        assertPeriod(period("2026. 11. 1.~2. 28."), "2026-11-01", "2027-02-28", rolling = false)
        assertPeriod(period("매년 1월 ~ 2월"), null, null, rolling = false)
    }

    @Test
    fun `따옴표 없는 두 자리 숫자로 시작하는 월·일과 시각은 연도로 읽지 않는다`() {
        fun period(text: String) = normalize(SAVINGS_ACCOUNT) { put("신청기한", text) }

        // Service 626000000618 (2026-12): the end's "04.24. 18" was read as the year 2004 and dropped.
        assertPeriod(period("2026.04.06.(월) 10:00~04.24.(금) 18:00"), "2026-04-06", "2026-04-24", rolling = false)
        // No year anywhere: undated, not 2010-01-09 to 2011-05-18.
        assertPeriod(period("10. 1.(수) 09:00 ~ 11. 5.(수) 18:00"), null, null, rolling = false)
        assertPeriod(period("2026. 10. 1.(목) ~ 11. 5.(목) 18:00"), "2026-10-01", "2026-11-05", rolling = false)
        assertPeriod(period("2026. 10. 1. ~ 11. 5. 18시까지"), "2026-10-01", "2026-11-05", rolling = false)
        // Not 2011: the start says 2026, so the numbers are a month, a day and an hour.
        assertPeriod(period("2026. 10. 1. ~ 11.05.18"), "2026-10-01", "2026-11-05", rolling = false)
    }

    @Test
    fun `따옴표 없는 두 자리 연도도 시각이 아니면 연도로 읽는다`() {
        fun period(text: String) = normalize(SAVINGS_ACCOUNT) { put("신청기한", text) }

        assertPeriod(period("'25.12.22.~26.12.11."), "2025-12-22", "2026-12-11", rolling = false)
        assertPeriod(period("25.12.22.~26.12.11."), "2025-12-22", "2026-12-11", rolling = false)
        assertPeriod(period("2026.03.02 ~ 26.4.30"), "2026-03-02", "2026-04-30", rolling = false)
    }

    @Test
    fun `연말에 시작해 새해에 끝나는 기간과 하루짜리 기간을 읽는다`() {
        fun period(text: String) = normalize(SAVINGS_ACCOUNT) { put("신청기한", text) }

        assertPeriod(period("2026.12.01.(화) ~ 01.15.(금) 18:00"), "2026-12-01", "2027-01-15", rolling = false)
        assertPeriod(period("2026.12.31. 10:00~12.31. 18:00"), "2026-12-31", "2026-12-31", rolling = false)
        // A spring start whose end without a year comes before it is a typo, dropped like other reversed ranges.
        assertPeriod(period("2026. 3. 10. ~ 3. 2."), null, null, rolling = false)
    }

    @Test
    fun `서비스ID가 없으면 실패이고 공식 호스트가 아닌 링크는 규칙으로 만든다`() {
        assertFailsWith<IllegalArgumentException> { normalize(YOUTH_STARTUP_FUND) { put("서비스ID", " ") } }

        val draft = normalize(YOUTH_STARTUP_FUND) { put("상세조회URL", "http://plus.gov.kr/portal/benefitV2") }

        assertEquals(
            "https://plus.gov.kr/portal/benefitV2/benefitTotalSrvcList/benefitSrvcDtl?bnefType=all&svcId=142000000099",
            draft.originalUrl,
        )
    }

    @Test
    fun `연락처와 상세의 신청 방법·문의처는 저장하지 않는다`() {
        val payload = TEST_JSON.readTree(draft(YOUTH_STARTUP_FUND).rawPayload)

        listOf("전화문의", "부서명", "조회수").forEach { assertFalse(payload.path("service").has(it), it) }
        assertTrue(payload.path("service").has("지원대상"))
        listOf("신청방법", "문의처", "지원대상").forEach { assertFalse(payload.path("detail").has(it), it) }
        assertTrue(payload.path("detail").has("구비서류"))
        assertEquals("Y", payload.path("conditions").path("JA1101").asString())
    }

    @Test
    fun `본문과 원본에 남은 이메일·휴대전화는 자리표시로 바꾼다`() {
        val draft =
            normalize(YOUTH_STARTUP_FUND, detailChange = { put("구비서류", "신청서를 apply.office@korea.kr로 제출") }) {
                put("지원내용", "문의: hong.gildong@daum.net, 010-1234-5678 (대표 1588-0000)")
            }

        assertTrue(draft.bodyText.contains("[지원 내용]\n문의: [이메일], [휴대전화] (대표 1588-0000)"))
        assertTrue(draft.bodyText.contains("[구비 서류]\n신청서를 [이메일]로 제출"))
        assertFalse(draft.rawPayload.contains("@daum.net") || draft.rawPayload.contains("@korea.kr"))
        assertFalse(draft.rawPayload.contains("010-1234-5678"))
        val payload = TEST_JSON.readTree(draft.rawPayload)
        assertEquals("문의: [이메일], [휴대전화] (대표 1588-0000)", payload.path("service").path("지원내용").asString())
    }

    // Free-text columns are stored verbatim, so a re-captured fixture must keep contacts masked.
    @Test
    fun `저장한 응답의 이메일·휴대전화 번호는 가려져 있다`() {
        val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
        val mobile = Contacts.MOBILE

        FIXTURES.forEach { path ->
            val text = fixture(path)
            assertTrue(email.findAll(text).all { it.value.startsWith("masked@") }, "email in $path")
            assertTrue(mobile.findAll(text).all { it.value == "010-0000-0000" }, "mobile number in $path")
        }
    }

    private fun draft(id: String): AnnouncementDraft = batch.drafts.single { it.externalId == id }

    private fun normalize(
        id: String,
        detailChange: ObjectNode.() -> Unit = {},
        change: ObjectNode.() -> Unit,
    ): AnnouncementDraft {
        val service = (byId(services).getValue(id).deepCopy() as ObjectNode).apply(change)
        val detail = (byId(details).getValue(id).deepCopy() as ObjectNode).apply(detailChange)
        return Gov24Normalizer.normalize(service, detail, byId(conditions)[id], TEST_JSON)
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

    private fun byId(nodes: List<JsonNode>): Map<String, JsonNode> =
        nodes.associateBy { it.path(Gov24Response.SERVICE_ID).asString() }

    private fun page(path: String): List<JsonNode> = Gov24Response.parse(TEST_JSON, 200, fixture(path)).items

    private companion object {
        const val YOUTH_STARTUP_FUND = "142000000099"
        const val SAVINGS_ACCOUNT = "135200005013"
        const val SELF_RELIANCE_CENTER = "135200005039"
        const val ARTS_PASS = "137100000239"
        const val E_BOOK = "129000000081"
        val FIXTURES =
            listOf(
                "gov24/service-list-page1.json",
                "gov24/service-detail-page1.json",
                "gov24/support-conditions-page1.json",
            )
    }
}
