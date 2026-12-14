package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.dto.AnalysisOutput
import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.OtherCategory
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.StartupStage

data class EvidenceResult(
    val output: AnalysisOutput,
    val failures: List<String>,
)

// A SPECIFIED condition stands only on evidence found word for word (whitespace aside) in the body the model saw,
// long enough to mean something and carrying the values it supports: the age numbers, every province it names, the
// business-age boundary. Evidence that reads as a preference rather than a limit does not count either. Otherwise
// the condition becomes AMBIGUOUS with its values dropped. Other conditions and a "new loan" call without evidence go.
object EvidenceCheck {
    // Stored with each analysis; analyses checked by an older version are checked again (EvidenceRecheck).
    // 2 (2026-12-14): a preference word just before the quote, province names inside other words, contact words.
    // 3 (2026-12-15): a loan quote that names a contact is not kept, and a real one keeps the loan call without it.
    const val VERSION = 3

    private val WHITESPACE = Regex("\\s+")
    private const val MIN_CHARS = 5

    // A preference, extra points or a conditional route is not a limit; the words are read just before (a "preferred:" note) and
    // just past the quote too.
    private val PREFERENCE = Regex("우대|가점|가산|우선|조건부")
    private const val TRAILING_CHARS = 30

    // Words that open an exception or a second way in. Next to a limit they mean the range may be wider than the
    // quote says, which the model is told to call ambiguous and sometimes does not. Read just before and after too,
    // since a quote can stop short of "(... until 59)" or start after "the applicant or their guardian".
    private const val LEADING_CHARS = 30
    private val EXCEPTION = Regex("예외|연장|다만|단\\s*[,:]|불구하고")

    // Another person's address, a school, or a planned move can stand in for the applicant's own residence.
    private val SECOND_WAY = Regex("보호자|부모|친권자|배우자|가족|세대원|직계|재학|졸업|이전\\s*예정|설립\\s*예정|전입\\s*예정|이전\\s*[·/]\\s*설립")

    // Pre-founding applicants may be included even when the quote does not say "pre-founding" outright: planned or
    // hoped-for founding with or without a particle, "(planned)", "prospective", or no business registration yet.
    private val PRE_FOUNDING_WORDS =
        Regex(
            "예비|예정자|미창업|신규\\s*창업|창업\\s*[을를]?\\s*(?:예정|희망|준비)|창업\\s*\\(\\s*예정\\s*\\)|" +
                "사업자\\s*미등록|사업자\\s*등록\\s*(?:\\([^)]*\\))?\\s*[을를이]?\\s*(?:하지\\s*않|안\\s*한|없)",
        )

    private const val FOUNDED_WORDS = "(?:스타트업|기업|임직원|재직|기창업|재창업|폐업|소상공인|사업자)"

    // A pre-founding-only answer is too narrow when founded applicants are listed with it, before or after
    // ("and small business owners", "small business owners and pre-founders").
    private val FOUNDED_GROUP =
        Regex(
            "(?:및|또는|이나|·|,|/)\\s*(?:[가-힣A-Za-z]+\\s*){0,2}?$FOUNDED_WORDS|$FOUNDED_WORDS\\s*(?:및|또는|이나|·|,|/)",
        )

    // Anyone at all ("members of the public interested in founding and pre-founders") is open to founded applicants too.
    private val OPEN_AUDIENCE = Regex("일반인|누구나|(?<![가-힣])(?:시민|주민)(?!\\s*등록)|관심\\s*(?:이\\s*)?있는")

    // A line elsewhere that names the same province can open a second way the quoted line does not show: a purpose
    // line quoted while the target line reads "students there, or residents there".
    private val ELSEWHERE_WAY = Regex("재학|재직|보호자|친권자|배우자|부\\s*/?\\s*모")

    // An age that only one of several people must meet, or that another test can replace, is not the applicant's limit.
    private val AGE_SECOND_WAY = Regex("공동\\s*대표|중\\s*1\\s*인|1\\s*인\\s*이상|최대\\s*주주|이거나")
    private val AGE_NUMBER = Regex("(?<!\\d)(\\d{1,3})\\s*세")

    // One or two digits only, so four-digit calendar years are not read as business ages.
    private val YEAR_COUNT = Regex("(?<![\\d.'’‘])(\\d{1,2})\\s*년")
    private const val UNDER = "미만"
    private const val OVER = "초과"

    // Business-age bounds per stage. A closed range ("within 3 years") is pinned by the upper bound of its highest
    // stage; an open one ("1 year or more", reaching the last stage) by the lower bound of its lowest founded stage.
    private val UPPER_BOUND =
        mapOf(
            StartupStage.UNDER_1_YEAR to 1,
            StartupStage.YEARS_1_TO_3 to 3,
            StartupStage.YEARS_3_TO_7 to 7,
        )
    private val LOWER_BOUND =
        mapOf(
            StartupStage.YEARS_1_TO_3 to 1,
            StartupStage.YEARS_3_TO_7 to 3,
            StartupStage.OVER_7_YEARS to 7,
        )

