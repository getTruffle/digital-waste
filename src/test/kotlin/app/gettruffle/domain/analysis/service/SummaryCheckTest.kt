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
    fun `본문에 단위까지 있는 숫자와 그대로 있는 서류만 남긴다`() {
        val result = SummaryCheck.apply(summary, ANALYSIS_BODY)

        assertEquals(emptyList(), result.failures)
        assertEquals(summary, result.summary)
    }

    @Test
    fun `본문에 없는 금액·나이가 든 줄은 비우고 없는 서류는 뺀다`() {
        val invented =
            summary.copy(
                target = "만 34세 이하 예비창업자",
                benefit = "최대 5,000만 원 사업화 자금",
                documents = listOf("사업계획서", "재무제표"),
            )

        val result = SummaryCheck.apply(invented, ANALYSIS_BODY)

        assertEquals(listOf("target", "benefit", "documents[1]"), result.failures)
        assertNull(result.summary.target)
        assertNull(result.summary.benefit)
        assertEquals(listOf("사업계획서"), result.summary.documents)
    }

    @Test
    fun `쉼표와 띄어쓰기가 달라도 같은 금액으로 본다`() {
        val result = SummaryCheck.apply(summary.copy(benefit = "1억원 지원"), "$ANALYSIS_BODY\n최대 3,000만원")

        assertEquals("1억원 지원", result.summary.benefit)
        assertEquals(
            "3,000 만원",
            SummaryCheck.apply(summary.copy(benefit = "3,000 만원"), "$ANALYSIS_BODY\n최대 3,000만원").summary.benefit,
        )
    }
}
