package app.gettruffle.domain.announcement.service

import app.gettruffle.support.draft
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ContentHashTest {
    private val base = ContentHash.of(draft())

    @Test
    fun `같은 내용이면 같은 64자리 16진수 해시다`() {
        val again = ContentHash.of(draft())

        assertEquals(base, again)
        assertEquals(64, base.length)
        assertEquals(true, base.all { it in "0123456789abcdef" })
    }

    @Test
    fun `분석에 쓰는 필드가 바뀌면 해시가 바뀐다`() {
        val changed =
            listOf(
                draft(title = "다른 제목"),
                draft(organization = "다른 기관"),
                draft(organization = null),
                draft(applyStartDate = LocalDate.parse("2026-12-02")),
                draft(applyEndDate = LocalDate.parse("2027-01-31")),
                draft(applyEndDate = null, rolling = true),
                draft(bodyText = "다른 본문"),
                draft(sourceHints = mapOf("schemaVersion" to 1, "supt_regin" to "서울")),
            )

        changed.forEach { assertNotEquals(base, ContentHash.of(it), it.toString()) }
    }

    @Test
    fun `원본 페이로드, 분류, 원문 링크만 바뀌면 해시는 그대로다`() {
        val unchanged =
            listOf(
                draft(rawPayload = """{"pbanc_sn":179986,"view_cnt":999}"""),
                draft(category = "멘토링ㆍ컨설팅ㆍ교육"),
            )

        unchanged.forEach { assertEquals(base, ContentHash.of(it)) }
    }

    @Test
    fun `출처 힌트의 키 순서는 해시에 영향이 없다`() {
        val reordered = draft(sourceHints = linkedMapOf("supt_regin" to "전국", "schemaVersion" to 1))

        assertEquals(base, ContentHash.of(reordered))
    }
}
