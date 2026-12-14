package app.gettruffle.domain.eligibility.dto

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RegionTest {
    @Test
    fun `시도의 정식 이름과 줄임말을 읽는다`() {
        assertEquals(Region.SEOUL, Region.parse("서울특별시"))
        assertEquals(Region.SEOUL, Region.parse("서울"))
        assertEquals(Region.GANGWON, Region.parse("강원특별자치도"))
        assertEquals(Region.GANGWON, Region.parse("강원도"))
        assertEquals(Region.JEONBUK, Region.parse("전라북도"))
        assertEquals(Region.SEJONG, Region.parse(" 세종 "))
    }

    @Test
    fun `통합 전 광주와 전남 이름은 통합 시도로 읽는다`() {
        listOf("전남광주통합특별시", "전남광주", "광주광역시", "광주", "전라남도", "전남").forEach {
            assertEquals(Region.JEONNAM_GWANGJU, Region.parse(it), it)
        }
    }

    @Test
    fun `시군구, 경기 광주시, 모르는 이름은 추측하지 않는다`() {
        assertNull(Region.parse("강남구"))
        assertNull(Region.parse("광주시"))
        assertNull(Region.parse("전국"))
        assertNull(Region.parse(null))
    }

    @Test
    fun `기관 이름 앞의 시도를 읽는다`() {
        assertEquals(Region.SEOUL, Region.leading("서울특별시 강남구"))
        assertEquals(Region.GYEONGGI, Region.leading("경기도 광주시"))
        assertEquals(Region.JEONNAM_GWANGJU, Region.leading("전남광주통합특별시 동구"))
        assertEquals(Region.BUSAN, Region.leading("부산광역시"))
        assertNull(Region.leading("보건복지부"))
        assertNull(Region.leading("서울시립대학교"))
    }

    @Test
    fun `통합 뒤 시도는 16개다`() {
        assertEquals(16, Region.entries.size)
    }

    @Test
    fun `다른 낱말이 시작하는 줄임말은 시도로 보지 않는다`() {
        assertFalse(Region.GYEONGGI.mentionedIn("경기 침체로 매출이 줄어든"))
        assertFalse(Region.GYEONGGI.mentionedIn("경기장 대관"))
        assertFalse(Region.DAEJEON.mentionedIn("디지털 대전환"))
        assertFalse(Region.SEJONG.mentionedIn("세종대왕 탄신일"))
        assertFalse(Region.BUSAN.mentionedIn("농업 부산물"))
        assertFalse(Region.JEONNAM_GWANGJU.mentionedIn("경기도 광주시"))

        assertTrue(Region.GYEONGGI.mentionedIn("경기 지역 거주"))
        assertTrue(Region.GYEONGGI.mentionedIn("경기 장애인 일자리"))
        assertTrue(Region.GYEONGGI.mentionedIn("경기도 소재"))
        assertTrue(Region.DAEJEON.mentionedIn("대전 소재 기업"))
        assertTrue(Region.SEJONG.mentionedIn("세종시 거주"))
        assertTrue(Region.BUSAN.mentionedIn("부산 거주 청년"))
    }
}
