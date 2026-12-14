package app.gettruffle.support

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LiveCaptureTest {
    @Test
    fun `이메일 앞부분과 휴대전화를 가리되 JSON 이스케이프 문자는 건드리지 않는다`() {
        val raw = """{"text":"신청\nnamed.person@korea.kr 또는 010-1234-5678"}"""

        val masked = LiveCapture.mask(raw)

        assertEquals("""{"text":"신청\nmasked@korea.kr 또는 010-0000-0000"}""", masked)
        TEST_JSON.readTree(masked)
    }

    @Test
    fun `담당자 이름 필드는 값을 비운다`() {
        val raw = """{"sprvsnInstPicNm":"홍길동","operInstPicNm" : "김철수","plcyNm":"청년 정책"}"""

        assertEquals("""{"sprvsnInstPicNm":"","operInstPicNm":"","plcyNm":"청년 정책"}""", LiveCapture.mask(raw))
    }
}
