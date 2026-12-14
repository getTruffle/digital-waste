package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.dto.AnalysisSummary
import app.gettruffle.domain.eligibility.dto.OtherCategory
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.support.ANALYSIS_BODY
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SummaryCheckTest {
    private val summary =
        AnalysisSummary(
            target = "공고일 기준 만 39세 이하 예비창업자",
            benefit = "최대 1억 원 사업화 자금",
            deadline = null,
            documents = listOf("사업계획서", "신분증 사본"),
        )

    @Test
    fun `추가 확인 문구는 원문에 없는 숫자·단언이면 지우지 않고 원문 근거와 중립 라벨로 바꾼다`() {
        val body = "$ANALYSIS_BODY\n\n가구 중위소득 150% 이하인 자"
        val others =
            listOf(
                OtherCondition("소득", "중위소득 150% 이하", "가구 중위소득 150% 이하인 자"),
                OtherCondition("소득", "중위소득 120% 이하", "가구 중위소득 150% 이하인 자"),
                OtherCondition("소득 무관 전액 지원", "중위소득 150% 이하", "가구 중위소득 150% 이하인 자"),
                OtherCondition("재직", "담당자에게 문의", null),
            )

        val result = SummaryCheck.others(others, body)

        assertEquals(others[0], result.others[0])
        assertEquals("가구 중위소득 150% 이하인 자", result.others[1].description)
        assertEquals("기타 조건", result.others[2].label)
        assertEquals("공고 원문에서 조건을 확인하세요", result.others[3].description)
        assertEquals(4, result.others.size)
        assertEquals(listOf("others[1].description", "others[2].label", "others[3].description"), result.failures)
    }

    @Test
    fun `마감일은 본문에 그 월·일이 적혀 있을 때만 남긴다`() {
        val body = "$ANALYSIS_BODY\n\n□ 모집기간 : 2026. 11. 30.(월) 15:00 ~ 12. 18.(금) 15:00"
        val stated = summary.copy(deadline = LocalDate.parse("2026-12-18"))
        val fromPeriodField = summary.copy(deadline = LocalDate.parse("2026-12-16"))

        assertEquals(LocalDate.parse("2026-12-18"), SummaryCheck.apply(stated, newLoan = false, body).summary.deadline)
        val dropped = SummaryCheck.apply(fromPeriodField, newLoan = false, body)
        assertEquals(null, dropped.summary.deadline)
        assertEquals(listOf("deadline"), dropped.failures)
        val compact = "$ANALYSIS_BODY\n\n접수: 2026.12.18.까지"
        assertEquals(
            LocalDate.parse("2026-12-18"),
            SummaryCheck.apply(stated, newLoan = false, compact).summary.deadline,
        )
        val amount = summary.copy(deadline = LocalDate.parse("2027-01-05"))
        assertEquals(
            null,
            SummaryCheck.apply(amount, newLoan = false, "$ANALYSIS_BODY\n\n최대 1.5억원 지원").summary.deadline,
        )
    }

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
    fun `역할이나 행위를 말하는 팀장·대리만 연락처로 보지 않고 번호는 어떤 꼴이든 잡는다`() {
        assertFalse(SummaryCheck.mentionsContact("팀장 포함 전원 만 39세 이하"))
        assertFalse(SummaryCheck.mentionsContact("대리인 위임장(대리 신청 시)"))
        assertFalse(SummaryCheck.mentionsContact("사업 기간 2026. 1. 1. ~ 2026. 12. 31."))
        assertFalse(SummaryCheck.mentionsContact("최대 10,000,000원 지원"))

        listOf(
            "홍길동 대리",
            "김철수 팀장(경영지원팀)",
            "담당 홍길동 팀장 및 김영희 연구원(내선 1234)",
            "담당 팀장 이상민, 대리 이하나",
            "문의처 경영지원팀",
            "자세한 사항은 홈페이지 공지를 확인하거나 문의 바랍니다",
            "담당 주무관",
            "○ 유선전화 신청(문의) : 1577-5625",
            "[입점 관련 문의] 1522-6009",
            "(사업 내용 관련 문의) 사업팀 032-8500-217",
            "042.868.1234",
            "042)868-1234",
            "02 123 4567",
            "TEL. 02-123-4567",
            "☎ 1588 0000",
        ).forEach { assertTrue(SummaryCheck.mentionsContact(it), it) }
    }

    @Test
    fun `연도·금액 범위와 쉼표로 나열한 숫자는 전화번호로 보지 않는다`() {
        listOf(
            "1990-2006년생",
            "1500-3000만원",
            "1,800-2,400만 원",
            "1,950-2,100억",
            "10.000.000원",
            "(10)100-200만원",
            "01, 02, 03, 04, 05",
            "1500-3000 만원",
            "1800-2400 만 원",
            "연 1800 2000명",
            "1,050.500.000",
            "10.000.000 원",
        ).forEach { assertFalse(SummaryCheck.mentionsContact(it), it) }
        listOf(
            "02-123-4567",
            "(02)123-4567",
            "02.123.4567",
            "010 1234 5678",
            "1588-1234",
            "1544.1234",
            // Lines from stored feeds where a number sits in a list or next to other figures.
            "※ 발송 후 061-752-8590, 8591로 접수 여부 확인",
            "033-250-7568, 7558",
            "051-600-1389,  051-600-1388",
            "전화(1366, 02-735-8994)로 상담을 요청한다",
            "1. 02-123-4567",
            "2026.12.18. 02-123-4567",
            "033-123-4567 원주시청",
            "02-123-4567 만 39세",
            "(02) 123 4567",
            "02-123 4567",
            "1588 1234",
            "02－123－4567",
            "02–123–4567",
            "T.02-123-4567",
            "F.02-123-4568",
            "가.02-123-4567",
        ).forEach { assertTrue(SummaryCheck.mentionsContact(it), it) }
    }

    @Test
    fun `저장된 추가 조건에서는 연락처가 든 근거·문구만 지운다`() {
        val cleaned =
            SummaryCheck.withoutContacts(
                listOf(
                    OtherCondition("소득", "소득 확인 서류 필요", "소득 확인 서류(☎ 1588-1234)", OtherCategory.INCOME),
                    OtherCondition("서류", "담당자 홍길동에게 제출", "사업계획서 제출", OtherCategory.OTHER),
                    OtherCondition("재직", "중소기업 재직자", "중소기업에 재직 중인 자", OtherCategory.EMPLOYMENT),
                ),
            )

        assertEquals(listOf(null, "사업계획서 제출", "중소기업에 재직 중인 자"), cleaned.map { it.evidence })
        assertEquals(listOf("소득 확인 서류 필요", "사업계획서 제출", "중소기업 재직자"), cleaned.map { it.description })
        assertEquals(3, cleaned.size)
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
