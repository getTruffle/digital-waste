package app.gettruffle.domain.ingestion.service

// Officers' mail addresses and mobile numbers sometimes sit inside public notice text. Extraction never needs them,
// so they are replaced before the text is stored or handed to analysis.
object Contacts {
    const val EMAIL_PLACEHOLDER = "[이메일]"
    const val MOBILE_PLACEHOLDER = "[휴대전화]"

    val EMAIL = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

    // Notices write numbers with hyphens, dots, slashes or a closing parenthesis, often with spaces around them. Bounded
    // on both sides so digits inside URLs, ids and landline numbers are left alone.
    val MOBILE = Regex("""(?<![\dA-Za-z])(?:\+82\s*[-.]?\s*|0)1[016789]\s*[-./)]?\s*\d{3,4}\s*[-./]?\s*\d{4}(?!\d)""")

    fun redact(text: String): String = MOBILE.replace(EMAIL.replace(text, EMAIL_PLACEHOLDER), MOBILE_PLACEHOLDER)
}
