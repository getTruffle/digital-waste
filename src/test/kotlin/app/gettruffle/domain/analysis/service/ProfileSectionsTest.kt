package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.Section
import app.gettruffle.domain.announcement.dto.SectionKey
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ProfileSectionsTest {
    @Test
    fun `출처마다 다른 절 이름을 표준 절로 옮기고 원래 이름은 남긴다`() {
        val body = "[공고 내용]\n모집합니다.\n\n[신청 대상]\n예비창업자\n\n[선정 절차]\n서류 평가\n\n[우대 사항]\n청년"

        assertEquals(
            listOf(
                Section(SectionKey.PURPOSE, "공고 내용", "모집합니다."),
                Section(SectionKey.TARGET, "신청 대상", "예비창업자"),
                Section(SectionKey.SELECTION, "선정 절차", "서류 평가"),
                Section(SectionKey.OTHER, "우대 사항", "청년"),
            ),
            ProfileSections.of(body),
        )
    }

    @Test
    fun `온통청년 절 이름도 표준 절로 옮긴다`() {
        val body = "[정책 설명]\n청년 지원\n\n[추가 신청 자격]\n만 19~34세\n\n[참여 제한 대상]\n재학생 제외\n\n[심사 방법]\n서류"

        assertEquals(
            listOf(SectionKey.PURPOSE, SectionKey.TARGET, SectionKey.EXCLUSION, SectionKey.SELECTION),
            ProfileSections.of(body).map { it.key },
        )
    }

    @Test
    fun `본문 안의 대괄호 줄은 절 머리글로 보지 않는다`() {
        val body = "[사업 목적]\n문화예술교육\n\n[단편영화 제작]\n영상 교육을 한다\n\n[지원 대상]\n장애인"

        val sections = ProfileSections.of(body)

        assertEquals(listOf("사업 목적", "지원 대상"), sections.map { it.label })
        assertEquals("문화예술교육\n\n[단편영화 제작]\n영상 교육을 한다", sections.first().text)
    }

    @Test
    fun `처음 아는 머리글 앞의 본문은 버리지 않고 기타 절로 남긴다`() {
        val body = "[새로운 항목]\n앞부분\n\n[지원 대상]\n청년"

        assertEquals(
            listOf(
                Section(SectionKey.OTHER, "", "[새로운 항목]\n앞부분"),
                Section(SectionKey.TARGET, "지원 대상", "청년"),
            ),
            ProfileSections.of(body),
        )
    }

    @Test
    fun `머리글이 없으면 본문 전체를 한 절로 두고 빈 본문은 절이 없다`() {
        assertEquals(listOf(Section(SectionKey.OTHER, "", "그냥 본문")), ProfileSections.of("그냥 본문"))
        assertEquals(emptyList(), ProfileSections.of("  "))
    }
}
