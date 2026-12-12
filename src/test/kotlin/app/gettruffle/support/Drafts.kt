package app.gettruffle.support

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import java.time.LocalDate

fun draft(
    externalId: String = "179986",
    source: Source = Source.K_STARTUP,
    title: String = "2027년 예비창업패키지 예비창업자 모집",
    organization: String? = "창업진흥원",
    category: String? = "사업화",
    applyStartDate: LocalDate? = LocalDate.parse("2026-12-01"),
    applyEndDate: LocalDate? = LocalDate.parse("2026-12-31"),
    rolling: Boolean = false,
    bodyText: String = "[공고 내용]\n예비창업자를 모집합니다.",
    sourceHints: Map<String, Any?> = mapOf("schemaVersion" to 1, "supt_regin" to "전국"),
    rawPayload: String = """{"id":"$externalId"}""",
) = AnnouncementDraft(
    source = source,
    externalId = externalId,
    title = title,
    organization = organization,
    category = category,
    applyStartDate = applyStartDate,
    applyEndDate = applyEndDate,
    rolling = rolling,
    originalUrl = source.originalUrl(externalId),
    bodyText = bodyText,
    sourceHints = sourceHints,
    rawPayload = rawPayload,
)
