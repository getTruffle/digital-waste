package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.bizinfoBatch
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BizinfoNormalizerTest {
    @Test
    fun `저장한 모든 정상 응답이 빠짐없이 정규화된다`() {
        val pages =
            listOf(
                "announcements-page1.json" to 20,
                "announcements-all.json" to 1000,
                "announcements-all-page2.json" to 56,
            )

        pages.forEach { (path, expected) ->
            val batch = bizinfoBatch("bizinfo/$path")

            assertEquals(expected, batch.drafts.size, path)
            assertEquals(emptyList(), batch.rejectedIds, path)
            assertTrue(batch.drafts.all { it.originalUrl.startsWith("https://www.bizinfo.go.kr/") }, path)
        }
    }

    @Test
    fun `신청 기간은 날짜 범위, 상시성 문구, 날짜 없음으로 나뉜다`() {
        val drafts = bizinfoBatch("bizinfo/announcements-all.json").drafts

        val dated = drafts.filter { it.applyEndDate != null }
        val rolling = drafts.filter { it.rolling }
        val undated = drafts.filter { !it.rolling && it.applyEndDate == null }
        assertTrue(dated.size > 200)
        assertTrue(rolling.size > 600)
        assertTrue(undated.isNotEmpty())
        assertTrue(rolling.all { it.applyStartDate == null && it.applyEndDate == null })
        assertTrue(undated.all { "~" !in it.sourceHints["reqstBeginEndDe"].toString() })
    }

    @Test
    fun `공고 하나를 출처 필드에 맞게 옮긴다`() {
        val draft = byId("PBLN_000000000128359")

        assertEquals(Source.BIZINFO, draft.source)
        assertEquals("2027년 제조기반기업 공정자동화 구축 지원사업 공고", draft.title)
        assertEquals("한국생산기술연구원", draft.organization)
        assertEquals(
            "https://www.bizinfo.go.kr/sii/siia/selectSIIA200Detail.do?pblancId=PBLN_000000000128359",
            draft.originalUrl,
        )
        assertTrue(draft.bodyText.startsWith("[소관 기관]\n중소벤처기업부\n\n[수행 기관]\n한국생산기술연구원\n\n[사업 개요]\n"))
        assertFalse("<p>" in draft.bodyText)
        assertTrue(draft.bodyText.endsWith("[지원 대상]\n중소기업"))
    }

    @Test
    fun `구조화 신호는 원문 그대로 힌트에 남긴다`() {
        val hints = byId("PBLN_000000000128359").sourceHints

        assertEquals(1, hints["schemaVersion"])
        assertEquals("중소기업", hints["trgetNm"])
        assertTrue(hints["hashtags"].toString().contains("서울"))
        assertTrue(hints.containsKey("reqstBeginEndDe"))
        assertTrue(hints.containsKey("pldirSportRealmLclasCodeNm"))
    }

    @Test
    fun `문의처, 신청 방법, 첨부 경로는 원본 페이로드에 남기지 않는다`() {
        val raw = TEST_JSON.readTree(byId("PBLN_000000000128359").rawPayload)

        listOf("refrncNm", "reqstMthPapersCn", "flpthNm", "fileNm", "printFlpthNm", "printFileNm").forEach {
            assertFalse(raw.has(it), it)
        }
        assertTrue(raw.has("pblancNm"))
    }

    @Test
    fun `날짜 범위를 읽는다`() {
        val draft = normalize { put("reqstBeginEndDe", "2026-12-11 ~ 2027-01-21") }

        assertEquals(LocalDate.parse("2026-12-11"), draft.applyStartDate)
        assertEquals(LocalDate.parse("2027-01-21"), draft.applyEndDate)
        assertFalse(draft.rolling)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "예산 소진시까지", "상시 접수", "모집 완료시", "선착순 접수", "수시 모집", "모집규모 충족시", "추후 공지",
        ],
    )
    fun `상시성 문구는 날짜 없이 상시로 둔다`(period: String) {
        val draft = normalize { put("reqstBeginEndDe", period) }

        assertTrue(draft.rolling)
        assertNull(draft.applyEndDate)
    }

    @Test
    fun `범위에 날짜가 있으면 뒤에 붙은 문구보다 날짜가 먼저다`() {
        val draft = normalize { put("reqstBeginEndDe", "2026-12-01 ~ 2026-12-31 (선착순 마감)") }

        assertEquals(LocalDate.parse("2026-12-31"), draft.applyEndDate)
        assertFalse(draft.rolling)
    }

    @Test
    fun `시작일만 날짜이고 끝이 상시성 문구면 시작일을 두고 상시로 둔다`() {
        val draft = normalize { put("reqstBeginEndDe", "2026-12-01 ~ 예산 소진 시까지") }

        assertEquals(LocalDate.parse("2026-12-01"), draft.applyStartDate)
        assertNull(draft.applyEndDate)
        assertTrue(draft.rolling)
    }

    @ParameterizedTest
    @ValueSource(strings = ["세부사업별 상이", "선순 마감", "공고문 참조", "매월 10일 18:00까지", "모집 마감", ""])
    fun `날짜 범위도 상시성 문구도 아니면 버리지 않고 날짜 없이 둔다`(period: String) {
        val draft = normalize { put("reqstBeginEndDe", period) }

        assertFalse(draft.rolling)
        assertNull(draft.applyStartDate)
        assertNull(draft.applyEndDate)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://evil.example/",
            "https://www.bizinfo.go.kr@evil.example/",
            "http://www.bizinfo.go.kr/x",
            "",
        ],
    )
    fun `공식 사이트가 아닌 상세 링크는 버리고 출처 규칙으로 만든다`(url: String) {
        val draft = normalize { put("pblancUrl", url) }

        assertEquals(Source.BIZINFO.originalUrl("PBLN_000000000128359"), draft.originalUrl)
    }

    @Test
    fun `공고 ID가 없거나 날짜 범위가 깨졌으면 정규화하지 않는다`() {
        assertFailsWith<IllegalArgumentException> { normalize { remove("pblancId") } }
        assertFailsWith<IllegalArgumentException> { normalize { put("reqstBeginEndDe", "2026-13-01 ~ 2027-01-21") } }
        assertFailsWith<IllegalArgumentException> { normalize { put("reqstBeginEndDe", "2026-12-11 ~ 2027-01") } }
    }

    private fun byId(externalId: String) =
        bizinfoBatch("bizinfo/announcements-all.json").drafts.single { it.externalId == externalId }

    private fun normalize(change: ObjectNode.() -> Unit) =
        BizinfoNormalizer.normalize(item("PBLN_000000000128359").apply(change), TEST_JSON)

    private fun item(externalId: String): ObjectNode {
        val items =
            TEST_JSON
                .readTree(
                    fixture("bizinfo/announcements-all.json"),
                ).path("response")
                .path("body")
                .path("items")
                .path("item")
        return (items.single { it.path("pblancId").asString() == externalId } as ObjectNode).deepCopy()
    }
}
