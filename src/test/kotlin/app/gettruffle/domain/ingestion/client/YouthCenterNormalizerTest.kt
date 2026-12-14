package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YouthCenterNormalizerTest {
    private val items: List<JsonNode> =
        TEST_JSON
            .readTree(fixture("youth-center/policies-page1.json"))
            .path("result")
            .path("youthPolicyList")
            .toList()

    @Test
    fun `저장한 목록의 모든 정책을 공고로 바꾼다`() {
        val drafts = items.map { YouthCenterNormalizer.normalize(it, TEST_JSON) }

        assertEquals(10, drafts.size)
        assertTrue(drafts.all { it.source == Source.YOUTH_CENTER && it.bodyText.isNotBlank() })
        assertTrue(drafts.all { Source.YOUTH_CENTER.isOfficialUrl(it.originalUrl) })
    }

    @Test
    fun `기간 정책은 신청 기간을 날짜로 읽고 원문 링크와 지역·분류를 채운다`() {
        val draft = YouthCenterNormalizer.normalize(items[0], TEST_JSON)

        assertEquals("20261204005400214901", draft.externalId)
        assertEquals("보령형 지역주도형 청년일자리사업", draft.title)
        assertEquals("지역경제과", draft.organization)
        assertEquals("재직자", draft.category)
        assertEquals(LocalDate.parse("2026-01-19"), draft.applyStartDate)
        assertEquals(LocalDate.parse("2026-02-09"), draft.applyEndDate)
        assertFalse(draft.rolling)
        assertEquals(
            "https://www.youthcenter.go.kr/youthPolicy/ythPlcyTotalSearch/ythPlcyDetail/20261204005400214901",
            draft.originalUrl,
        )
        assertEquals(listOf("충청남도"), draft.sourceHints["regions"])
        assertTrue(draft.bodyText.startsWith("[정책 설명]\n"))
        // Agency names and the business period are structured values and stay out of the quotable body.
        assertFalse("[운영 기관]" in draft.bodyText)
        assertFalse("[사업 기간]" in draft.bodyText)
        assertEquals("20260401", draft.sourceHints["bizPrdBgngYmd"])
    }

    @Test
    fun `상시 정책은 날짜 없이 상시 모집이고 같은 기관 이름은 한 번만 쓴다`() {
        val draft = YouthCenterNormalizer.normalize(items[1], TEST_JSON)

        assertTrue(draft.rolling)
        assertNull(draft.applyStartDate)
        assertNull(draft.applyEndDate)
        assertEquals("전남광주통합특별시", draft.organization)
        assertEquals(listOf("전남광주통합특별시"), draft.sourceHints["regions"])
        // All 27 districts of the merged province are listed.
        assertEquals(emptyList<String>(), draft.sourceHints["partialRegions"])
    }

    @Test
    fun `담당자 이름과 조회수는 원본 사본에도 남기지 않고 본문의 연락처는 가린다`() {
        val node =
            (items[0].deepCopy() as ObjectNode).apply {
                put("sprvsnInstPicNm", "홍길동")
                put("operInstPicNm", "김철수")
                put("plcyAplyMthdCn", "이메일 hong.gildong@korea.kr 로 신청, 문의 010-1234-5678")
            }

        val draft = YouthCenterNormalizer.normalize(node, TEST_JSON)

        listOf("홍길동", "김철수", "inqCnt", "hong.gildong", "010-1234-5678").forEach {
            assertFalse(it in draft.rawPayload, it)
        }
        assertFalse("hong.gildong" in draft.bodyText)
        assertFalse("010-1234-5678" in draft.bodyText)
    }

    @Test
    fun `모든 시도를 덮는 지역 코드는 전국이고 옛 광주·전남 코드는 통합 시도로 읽는다`() {
        val everyProvince =
            "11110,26110,27110,28110,29110,30110,31110,36110," + "41110,42110,43110,44110,45110,47110,48110,50110"

        assertEquals(listOf("전국"), YouthCenterNormalizer.provinces(everyProvince))
        assertEquals(listOf("전남광주통합특별시"), YouthCenterNormalizer.provinces("29110,46110,12110,"))
        assertEquals(emptyList(), YouthCenterNormalizer.provinces(""))
        // One district of a province is partial; every Sejong district (there is one) is whole.
        assertEquals(listOf("전남광주통합특별시"), YouthCenterNormalizer.partialProvinces("12330"))
        assertEquals(emptyList(), YouthCenterNormalizer.partialProvinces("36110"))
    }

    @Test
    fun `신청 기간이 둘이면 첫 기간을 쓰고 기간 형식이 틀리거나 정책 번호가 아니면 받지 않는다`() {
        val twoPeriods = (items[0].deepCopy() as ObjectNode).put("aplyYmd", "20260101 ~ 20261231\\N20270101 ~ 20271231")
        val draft = YouthCenterNormalizer.normalize(twoPeriods, TEST_JSON)
        assertEquals(LocalDate.parse("2026-12-31"), draft.applyEndDate)

        val badPeriod = (items[0].deepCopy() as ObjectNode).put("aplyYmd", "2026년 상반기")
        assertFailsWith<IllegalArgumentException> { YouthCenterNormalizer.normalize(badPeriod, TEST_JSON) }
        val badId = (items[0].deepCopy() as ObjectNode).put("plcyNo", "R2026")
        assertFailsWith<IllegalArgumentException> { YouthCenterNormalizer.normalize(badId, TEST_JSON) }
    }
}
