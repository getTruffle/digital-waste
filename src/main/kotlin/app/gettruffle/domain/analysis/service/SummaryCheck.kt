package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.dto.AnalysisSummary
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.domain.eligibility.dto.Region
import java.time.LocalDate

data class SummaryResult(
    val summary: AnalysisSummary,
    val failures: List<String>,
)

data class OthersResult(
    val others: List<OtherCondition>,
    val failures: List<String>,
)

// The summary is the model's own wording, so a line is kept only when what it states can be traced to the body:
// every figure as a whole token (a compound amount is one token, and a larger number never stands in for a smaller
// one), amounts in Korean numerals, "free / full / exempt" claims and province names as written. A line naming a
// contact person or number is dropped, and so is a benefit line of a loan that does not say so. The document list is
// kept whole or not at all, so a partial list never looks complete. A dropped line reads as "check the original".
object SummaryCheck {
    private val IGNORED = Regex("[\\s,]")
    private val FIGURE =
        Regex(
            "(?<![\\d.])\\d+(?:\\.\\d+)?" +
                "(?:억(?:\\d+(?:천만|백만|만|천))?|천만|백만|만|천|원|%|퍼센트|개월|개사|개|명|팀|곳|건|년|일|주|시간|세|회|배|학점|달러)?" +
                "(?![\\d.])",
        )
    private val KOREAN_AMOUNT = Regex("[일이삼사오육칠팔구십백천]+(?:억|만)")
    private val CLAIM = Regex("무상|무료|전액|면제|상환의무없|갚지않")

    // An address, a contact word or a person's title, read on the compacted line. Only title words that name a role or an
    // act pass; anything that may stand by a name does not.
    private val CONTACT =
        Regex(
            "@|\\[이메일]|\\[휴대전화]|☎|☏|내선|전화번호|(?<![A-Za-z])(?i:tel|fax)(?![A-Za-z])|" +
                "담당자|주무관|연락처|문의|팀장(?!포함)|대리(?!인|점|신청|수령|접수|출석|참석|운전)",
        )

    // A phone number, read on the line as written (spaces and commas kept, so "8590, 8591" stays two numbers and a
    // list item's number before it does not hide one): an area or mobile code with dashes, dots, a bracket or spaces
    // between the parts, or a representative 15xx, 16xx or 18xx number. A unit after the digits, joined or spaced (a
    // birth-year range, an amount range, a head count, 10.000.000 won), means it is not a number to call; a word that
    // merely starts with such a letter (a city hall name) does not. A dot or comma right before the code counts as a
    // label ("T.") unless a digit stands before it (an amount like 1.050.500.000).
    private const val NOT_A_UNIT = "(?![\\d만억원년명개건호]|\\s+(?:만\\s*원|억|원(?![가-힣])|년생|명|개|건|호))"
    private const val NOT_IN_A_NUMBER = "(?<!\\d)(?<!\\d[.,])"
    private val PHONE =
        Regex(
            "${NOT_IN_A_NUMBER}0\\d{1,3}\\s*[-.)]\\s*\\d{3,4}\\s*[-.\\s]\\s*\\d{3,4}$NOT_A_UNIT|" +
                "${NOT_IN_A_NUMBER}1[568]\\d{2}\\s*[-.\\s]\\s*\\d{4}$NOT_A_UNIT",
        )
    private val RUN_TOGETHER = Regex("(?<!\\d)0\\d{8,10}$NOT_A_UNIT")
    private val WHITESPACE = Regex("\\s+")

    // Unicode and full-width dashes read as a plain one.
    private val DASHES = Regex("[\u2010-\u2015\u2212\uFF0D]")

    private val LOAN_WORD = Regex("융자|대출")

