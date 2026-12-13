package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.TEST_JSON
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.ObjectNode
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubsidyScopeTest {
    @Test
    fun `공고명이나 지원대상에 청년·창업·스타트업·대학생이 있으면 받는다`() {
        assertTrue(includes(title = "청년 마을 활동가 모집"))
        assertTrue(includes(title = "콘텐츠 스타트업 투자연계"))
        assertTrue(includes(target = "예비 창업자 및 창업 3년 이내 기업"))
        assertTrue(includes(target = "대학생 서포터즈"))
        assertFalse(includes(title = "야영장 안전 위생시설 개보수"))
    }

    @Test
    fun `청년·학생·창업자 속성은 장년·노년이 함께 없을 때만 받는다`() {
        assertTrue(includes(attributes = """["3.교육 보장 서비스","대학생","창업자","청년(19~29세)","중년(30~49세)"]"""))
        assertTrue(includes(attributes = """["13.1차 산업지원 서비스","청년(19~29세)","중년(30~49세)"]"""))
        assertFalse(includes(attributes = """["10.고용안정 서비스","청년(19~29세)","장년(50~64세)","노년(65세 이상)"]"""))
        assertFalse(includes(attributes = """["13.1차 산업지원 서비스","창업자","청년(19~29세)","노년(65세 이상)"]"""))
        assertFalse(includes(attributes = """["4.문화활동 서비스","소기업"]"""))
    }

    @Test
    fun `속성 칸이 비었거나 배열이 아니면 속성이 없는 것으로 본다`() {
        assertFalse(includes(attributes = ""))
        assertFalse(includes(attributes = "청년(19~29세)"))
        assertFalse(includes(attributes = """{"a":1}"""))
    }

    private fun includes(
        title: String = "",
        target: String = "",
        attributes: String = "",
    ): Boolean {
        val node: ObjectNode =
            TEST_JSON
                .createObjectNode()
                .put("PBLANC_NM", title)
                .put("SPORT_TRGET_CN", target)
                .put("CMMN_ATRB_NM", attributes)
        return SubsidyScope.includes(node, TEST_JSON)
    }
}
