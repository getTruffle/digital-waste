package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.support.ANALYSIS_BODY
import app.gettruffle.support.TEST_JSON
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AnalysisInputsTest {
    private val input =
        ProfileInput(
            id = UUID.randomUUID(),
            source = Source.K_STARTUP,
            title = "2027년 예비창업패키지",
            organization = "창업진흥원",
            category = "사업화",
            applyStartDate = LocalDate.parse("2026-12-01"),
            applyEndDate = LocalDate.parse("2026-12-31"),
            rolling = false,
            bodyText = ANALYSIS_BODY,
            sourceHints = mapOf("schemaVersion" to 1, "supt_regin" to "서울", "aply_trgt" to listOf("대학생", "일반인")),
            contentHash = "0".repeat(64),
        )

    @Test
    fun `제목·기관·출처·접수 기간·출처 필드·본문 순서로 만든다`() {
        val built = AnalysisInputs.build(input, 20_000, TEST_JSON)

        assertFalse(built.truncated)
        assertEquals(
            "[제목]\n2027년 예비창업패키지\n\n[기관]\n창업진흥원\n\n[출처]\n창업진흥원 K-Startup\n\n" +
                "[접수 기간]\n2026-12-01 ~ 2026-12-31\n\n[출처 구조화 필드]\nsupt_regin: 서울\naply_trgt: 대학생, 일반인\n\n" +
                "[본문]\n$ANALYSIS_BODY",
            built.text,
        )
    }

    @Test
    fun `근거 대조 원문은 모델이 본 본문뿐이고 구조화 값을 옮겨 적은 절은 뺀다`() {
        val body = "[행사 내용]\n창업 교육\n\n[지역]\n서울\n\n[지원 지역]\n서울\n\n[지원 대상]\n서울 소재 기업"

        val built = AnalysisInputs.build(input.copy(bodyText = body), 20_000, TEST_JSON)

        assertEquals("[행사 내용]\n창업 교육\n\n[지원 대상]\n서울 소재 기업", built.evidenceSource)
        assertFalse("supt_regin" in built.evidenceSource || "2027년 예비창업패키지" in built.evidenceSource)
    }

    @Test
    fun `출처와 관계없이 모델에 가는 본문과 출처 필드의 이메일·휴대전화를 가린다`() {
        val withContacts =
            input.copy(
                bodyText = "$ANALYSIS_BODY\n\n문의: hong.gildong@example.go.kr / 010-1234-5678",
                sourceHints = mapOf("schemaVersion" to 1, "pbanc_ntrp_nm" to "담당 010 9876 5432"),
            )

        val built = AnalysisInputs.build(withContacts, 20_000, TEST_JSON)

        listOf("hong.gildong", "1234-5678", "9876").forEach { assertFalse(it in built.text, it) }
        assertTrue("[이메일]" in built.text && "[휴대전화]" in built.text)
        assertFalse("hong.gildong" in built.evidenceSource)
    }

    @Test
    fun `상시 모집과 날짜 없음은 말로 적는다`() {
        assertTrue("[접수 기간]\n상시 모집" in AnalysisInputs.build(input.copy(rolling = true), 20_000, TEST_JSON).text)
        val undated = input.copy(applyStartDate = null, applyEndDate = null, organization = null)
        val text = AnalysisInputs.build(undated, 20_000, TEST_JSON).text
        assertTrue("[접수 기간]\n명시 없음" in text && "[기관]\n명시 없음" in text)
    }

    @Test
    fun `길이 제한을 넘으면 본문 끝을 자르고 잘렸다고 표시한다`() {
        val built = AnalysisInputs.build(input.copy(bodyText = "가".repeat(30_000)), 1_000, TEST_JSON)

        assertTrue(built.truncated)
        assertEquals(1_000, built.text.length)
        assertTrue(built.text.startsWith("[제목]\n2027년 예비창업패키지"))
        assertTrue(built.evidenceSource.isNotEmpty() && built.text.endsWith(built.evidenceSource))
        assertEquals("", AnalysisInputs.build(input, 20, TEST_JSON).evidenceSource)
        assertEquals("", AnalysisInputs.build(input.copy(bodyText = "  "), 20_000, TEST_JSON).evidenceSource)
    }
}
