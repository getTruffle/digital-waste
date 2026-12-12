package app.gettruffle.domain.ingestion.service

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlainTextTest {
    @Test
    fun `HTML 엔티티를 되돌린다`() {
        assertEquals("기술개발(R&D)", PlainText.of("기술개발(R&amp;D)"))
        assertEquals("혁신성장부 (성남 식품제조 소공인특화지원센터)", PlainText.of("혁신성장부 &#40;성남 식품제조 소공인특화지원센터&#41;"))
        assertEquals("만 39세 < 나이", PlainText.of("만 39세 &lt; 나이"))
    }

    @Test
    fun `태그를 지우고 줄바꿈 태그는 줄바꿈으로 바꾼다`() {
        val text = PlainText.of("<p>지원 대상</p><div>예비창업자<br/>초기창업자</div><b>우대</b>")

        assertEquals("지원 대상\n예비창업자\n초기창업자\n우대", text)
    }

    @Test
    fun `이스케이프된 마크업도 태그로 보고 지운다`() {
        assertEquals("굵게\n다음 줄", PlainText.of("&lt;b&gt;굵게&lt;/b&gt;&lt;br&gt;다음 줄"))
    }

    @Test
    fun `줄바꿈과 공백을 정리한다`() {
        val text = PlainText.of("선정절차\n우선 신청자   우선 선발\r\n\r\n\r\n\r\n 서류  심사 \r\n")

        assertEquals("선정절차\n우선 신청자 우선 선발\n\n서류 심사", text)
    }

    @Test
    fun `비어 있으면 빈 문자열이고 orNull은 null이다`() {
        assertEquals("", PlainText.of(null))
        assertEquals("", PlainText.of(" <br> "))
        assertNull(PlainText.orNull("  "))
    }
}
