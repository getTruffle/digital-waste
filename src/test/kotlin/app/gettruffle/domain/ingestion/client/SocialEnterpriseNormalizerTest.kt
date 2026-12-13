package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.service.Contacts
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import app.gettruffle.support.socialEnterpriseBatch
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SocialEnterpriseNormalizerTest {
    private val batch = socialEnterpriseBatch("social-enterprise/announcements-page1.json")

    @Test
    fun `저장한 공고 60건이 빠짐없이 정규화되고 외부 id가 겹치지 않는다`() {
        assertEquals(60, batch.drafts.size)
        assertEquals(emptyList(), batch.rejectedIds)
        assertEquals(
            60,
            batch.drafts
                .map { it.externalId }
                .toSet()
                .size,
        )
        assertTrue(batch.drafts.all { it.source == Source.SOCIAL_ENTERPRISE && !it.rolling })
    }

    @Test
    fun `공고 하나를 출처 필드에 맞게 옮긴다`() {
        val draft = draft(VILLAGE_EDUCATION)

        assertEquals("2027 마을기업 지정 대비 필수교육(서울)", draft.title)
        assertEquals("서울특별시사회적경제지원센터", draft.organization)
        assertEquals("창업, 교육", draft.category)
        assertEquals(LocalDate.parse("2026-12-09"), draft.applyStartDate)
        assertEquals(LocalDate.parse("2026-12-18"), draft.applyEndDate)
        assertTrue(draft.bodyText.startsWith("[주관 기관]\n서울특별시\n\n[수행 기관]\n서울특별시사회적경제지원센터"))
        assertTrue(draft.bodyText.contains("[지원 대상]\n마을기업, 기타"))
        assertEquals("서울", draft.sourceHints["sprtRgnNm"])
        assertFalse(draft.sourceHints.containsKey("pbancSttsNm"))
        assertFalse(draft.sourceHints.containsKey("aplyUrlAddr"))
    }

    @Test
    fun `공고 종류별로 공식 상세 페이지로 링크한다`() {
        val base = "https://www.seis.or.kr/subPage.do?menuId=30400&tabId=view&"

        assertEquals("${base}pbancGbCd=P&itgrdAplyPbancSn=1335", draft(VILLAGE_EDUCATION).originalUrl)
        assertEquals("${base}pbancGbCd=U&itgrdAplyPbancSn=202600092", draft(DAEGU_CENTER).originalUrl)
        assertEquals("${base}itgrdAplyPbancSn=202600045", draft(SE_BRIDGE).originalUrl)
    }

    @Test
    fun `수행 기관이 없으면 주관 기관을 기관으로 쓴다`() {
        assertEquals("사회적기업 성장지원센터(대구)", draft(DAEGU_CENTER).organization)
    }

    @Test
    fun `분류가 열 길이를 넘으면 첫 값만 쓰고 힌트에는 모두 남긴다`() {
        val long = "창업, 사업화, 판로, 교육, 멘토링/컨설팅, 행사/네트워크, 인력/채용, 자금조달, 시설/공간, 기타"

        val draft = normalize(VILLAGE_EDUCATION) { put("bizClsfCdNm", long) }

        assertEquals("창업", draft.category)
        assertEquals(long, draft.sourceHints["bizClsfCdNm"])
    }

    @Test
    fun `공고 키가 없거나 날짜가 깨지면 정규화하지 않는다`() {
        listOf(" ", "abc", "2026-P", "2026-X-1", "26-P-1").forEach { key ->
            assertFailsWith<IllegalArgumentException>(key) { normalize(VILLAGE_EDUCATION) { put("pbancKey", key) } }
        }
        assertFailsWith<IllegalArgumentException> { normalize(VILLAGE_EDUCATION) { put("pbancEndYmd", "2026-02-30") } }
        assertFailsWith<IllegalArgumentException> { normalize(VILLAGE_EDUCATION) { put("pbancBgngYmd", "2026-12-31") } }
    }

    @Test
    fun `담당 연락처·부서와 HTML 본문은 저장하지 않고 본문 속 연락처는 자리표시로 바꾼다`() {
        // A mail-tracking link whose query carries "EMAIL_ID=hong@example.com" in base64, and an entity-encoded address.
        val tracking = "https://trk.example/CheckNew.html?q=RU1BSUxfSUQ9aG9uZ0BleGFtcGxlLmNvbQ=="
        val draft =
            normalize(VILLAGE_EDUCATION) {
                put("pbancTel", "010-1234-5678")
                put("jrsdInstNm", "성장지원팀")
                put("content", "<p>문의: hong&#64;example.com / 010. 9876. 5432 <a href=\"$tracking\">신청</a></p>")
            }

        assertTrue(draft.bodyText.endsWith("[공고 내용]\n문의: [이메일] / [휴대전화] 신청"))
        val payload = TEST_JSON.readTree(draft.rawPayload)
        listOf("pbancTel", "jrsdInstNm", "content").forEach { assertFalse(payload.has(it), it) }
        assertFalse(draft.rawPayload.contains("RU1BSUxf") || draft.rawPayload.contains("hong"))
        assertTrue(payload.has("aplyUrlAddr"))
    }

    // Announcement bodies are stored, so a re-captured fixture must keep contacts masked.
    @Test
    fun `저장한 응답의 이메일·휴대전화 번호는 가려져 있다`() {
        val text = fixture("social-enterprise/announcements-page1.json")
        val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
        val mobile = Contacts.MOBILE

        assertTrue(email.findAll(text).all { it.value.startsWith("masked@") })
        assertTrue(mobile.findAll(text).all { it.value == "010-0000-0000" })
    }

    private fun draft(id: String): AnnouncementDraft = batch.drafts.single { it.externalId == id }

    private fun normalize(
        id: String,
        change: ObjectNode.() -> Unit,
    ): AnnouncementDraft {
        val node =
            SocialEnterpriseResponse
                .parse(TEST_JSON, 200, fixture("social-enterprise/announcements-page1.json"))
                .items
                .single { it.path("pbancKey").asString() == id }
        return SocialEnterpriseNormalizer.normalize((node.deepCopy() as ObjectNode).apply(change), TEST_JSON)
    }

    private companion object {
        const val VILLAGE_EDUCATION = "2026-P-1335"
        const val DAEGU_CENTER = "2026-U-202600092"
        const val SE_BRIDGE = "2026-G-202600045"
    }
}
