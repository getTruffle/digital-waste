package app.gettruffle.global.legal

data class Notices(
    val unofficial: String,
    val aiDisclaimer: String,
)

object LegalNotices {
    const val UNOFFICIAL = "Truffle은 정부 공식 서비스가 아닙니다."
    const val AI_DISCLAIMER = "AI 요약과 자격 판정은 참고용이며, 신청 전 반드시 원문 공고를 확인하세요."

    const val AI_SUMMARY = "원문을 바탕으로 AI가 정리한 참고용 요약입니다. 원문이 아니며 틀리거나 빠진 내용이 있을 수 있으니, 신청 전 반드시 원문 공고를 확인하세요."

    val ANNOUNCEMENT = Notices(UNOFFICIAL, AI_DISCLAIMER)
}
