package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.dto.AnalysisSummary
import app.gettruffle.support.ANALYSIS_BODY
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SummaryCheckTest {
    private val summary =
        AnalysisSummary(
            target = "공고일 기준 만 39세 이하 예비창업자",
            benefit = "최대 1억 원 사업화 자금",
            deadline = null,
            documents = listOf("사업계획서", "신분증 사본"),
        )

    @Test
    fun `본문에 같은 숫자 토큰과 서류가 있으면 그대로 둔다`() {
        val result = SummaryCheck.apply(summary, newLoan = false, ANALYSIS_BODY)

        assertEquals(emptyList(), result.failures)
        assertEquals(summary, result.summary)
    }

    @Test
    fun `숫자는 통째로 맞아야 하고 큰 수의 일부나 다른 단위는 통과하지 않는다`() {
        val cases =
            listOf(
                "최대 1억 원" to "최대 11억원",
                "최대 5천만 원" to "최대 1억 5천만원",
                "창업 3년 이내" to "2023년 1월 1일 이후 설립",
                "금리 5%" to "연 0.5%",
                "1억 5천만 원" to "최대 1억원, 자부담 5천만원",
                "6개월 지원" to "6개 기업 선정",
                "20팀 선발" to "2026년 공모",
            )

        cases.forEach { (line, body) ->
            assertNull(
                SummaryCheck.apply(summary.copy(benefit = line), false, body).summary.benefit,
                line,
            )
        }
        assertEquals("1억 5천만 원", check("1억 5천만 원", "최대 1억 5천만원").summary.benefit)
        assertEquals("3,000 만원", check("3,000 만원", "최대 3,000만원").summary.benefit)
    }

    @Test
    fun `한글 금액, 무상·전액 같은 단언, 대상 줄의 지역은 본문에 그대로 있어야 한다`() {
        assertNull(check("최대 오천만 원 지원", "").summary.benefit)
        assertEquals("최대 오천만 원 지원", check("최대 오천만 원 지원", "최대 오천만원 지원").summary.benefit)
        assertNull(check("무상 지원", "").summary.benefit)
        val seoulOnly = SummaryCheck.apply(summary.copy(target = "서울 소재 예비창업자"), false, ANALYSIS_BODY)
        assertNull(seoulOnly.summary.target)
        assertEquals(listOf("target"), seoulOnly.failures)
    }

    @Test
    fun `담당자 이름이나 연락처가 든 줄과 서류는 버린다`() {
        val result =
            SummaryCheck.apply(
                summary.copy(benefit = "문의 홍길동 주무관 02-123-4567", documents = listOf("사업계획서", "담당자 확인서")),
                false,
                "$ANALYSIS_BODY\n문의 홍길동 주무관 02-123-4567\n담당자 확인서",
            )

        assertEquals(listOf("benefit", "documents"), result.failures)
        assertNull(result.summary.benefit)
        assertEquals(emptyList(), result.summary.documents)
    }

    @Test
    fun `대출 공고의 지원 줄이 대출이라고 말하지 않으면 비운다`() {
        val body = "$ANALYSIS_BODY\n최대 1억 원 저금리 융자"

        assertNull(SummaryCheck.apply(summary, newLoan = true, body).summary.benefit)
        assertEquals(
            "최대 1억 원 저금리 융자",
            SummaryCheck.apply(summary.copy(benefit = "최대 1억 원 저금리 융자"), newLoan = true, body).summary.benefit,
        )
    }

    @Test
    fun `서류가 하나라도 본문에 없으면 목록 전체를 비워 덜 준비하게 하지 않는다`() {
        val result = SummaryCheck.apply(summary.copy(documents = listOf("사업계획서", "재무제표(최근 3년)")), false, ANALYSIS_BODY)

        assertEquals(listOf("documents"), result.failures)
        assertEquals(emptyList(), result.summary.documents)
    }

    private fun check(
        benefit: String,
        extra: String,
    ) = SummaryCheck.apply(summary.copy(benefit = benefit), false, "$ANALYSIS_BODY\n$extra")
}
