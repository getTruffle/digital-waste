package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import app.gettruffle.support.kStartupBatch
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

class KStartupNormalizerTest {
    @Test
    fun `저장한 모든 정상 응답이 빠짐없이 정규화된다`() {
        val pages =
            listOf(
                "announcements-open.json" to 20,
                "announcements-open-all.json" to 132,
                "announcements-closed.json" to 5,
            )

        pages.forEach { (path, expected) ->
            val batch = kStartupBatch("kstartup/$path")

            assertEquals(expected, batch.drafts.size, path)
            assertEquals(emptyList(), batch.rejectedIds, path)
            assertTrue(batch.drafts.all { it.originalUrl.startsWith("https://www.k-startup.go.kr/") }, path)
            assertTrue(batch.drafts.none { it.rolling }, path)
        }
    }

    @Test
    fun `공고 하나를 출처 필드에 맞게 옮긴다`() {
        val draft = byId("179986")

        assertEquals(Source.K_STARTUP, draft.source)
        assertEquals("2026년 스타트업 전문 분야 컨설팅 WEEK 참여자 모집", draft.title)
        assertEquals("광진경제허브센터", draft.organization)
        assertEquals("시설ㆍ공간ㆍ보육", draft.category)
        assertEquals(LocalDate.parse("2026-12-10"), draft.applyStartDate)
        assertEquals(LocalDate.parse("2026-12-16"), draft.applyEndDate)
        assertEquals(
            "https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=179986",
            draft.originalUrl,
        )
        assertTrue(draft.bodyText.startsWith("[공고 내용]\n세무·법률·투자유치/IR 분야 전문가 1:1 컨설팅"))
        assertTrue("[선정 절차]\n선정절차\n우선 신청자" in draft.bodyText)
        assertFalse("[지원 내용]" in draft.bodyText)
        assertEquals(179986, TEST_JSON.readTree(draft.rawPayload).path("pbanc_sn").asInt())
    }

    @Test
    fun `구조화 조건은 원문 그대로 힌트에 남긴다`() {
        val hints = byId("176442").sourceHints

        assertEquals(1, hints["schemaVersion"])
        assertEquals("기술개발(R&amp;D)", hints["supt_biz_clsfc"])
        assertTrue(hints.containsKey("biz_trgt_age"))
        assertTrue(hints.containsKey("supt_regin"))
        assertTrue(hints.containsKey("biz_enyy"))
        assertTrue(hints.containsKey("aply_trgt"))
    }

    @Test
    fun `분류와 담당 부서의 HTML 엔티티는 정규화에서 풀린다`() {
        assertEquals("기술개발(R&D)", byId("176442").category)
    }

    @Test
    fun `먼 마감일과 아직 시작 전인 공고도 날짜 그대로 둔다`() {
        assertEquals(LocalDate.parse("2028-04-30"), byId("177241").applyEndDate)
        assertEquals(LocalDate.parse("2026-12-16"), byId("179980").applyStartDate)
    }

    @Test
    fun `마감일이 상시모집 표현이면 마감일 없이 상시로 둔다`() {
        val draft = KStartupNormalizer.normalize(item("179986") { put("pbanc_rcpt_end_dt", "상시 모집") }, TEST_JSON)

        assertTrue(draft.rolling)
        assertNull(draft.applyEndDate)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://evil.example/phish",
            "https://www.k-startup.go.kr@evil.example/",
            "http://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=179986",
            "https://www.k-startup.go.kr:8443/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=179986",
            "",
        ],
    )
    fun `공식 사이트의 평범한 https 주소가 아닌 상세 링크는 버리고 출처 규칙으로 만든다`(detailUrl: String) {
        val draft = KStartupNormalizer.normalize(item("179986") { put("detl_pg_url", detailUrl) }, TEST_JSON)

        assertEquals(Source.K_STARTUP.originalUrl("179986"), draft.originalUrl)
    }

    @Test
    fun `원본 페이로드에는 담당자 연락처 필드를 남기지 않는다`() {
        val raw = TEST_JSON.readTree(byId("179933").rawPayload)

        assertFalse(raw.has("prch_cnpl_no"))
        assertFalse(raw.has("aply_mthd_eml_rcpt_istc"))
        assertTrue(raw.has("biz_pbanc_nm"))
    }

    @Test
    fun `공고 번호가 없거나 날짜가 깨진 항목은 정규화하지 않는다`() {
        assertFailsWith<IllegalArgumentException> {
            KStartupNormalizer.normalize(item("179986") { remove("pbanc_sn") }, TEST_JSON)
        }
        assertFailsWith<IllegalArgumentException> {
            KStartupNormalizer.normalize(item("179986") { put("pbanc_rcpt_end_dt", "20261399") }, TEST_JSON)
        }
        assertFailsWith<IllegalArgumentException> {
            KStartupNormalizer.normalize(item("179986") { put("biz_pbanc_nm", " ") }, TEST_JSON)
        }
    }

    private fun byId(externalId: String) =
        kStartupBatch("kstartup/announcements-open-all.json").drafts.single { it.externalId == externalId }

    private fun item(
        externalId: String,
        change: ObjectNode.() -> Unit,
    ): ObjectNode {
        val items = TEST_JSON.readTree(fixture("kstartup/announcements-open-all.json")).path("data")
        val node = items.single { it.path("pbanc_sn").asString() == externalId } as ObjectNode
        return node.deepCopy().apply(change)
    }
}
