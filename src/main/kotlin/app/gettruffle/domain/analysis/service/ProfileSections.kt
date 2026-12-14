package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.Section
import app.gettruffle.domain.announcement.dto.SectionKey

// Splits a body built by the ingestion normalizers ("[label]" lines between blank lines) into standard sections.
// Only labels those normalizers write count as headers, because bodies also contain bracketed lines of their own.
object ProfileSections {
    private val KEYS =
        mapOf(
            "공고 내용" to SectionKey.PURPOSE,
            "사업 개요" to SectionKey.PURPOSE,
            "서비스 목적" to SectionKey.PURPOSE,
            "정책 설명" to SectionKey.PURPOSE,
            "사업 목적" to SectionKey.PURPOSE,
            "행사 내용" to SectionKey.PURPOSE,
            "신청 대상" to SectionKey.TARGET,
            "지원 대상" to SectionKey.TARGET,
            "특정 자격" to SectionKey.TARGET,
            "추가 신청 자격" to SectionKey.TARGET,
            "신청 제외 대상" to SectionKey.EXCLUSION,
            "제외 대상" to SectionKey.EXCLUSION,
            "자격 제한" to SectionKey.EXCLUSION,
            "참여 제한 대상" to SectionKey.EXCLUSION,
            "선정 절차" to SectionKey.SELECTION,
            "선정 기준" to SectionKey.SELECTION,
            "선발 방법" to SectionKey.SELECTION,
            "심사 방법" to SectionKey.SELECTION,
            "지원 내용" to SectionKey.BENEFIT,
            "지원 내역" to SectionKey.BENEFIT,
            "신청 방법" to SectionKey.HOW_TO_APPLY,
            "접수 안내" to SectionKey.HOW_TO_APPLY,
            "신청 기한" to SectionKey.PERIOD,
            "접수 기간" to SectionKey.PERIOD,
            "행사 기간" to SectionKey.PERIOD,
            "제출 서류" to SectionKey.DOCUMENTS,
            "구비 서류" to SectionKey.DOCUMENTS,
        )

    // Labels the normalizers write that have no standard section; they keep their own label under OTHER.
    private val OTHER_LABELS =
        setOf(
            "우대 사항",
            "소관 기관",
            "수행 기관",
            "주관 기관",
            "지원 지역",
            "지역",
            "행사 유형",
            "성적 기준",
            "언어 기준",
            "소득 기준",
            "지역 거주",
            "추천 필요",
            "선발 인원",
            "지원 조건",
            "선정 결과 안내",
            "소득 조건",
            "기타",
        )
    private val HEADER = Regex("""\n\n\[([^\]\n]{1,40})]\n""")

    fun of(body: String): List<Section> {
        val text = "\n\n" + body.trim() + "\n"
        val headers =
            HEADER
                .findAll(
                    text,
                ).filter { it.groupValues[1] in KEYS || it.groupValues[1] in OTHER_LABELS }
                .toList()
        if (headers.isEmpty()) {
            return if (body.isBlank()) {
                emptyList()
            } else {
                listOf(
                    Section(SectionKey.OTHER, "", body.trim()),
                )
            }
        }
        // Text before the first known header is kept rather than dropped, should a normalizer start with a new label.
        val preface = text.substring(0, headers.first().range.first).trim()
        val lead = if (preface.isEmpty()) emptyList() else listOf(Section(SectionKey.OTHER, "", preface))
        return lead +
            headers.mapIndexedNotNull { index, header ->
                val end = headers.getOrNull(index + 1)?.range?.first ?: text.length
                val content = text.substring(header.range.last + 1, end).trim()
                val label = header.groupValues[1]
                content.takeIf { it.isNotEmpty() }?.let { Section(KEYS[label] ?: SectionKey.OTHER, label, it) }
            }
    }
}
