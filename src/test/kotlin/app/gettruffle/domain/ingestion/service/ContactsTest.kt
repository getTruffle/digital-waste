package app.gettruffle.domain.ingestion.service

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ContactsTest {
    @Test
    fun `이메일과 휴대전화 번호를 자리표시로 바꾼다`() {
        assertEquals("[이메일]로 제출", Contacts.redact("hong.gildong@korea.kr로 제출"))
        assertEquals("문의 [휴대전화]", Contacts.redact("문의 010-1234-5678"))
        assertEquals("문의 [휴대전화]", Contacts.redact("문의 01012345678"))
        assertEquals("문의 [휴대전화]", Contacts.redact("문의 +82 10-1234-5678"))
        assertEquals("문의 [휴대전화]", Contacts.redact("문의 011.234.5678"))
        assertEquals("문의 [휴대전화]", Contacts.redact("문의 010. 1234. 5678"))
        assertEquals("문의 [휴대전화]", Contacts.redact("문의 010/1234-5678"))
        assertEquals("문의 [휴대전화]", Contacts.redact("문의 010) 1234-5678"))
        assertEquals("문의 [휴대전화]", Contacts.redact("문의 010 - 1234 - 5678"))
        assertEquals("문의 ([휴대전화])", Contacts.redact("문의 (010)1234-5678)"))
    }

    @Test
    fun `대표 번호, 유선 번호, 링크와 식별자 속 숫자는 그대로 둔다`() {
        val text =
            "대표 1588-0000, 02-2100-1234, https://plus.gov.kr/x?svcSeq=01012345678901 메뉴 DOM_00000190604600000, " +
                "기간 2026.10.16~2026.11.30, 금액 1,016,000원, 2019.01.01"

        assertEquals(text, Contacts.redact(text))
    }
}
