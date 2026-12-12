package app.gettruffle.domain.ingestion.service

import org.springframework.web.util.HtmlUtils

object PlainText {
    private val BLOCK_ENDS = Regex("""(?i)<br\s*/?>|</(p|div|li|tr|h[1-6])\s*>""")
    private val TAGS = Regex("""<[a-zA-Z/!][^>]*>""")
    private val SPACES = Regex("""[ \t 　]+""")
    private val BLANK_LINES = Regex("""\n{3,}""")

    // Tags are stripped again after unescaping because some feeds escape their markup ("&lt;p&gt;").
    fun of(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val unescaped = HtmlUtils.htmlUnescape(TAGS.replace(BLOCK_ENDS.replace(raw, "\n"), ""))
        val text = TAGS.replace(BLOCK_ENDS.replace(unescaped, "\n"), "")
        return text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .joinToString("\n") { SPACES.replace(it, " ").trim() }
            .replace(BLANK_LINES, "\n\n")
            .trim()
    }

    fun orNull(raw: String?): String? = of(raw).ifEmpty { null }
}
