package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import app.gettruffle.support.scholarshipBatch
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScholarshipNormalizerTest {
    private val university =
        scholarshipBatch(
            ScholarshipDataset.UNIVERSITY,
            "scholarship/university-page1.json",
            "scholarship/university-page2.json",
        )
    private val highSchool = scholarshipBatch(ScholarshipDataset.HIGH_SCHOOL, "scholarship/high-school-page1.json")
    private val overseas = scholarshipBatch(ScholarshipDataset.OVERSEAS, "scholarship/overseas-page1.json")

    @Test
    fun `저장한 대학생·고등학생 응답이 빠짐없이 정규화되고 외부 id가 겹치지 않는다`() {
        assertEquals(1944, university.drafts.size)
        assertEquals(emptyList(), university.rejectedIds)
        assertEquals(1000, highSchool.drafts.size)
        assertEquals(emptyList(), highSchool.rejectedIds)

        val ids = (university.drafts + highSchool.drafts + overseas.drafts).map { it.externalId }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(university.drafts.all { it.externalId.startsWith("u:") })
        assertTrue(highSchool.drafts.all { it.externalId.startsWith("h:") })
    }

    @Test
    fun `장학금 하나를 출처 필드에 맞게 옮긴다`() {
        val draft = university.drafts.first { it.title == "행복나눔 장학생" }

        assertEquals(Source.KOSAF_SCHOLARSHIP, draft.source)
        assertEquals("u:${draft.organization}|행복나눔 장학생", draft.externalId)
        assertEquals("장학금", draft.category)
        assertEquals(LocalDate.parse("2026-09-14"), draft.applyStartDate)
        assertEquals(LocalDate.parse("2026-10-02"), draft.applyEndDate)
        assertFalse(draft.rolling)
        assertEquals("https://www.data.go.kr/data/15028252/fileData.do", draft.originalUrl)
        assertTrue(draft.bodyText.contains("[성적 기준]\n○ 26년도 1학기 12학점 이상"))
        assertTrue(draft.bodyText.contains("[선발 인원]\n○ 12명"))
    }

    @Test
    fun `자격 조건 열과 기관 홈페이지는 원문 그대로 힌트에 남긴다`() {
        val uni = university.drafts.first().sourceHints
        val high = highSchool.drafts.first().sourceHints

        assertEquals("university", uni["dataset"])
        assertTrue(uni.keys.containsAll(listOf("운영기관구분", "학자금유형구분", "대학구분", "학년구분", "학과구분", "홈페이지 주소")))
        assertEquals("high_school", high["dataset"])
        assertTrue(high["학교구분"] != null)
        assertTrue(high.containsKey("홈페이지 주소"))
    }

    // Free-text columns are stored verbatim, so a re-captured fixture must not bring in a contact person's details.
    @Test
    fun `저장한 응답에 이메일·휴대전화 번호가 없다`() {
        val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
        val mobile = Regex("""(?<![0-9A-Za-z_])01[016789]([-. ]?)[0-9]{3,4}\1[0-9]{4}(?![0-9])""")

        listOf(
            "scholarship/university-page1.json",
            "scholarship/university-page2.json",
            "scholarship/high-school-page1.json",
        ).forEach { path ->
            val text = fixture(path)
            assertFalse(email.containsMatchIn(text), "email in $path")
            assertFalse(mobile.containsMatchIn(text), "mobile number in $path")
        }
    }

    @Test
    fun `해외유학 장학금은 열 이름이 달라도 같은 모양으로 옮기고 날짜 없이 데이터셋 페이지로 링크한다`() {
        assertEquals(75, overseas.drafts.size)
        assertEquals(emptyList(), overseas.rejectedIds)
        assertTrue(overseas.drafts.all { it.externalId.startsWith("o:") })
        assertTrue(overseas.drafts.all { it.originalUrl == "https://www.data.go.kr/data/15145372/fileData.do" })
        assertTrue(overseas.drafts.all { it.applyStartDate == null && it.applyEndDate == null && !it.rolling })

        val draft = overseas.drafts.single { it.externalId == "o:한미교육위원단|교수/전문가 장학 프로그램" }
        assertEquals("교수/전문가 장학 프로그램", draft.title)
        assertEquals("한미교육위원단", draft.organization)
        assertTrue(draft.bodyText.contains("[지원 내역]\n○ 생활비 : 월 $3164~$4805"))
        assertTrue(draft.bodyText.contains("[언어 기준]\n※ 기관확인필요"))
        assertEquals("overseas", draft.sourceHints["dataset"])
        assertEquals("대학(박사)", draft.sourceHints["학교구분"])
        assertEquals("https://www.fulbright.or.kr", draft.sourceHints["홈페이지 주소"])
    }

    @Test
    fun `고등학생 장학금은 고등학생 데이터셋 페이지로 링크한다`() {
        assertTrue(highSchool.drafts.all { it.originalUrl == "https://www.data.go.kr/data/15116988/fileData.do" })
    }

    @Test
    fun `기관명이나 상품명이 없거나 모집일이 날짜가 아니면 정규화하지 않는다`() {
        assertFailsWith<IllegalArgumentException> { normalize { put("상품명", " ") } }
        assertFailsWith<IllegalArgumentException> { normalize { remove("운영기관명") } }
        assertFailsWith<IllegalArgumentException> { normalize { put("모집종료일", "2026-02-30") } }
        assertFailsWith<IllegalArgumentException> { normalize { put("모집시작일", "2026-12-31") } }
    }

    private fun normalize(change: ObjectNode.() -> Unit) {
        val first = TEST_JSON.readTree(fixture("scholarship/university-page1.json")).path("data")[0] as ObjectNode
        ScholarshipNormalizer.normalize(first.deepCopy().apply(change), ScholarshipDataset.UNIVERSITY, TEST_JSON)
    }
}