    fun apply(
        summary: AnalysisSummary,
        newLoan: Boolean?,
        source: String,
    ): SummaryResult {
        val text = compact(source)
        val failures = mutableListOf<String>()
        val traced = tracer(source)

        fun line(
            value: String?,
            name: String,
            extra: (String) -> Boolean = { true },
        ): String? {
            if (value == null) return null
            if (traced(value) && extra(value)) return value
            failures += name
            return null
        }

        val target = line(summary.target, "target")
        // A loan must not read as a grant: the benefit line has to say it is a loan.
        val benefit = line(summary.benefit, "benefit") { newLoan != true || LOAN_WORD.containsMatchIn(it) }
        // A deadline counts only when the body itself states that day; the source's period fields are not the body.
        val deadline = summary.deadline?.takeIf { dated(source, it) }
        if (summary.deadline != null && deadline == null) failures += "deadline"
        val documentsTraced =
            summary.documents.all { document ->
                compact(document).let { it.isNotEmpty() && it in text && !contact(document) }
            }
        if (!documentsTraced) failures += "documents"
        return SummaryResult(
            summary.copy(
                target = target,
                benefit = benefit,
                deadline = deadline,
                documents = if (documentsTraced) summary.documents else emptyList(),
            ),
            failures,
        )
    }

    // Other conditions keep their place even when the wording fails, so the "additional checks" count never shrinks
    // and an eligible badge never looks cleaner than the announcement: a failed description falls back to the verified
    // quote (or a pointer to the original), a failed label to a neutral one.
    fun others(
        others: List<OtherCondition>,
        source: String,
    ): OthersResult {
        val traced = tracer(source)
        val failures = mutableListOf<String>()
        val checked =
            others.mapIndexed { index, other ->
                val label =
                    if (traced(other.label)) {
                        other.label
                    } else {
                        NEUTRAL_LABEL.also {
                            failures +=
                                "others[$index].label"
                        }
                    }
                val description =
                    if (traced(other.description)) {
                        other.description
                    } else {
                        failures += "others[$index].description"
                        other.evidence ?: SEE_ORIGINAL
                    }
                other.copy(label = label, description = description)
            }
        return OthersResult(checked, failures)
    }

    // For stored conditions checked before the contact rules last widened: only a contact goes, nothing else changes,
    // so a recheck never rewrites wording that was already verified.
    fun withoutContacts(others: List<OtherCondition>): List<OtherCondition> =
        others.map { other ->
            val evidence = other.evidence?.takeUnless(::contact)
            other.copy(
                label = if (contact(other.label)) NEUTRAL_LABEL else other.label,
                description = if (contact(other.description)) evidence ?: SEE_ORIGINAL else other.description,
                evidence = evidence,
            )
        }

    // Month and day with a dot, slash, dash or the Korean month word between them, as notices write dates.
    private fun dated(
        source: String,
        date: LocalDate,
    ): Boolean =
        Regex(
            "(?<!\\d)0?${date.monthValue}\\s*(?:\\.|월|/|-)\\s*0?${date.dayOfMonth}(?![\\d억만천원%])",
        ).containsMatchIn(source)

    // A contact person, phone number or address; such text is not shown even when it is quoted word for word.
    fun mentionsContact(line: String): Boolean = contact(line)

    // Digits run together are read with only the spaces gone: commas separate a list ("01, 02, 03"), not a number.
    private fun contact(line: String): Boolean {
        val dashed = DASHES.replace(line, "-")
        return CONTACT.containsMatchIn(compact(line)) || PHONE.containsMatchIn(dashed) ||
            RUN_TOGETHER.containsMatchIn(WHITESPACE.replace(dashed, ""))
    }

    private fun tracer(source: String): (String) -> Boolean {
        val text = compact(source)
        val figures = FIGURE.findAll(text).map { it.value }.toSet()
        return { line ->
            val compactLine = compact(line)
            !contact(line) &&
                FIGURE.findAll(compactLine).all { it.value in figures } &&
                KOREAN_AMOUNT.findAll(compactLine).all { it.value in text } &&
                CLAIM.findAll(compactLine).all { it.value in text } &&
                Region.entries.filter { it.mentionedIn(line) }.all { it.mentionedIn(source) }
        }
    }

    private fun compact(text: String) = IGNORED.replace(text, "")

    private const val NEUTRAL_LABEL = "기타 조건"
    private const val SEE_ORIGINAL = "공고 원문에서 조건을 확인하세요"
}
