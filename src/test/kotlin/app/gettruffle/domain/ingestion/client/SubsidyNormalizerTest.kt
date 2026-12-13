package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.service.Contacts
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubsidyNormalizerTest {
    @Test
    fun `날짜별 응답에서 청년·창업·학생 공고만 정규화한다`() {
        assertEquals(2, batch("subsidy/updated-20261007.json").drafts.size)
        assertEquals(2, batch("subsidy/updated-20261118.json").drafts.size)
        assertEquals(0, batch("subsidy/updated-20261210.json").drafts.size)
        listOf("20261007", "20261118", "20261210").forEach {
            assertEquals(emptyList(), batch("subsidy/updated-$it.json").rejectedIds)
        }
    }

    @Test
    fun `공고 하나를 출처 필드에 맞게 옮기고 보탬e 공고 팝업으로 링크한다`() {
        val draft = batch("subsidy/updated-20261118.json").drafts.single { it.title.startsWith("청년농업인") }

        assertEquals(Source.SUBSIDY, draft.source)
        assertEquals("202632000000019500010B", draft.externalId)
        assertEquals("청년농업인 R&D 기술창업 통합관지지원 공모", draft.title)
        assertEquals("1차 산업지원 서비스", draft.category)
        assertEquals(LocalDate.parse("2026-05-04"), draft.applyStartDate)
        assertEquals(LocalDate.parse("2026-05-19"), draft.applyEndDate)
        assertFalse(draft.rolling)
        assertTrue(draft.originalUrl.startsWith("https://www.bojo.go.kr/bojo.do?popShareUrl="))
        assertTrue(draft.originalUrl.contains("nttId=202632000000019500010B"))
        assertTrue(draft.bodyText.contains("[지원 대상]\n"))
        assertFalse(draft.bodyText.contains("CDATA"))
        assertEquals("농촌진흥청", draft.sourceHints["JRSD_NM"])
        assertTrue((draft.sourceHints["CMMN_ATRB_NM"] as List<*>).contains("청년(19~29세)"))
    }

    @Test
    fun `공고명이 비면 상세내역사업명을 쓰고 공고 id가 없으면 실패다`() {
        val fallback = normalize { put("PBLANC_NM", " ") }
        assertEquals(row().path("DDTLBZ_NM").asString().trim(), fallback.title)

        assertFailsWith<IllegalArgumentException> { normalize { put("PBLANC_POPUP_URL", "https://www.bojo.go.kr/") } }
    }

    @Test
    fun `접수기간이 없으면 공고기간을 쓰고 뒤집힌 기간은 날짜 없이 둔다`() {
        val notice =
            normalize {
                put("RCEPT_BEGIN_DE", "")
                put("RCEPT_END_DE", "")
                put("PBLANC_BEGIN_DE", "20260501")
                put("PBLANC_END_DE", "20260520")
            }
        assertEquals(LocalDate.parse("2026-05-01"), notice.applyStartDate)
        assertEquals(LocalDate.parse("2026-05-20"), notice.applyEndDate)

        val reversed = normalize { put("RCEPT_END_DE", "20260101") }
        assertEquals(null, reversed.applyStartDate)
        assertEquals(null, reversed.applyEndDate)
    }

    @Test
    fun `공식 호스트가 아닌 링크는 같은 모양의 규칙 링크로 바꾼다`() {
        val draft = normalize { put("PBLANC_POPUP_URL", "http://evil.example/x?nttId=202632000000019500010B") }

        assertEquals(Source.SUBSIDY.originalUrl("202632000000019500010B"), draft.originalUrl)
    }

    @Test
    fun `같은 공고가 여러 행이면 한 건으로 묶는다`() {
        val node = row()

        val batch = SubsidyNormalizer.normalizeAll(listOf(node, node.deepCopy()), TEST_JSON)

        assertEquals(1, batch.drafts.size)
    }

    @Test
    fun `본문과 원본의 이메일·휴대전화는 자리표시로 바꾼다`() {
        val draft =
            normalize {
                put("SPORT_TRGET_CN", "청년 농업인. 문의 farm.officer@korea.kr, 010. 2345. 6789")
            }

        assertTrue(draft.bodyText.contains("[지원 대상]\n청년 농업인. 문의 [이메일], [휴대전화]"))
        assertFalse(draft.rawPayload.contains("farm.officer@korea.kr") || draft.rawPayload.contains("2345. 6789"))
    }

    // Announcement text is stored, so a re-captured fixture must keep contacts masked.
    @Test
    fun `저장한 응답의 이메일·휴대전화 번호는 가려져 있다`() {
        listOf("20261007", "20261118", "20261210").forEach { day ->
            val text = fixture("subsidy/updated-$day.json")
            assertTrue(Contacts.EMAIL.findAll(text).all { it.value.startsWith("masked@") }, day)
            assertTrue(Contacts.MOBILE.findAll(text).all { it.value == "010-0000-0000" }, day)
        }
    }

    private fun batch(path: String) =
        SubsidyNormalizer.normalizeAll(SubsidyResponse.parse(TEST_JSON, 200, fixture(path)).items, TEST_JSON)

    private fun row(): ObjectNode =
        SubsidyResponse
            .parse(TEST_JSON, 200, fixture("subsidy/updated-20261118.json"))
            .items
            .single { SubsidyResponse.announcementId(it) == "202632000000019500010B" }

    private fun normalize(change: ObjectNode.() -> Unit): AnnouncementDraft =
        SubsidyNormalizer.normalize(row().deepCopy().apply(change), TEST_JSON)
}