    fun apply(
        output: AnalysisOutput,
        source: String,
    ): EvidenceResult {
        val text = normalize(source)
        val failures = mutableListOf<String>()

        // A quote naming a contact person or number is never shown, so it cannot back a condition either.
        fun found(evidence: String?) =
            evidence != null &&
                !SummaryCheck.mentionsContact(evidence) &&
                normalize(evidence).let { it.length >= MIN_CHARS && it in text }

        // Where the quote sits in the raw body, so line breaks around it are known.
        fun located(evidence: String?): MatchResult? {
            val words = normalize(evidence.orEmpty()).split(' ').filter { it.isNotEmpty() }
            return Regex(words.joinToString("\\s+") { Regex.escape(it) }).find(source)
        }

        // The words before a located quote on its own line.
        fun before(match: MatchResult): String =
            source
                .substring(
                    maxOf(0, match.range.first - LEADING_CHARS),
                    match.range.first,
                ).substringAfterLast('\n')

        fun lead(evidence: String?): String = located(evidence)?.let(::before).orEmpty()

        // Found, and not a preference: the quote, the words before it on its line and the words right after it carry
        // none of the preference words.
        fun limit(evidence: String?): Boolean {
            if (!found(evidence)) return false
            val quote = normalize(evidence.orEmpty())
            val start = text.indexOf(quote)
            val around = text.substring(start, minOf(text.length, start + quote.length + TRAILING_CHARS))
            return !PREFERENCE.containsMatchIn(around) && !PREFERENCE.containsMatchIn(lead(evidence))
        }

        // The quote with the words just before it on the same line (lead) and just after it (trail, where a "※ but ..."
        // note on the next line still counts), found in the raw body so line breaks are known.
        fun context(evidence: String?): Pair<String, String> {
            val quote = normalize(evidence.orEmpty())
            val match = located(evidence) ?: return quote to quote
            val before = before(match)
            val after =
                source.substring(
                    match.range.last + 1,
                    minOf(
                        source.length,
                        match.range.last + 1 + TRAILING_CHARS,
                    ),
                )
            return normalize(before + match.value) to normalize(before + match.value + after)
        }

        fun window(evidence: String?): String = context(evidence).second

        val conditions = output.conditions
        val age =
            conditions.age?.let {
                val evidence = it.evidence.orEmpty()
                val around = window(it.evidence)
                val wider =
                    EXCEPTION.containsMatchIn(around) ||
                        AGE_SECOND_WAY.containsMatchIn(around) ||
                        AGE_NUMBER.findAll(around).any { m -> !inAgeRange(it, m, around) }
                val backed =
                    limit(it.evidence) && !wider &&
                        listOfNotNull(it.minAge, it.maxAge).all { n -> ageNumber(evidence, n) }
                if (it.status != ConditionStatus.SPECIFIED || backed) {
                    it
                } else {
                    failures += "age"
                    it.copy(status = ConditionStatus.AMBIGUOUS, minAge = null, maxAge = null, evidence = null)
                }
            }
        val region =
            conditions.region?.let {
                val evidence = it.evidence.orEmpty()
                val named = Region.entries.filter { region -> region.mentionedIn(evidence) }.toSet()
                // Every listed province is named, no named province is left out, and nothing opens a second way,
                // whether next to the quote or on another line about the same province.
                val around = window(it.evidence)
                val elsewhere =
                    source.lines().any { line ->
                        it.regions.any { region -> region.mentionedIn(line) } && ELSEWHERE_WAY.containsMatchIn(line)
                    }
                val wider = SECOND_WAY.containsMatchIn(around) || EXCEPTION.containsMatchIn(around) || elsewhere
                val backed = limit(it.evidence) && named == it.regions.toSet() && !wider
                if (it.status != ConditionStatus.SPECIFIED || backed) {
                    it
                } else {
                    failures += "region"
                    it.copy(
                        status = ConditionStatus.AMBIGUOUS,
                        regions = emptyList(),
                        subRegionOnly = false,
                        evidence = null,
                    )
                }
            }
        val stage =
            conditions.stage?.let {
                val evidence = it.evidence.orEmpty()
                val (sentence, around) = context(it.evidence)
                // Only the quote's own line: the next line may use "pre-" for something else (a firm planning a switch).
                val preFoundingMissed =
                    PRE_FOUNDING_WORDS.containsMatchIn(sentence) && StartupStage.PRE_FOUNDING !in it.allowed
                val founded = it.allowed.filter { stage -> stage != StartupStage.PRE_FOUNDING }
                val boundary =
                    if (StartupStage.OVER_7_YEARS in founded) {
                        founded.minByOrNull { stage -> stage.ordinal }?.let { stage -> LOWER_BOUND[stage] }
                    } else {
                        founded.mapNotNull { stage -> UPPER_BOUND[stage] }.maxOrNull()
                    }
                // A closed range ("within 7 years") with a larger business age nearby ("10 years for deep tech") is wider.
                val closed = StartupStage.OVER_7_YEARS !in founded && boundary != null
                val longer =
                    closed && YEAR_COUNT.findAll(around).any { m -> m.groupValues[1].toInt() > checkNotNull(boundary) }
                // Pre-founding alone has no business age to pin, so any founded group or business age nearby widens it.
                val preFoundingOnly = it.allowed == listOf(StartupStage.PRE_FOUNDING)
                val foundedToo =
                    preFoundingOnly &&
                        (
                            FOUNDED_GROUP.containsMatchIn(around) || YEAR_COUNT.containsMatchIn(around) ||
                                OPEN_AUDIENCE.containsMatchIn(around)
                        )
                val wider = EXCEPTION.containsMatchIn(around) || longer || foundedToo
                val backed =
                    limit(it.evidence) && !preFoundingMissed && !wider &&
                        (boundary == null || number(evidence, boundary))
                if (it.status != ConditionStatus.SPECIFIED || backed) {
                    it
                } else {
                    failures += "stage"
                    it.copy(status = ConditionStatus.AMBIGUOUS, allowed = emptyList(), evidence = null)
                }
            }
        // A real quote that names a contact keeps its condition (it still counts) but loses the quote. Failures name the
        // position in the model's list.
        val others =
            conditions.others.withIndex().mapNotNull { (index, other) ->
                val quoted =
                    other.evidence != null && normalize(other.evidence).let { it.length >= MIN_CHARS && it in text }
                when {
                    !quoted -> {
                        failures += "others[$index]"
                        null
                    }

                    SummaryCheck.mentionsContact(other.evidence.orEmpty()) -> {
                        failures += "others[$index].evidence"
                        other.copy(evidence = null)
                    }

                    else -> {
                        other
                    }
                }
            }

        // A loan shown without its mark is worse than a missing quote, so a real quote that names a contact keeps the
        // loan call and only loses the quote. The quote is stored whatever the call, so a contact never stays in it.
        fun inBody(evidence: String?) =
            evidence != null && normalize(evidence).let { it.length >= MIN_CHARS && it in text }
        val attributes =
            output.attributes.let {
                val contact = it.newLoanEvidence?.let(SummaryCheck::mentionsContact) == true
                when {
                    it.newLoan == true && !inBody(it.newLoanEvidence) -> {
                        failures += "newLoan"
                        it.copy(newLoan = null, newLoanEvidence = null)
                    }

                    contact -> {
                        it.copy(newLoanEvidence = null)
                    }

                    else -> {
                        it
                    }
                }
            }
        // A dropped condition of no core kind (documents, a plan) is marked, so it does not hold the verdict at a check.
        // The model's kind is unverified, so its words must not name a core kind either.
        conditions.others.forEachIndexed { index, other ->
            val minor =
                other.resolvedCategory() == OtherCategory.OTHER &&
                    OtherCategory.of(other.label, other.description) == OtherCategory.OTHER
            if ("others[$index]" in failures && minor) {
                failures += "others[$index].$MINOR"
            }
        }
        return EvidenceResult(
            output.copy(attributes = attributes, conditions = ExtractedConditions(age, region, stage, others)),
            failures,
        )
    }

    // "Under 40" is written as maxAge 39 and "over 18" as minAge 19, so the neighbouring number counts with that word.
    private fun ageNumber(
        evidence: String,
        value: Int,
    ) = number(evidence, value) ||
        (UNDER in evidence && number(evidence, value + 1)) ||
        (OVER in evidence && number(evidence, value - 1))

    private fun number(
        evidence: String,
        value: Int,
    ) = Regex("(?<!\\d)$value(?!\\d)").containsMatchIn(evidence)

    // An age near the quote must sit inside the extracted range, allowing the neighbour that "under" or "over" implies.
    private fun inAgeRange(
        condition: AgeCondition,
        match: MatchResult,
        around: String,
    ): Boolean {
        val value = match.groupValues[1].toInt()
        val low = condition.minAge ?: 0
        val high = condition.maxAge ?: Int.MAX_VALUE
        return value in low..high ||
            (UNDER in around && condition.maxAge != null && value == condition.maxAge + 1) ||
            (OVER in around && condition.minAge != null && value == condition.minAge - 1)
    }

    private fun normalize(text: String) = WHITESPACE.replace(text, " ").trim()

    // Suffix on a dropped extra condition's mark when it was of no core kind (AnalysisConditions reads it).
    const val MINOR = "minor"
}
