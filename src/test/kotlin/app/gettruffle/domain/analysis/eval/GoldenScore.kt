package app.gettruffle.domain.analysis.eval

import app.gettruffle.domain.analysis.dto.AnalysisOutput
import app.gettruffle.domain.analysis.service.CallOutcome
import app.gettruffle.domain.eligibility.dto.ConditionStatus

enum class GoldenField(
    val label: String,
) {
    AGE("나이"),
    REGION("지역"),
    STAGE("창업 단계"),
    NEW_LOAN("새 대출 여부"),
    APPLICANT_TYPE("신청 주체"),
    HAS_AMOUNT("금액 유무"),
    DEADLINE("마감일"),
}

data class EntryScore(
    val id: String,
    val reviewed: Boolean,
    val failed: String?,
    val correct: Map<GoldenField, Boolean>,
    // A SPECIFIED condition narrower than the answer: the extraction error that turns into a wrong "ineligible".
    val narrowing: List<String>,
    // A limit the answer has but the output calls not mentioned: a wrong "eligible".
    val missedLimits: List<String>,
    val evidenceFailures: Int,
    val summaryFailures: Int,
    val inputTokens: Int,
    val outputTokens: Int,
    // Every field that differs from the answer, with both values, for reviewing answers and outputs side by side.
    val mismatches: List<String> = emptyList(),
)

object GoldenScore {
    private val AMOUNT = Regex("\\d[\\d,.]*\\s*(억|천만|백만|만|천|원)|[일이삼사오육칠팔구십백천]+(억|만)")

    fun score(
        entry: GoldenEntry,
        outcome: CallOutcome,
    ): EntryScore {
        val expected = checkNotNull(entry.expected) { "golden entry ${entry.id} has no answer" }
        val tokens = outcome.response
        return when (outcome) {
            is CallOutcome.Failed -> {
                EntryScore(
                    entry.id,
                    entry.reviewed,
                    "${outcome.reason}: ${outcome.error}",
                    GoldenField.entries.associateWith { false },
                    emptyList(),
                    emptyList(),
                    0,
                    0,
                    tokens?.inputTokens ?: 0,
                    tokens?.outputTokens ?: 0,
                )
            }

            is CallOutcome.Succeeded -> {
                EntryScore(
                    id = entry.id,
                    reviewed = entry.reviewed,
                    failed = null,
                    correct = correct(outcome.output, expected),
                    narrowing = narrowing(outcome.output, expected),
                    missedLimits = missed(outcome.output, expected),
                    evidenceFailures = outcome.flags.evidenceFailures.size,
                    summaryFailures = outcome.flags.summaryFailures.size,
                    inputTokens = outcome.response.inputTokens,
                    outputTokens = outcome.response.outputTokens,
                    mismatches = mismatches(outcome.output, expected, outcome.flags.evidenceFailures),
                )
            }
        }
    }

    fun correct(
        output: AnalysisOutput,
        expected: GoldenExpected,
    ): Map<GoldenField, Boolean> {
        val conditions = output.conditions
        val age = conditions.age
        val region = conditions.region
        val stage = conditions.stage
        return mapOf(
            GoldenField.AGE to
                (
                    age?.status == expected.age.status &&
                        (
                            expected.age.status != ConditionStatus.SPECIFIED ||
                                (age.minAge == expected.age.minAge && age.maxAge == expected.age.maxAge)
                        )
                ),
            GoldenField.REGION to
                (
                    region?.status == expected.region.status &&
                        (
                            expected.region.status != ConditionStatus.SPECIFIED ||
                                region.regions.toSet() == expected.region.regions
                        )
                ),
            GoldenField.STAGE to
                (
                    stage?.status == expected.stage.status &&
                        (
                            expected.stage.status != ConditionStatus.SPECIFIED ||
                                stage.allowed.toSet() == expected.stage.allowed
                        )
                ),
            GoldenField.NEW_LOAN to (output.attributes.newLoan == expected.newLoan),
            GoldenField.APPLICANT_TYPE to (output.attributes.applicantType == expected.applicantType),
            GoldenField.HAS_AMOUNT to (hasAmount(output) == expected.hasAmount),
            GoldenField.DEADLINE to (output.summary.deadline == expected.deadline),
        )
    }

    // A condition the evidence check turned ambiguous is marked, so a reviewer can tell the model's call from the code's.
    fun mismatches(
        output: AnalysisOutput,
        expected: GoldenExpected,
        evidenceFailures: List<String> = emptyList(),
    ): List<String> {
        val correct = correct(output, expected)
        val conditions = output.conditions
        return GoldenField.entries.filter { correct[it] != true }.map { field ->
            val (answer, actual) =
                when (field) {
                    GoldenField.AGE -> {
                        expected.age.describe() to
                            conditions.age?.let { "${it.status.json()} ${it.minAge}~${it.maxAge} 「${it.evidence}」" }
                    }

                    GoldenField.REGION -> {
                        expected.region.describe() to
                            conditions.region?.let {
                                "${it.status.json()} ${it.regions.map { r ->
                                    r.json()
                                }} ${it.basis.json()} 「${it.evidence}」"
                            }
                    }

                    GoldenField.STAGE -> {
                        expected.stage.describe() to
                            conditions.stage?.let {
                                "${it.status.json()} ${it.allowed.map { a ->
                                    a.json()
                                }} 「${it.evidence}」"
                            }
                    }

                    GoldenField.NEW_LOAN -> {
                        expected.newLoan.toString() to output.attributes.newLoan.toString()
                    }

                    GoldenField.APPLICANT_TYPE -> {
                        expected.applicantType.json() to output.attributes.applicantType.json()
                    }

                    GoldenField.HAS_AMOUNT -> {
                        expected.hasAmount.toString() to "${hasAmount(output)} (${output.summary.benefit})"
                    }

                    GoldenField.DEADLINE -> {
                        expected.deadline.toString() to output.summary.deadline.toString()
                    }
                }
            val checked =
                mapOf(
                    GoldenField.AGE to "age",
                    GoldenField.REGION to "region",
                    GoldenField.STAGE to "stage",
                )[field]
            val marker = if (checked != null && checked in evidenceFailures) " (근거 대조로 내림)" else ""
            "${field.label}: 정답 $answer / 출력 $actual$marker"
        }
    }

    private fun GoldenCondition.describe(): String =
        listOfNotNull(
            status.json(),
            minAge?.let { "min $it" },
            maxAge?.let { "max $it" },
            regions.takeIf { it.isNotEmpty() }?.map { it.json() }?.toString(),
            allowed.takeIf { it.isNotEmpty() }?.map { it.json() }?.toString(),
        ).joinToString(" ")

    private fun hasAmount(output: AnalysisOutput) = output.summary.benefit?.let { AMOUNT.containsMatchIn(it) } == true

    fun narrowing(
        output: AnalysisOutput,
        expected: GoldenExpected,
    ): List<String> {
        val found = mutableListOf<String>()
        output.conditions.age?.takeIf { it.status == ConditionStatus.SPECIFIED }?.let { age ->
            val answer = expected.age
            when {
                answer.status != ConditionStatus.SPECIFIED -> {
                    found +=
                        "나이: 정답은 ${answer.status.json()}인데 ${age.minAge}~${age.maxAge}로 지정"
                }

                (age.minAge ?: 0) > (answer.minAge ?: 0) || (age.maxAge ?: NO_LIMIT) < (answer.maxAge ?: NO_LIMIT) -> {
                    found += "나이: ${age.minAge}~${age.maxAge}가 정답 ${answer.minAge}~${answer.maxAge}보다 좁음"
                }
            }
        }
        output.conditions.region?.takeIf { it.status == ConditionStatus.SPECIFIED }?.let { region ->
            val answer = expected.region
            val missing = answer.regions - region.regions.toSet()
            when {
                answer.status != ConditionStatus.SPECIFIED -> {
                    found +=
                        "지역: 정답은 ${answer.status.json()}인데 ${region.regions.map { it.json() }}로 지정"
                }

                missing.isNotEmpty() -> {
                    found += "지역: ${missing.map { it.json() }}가 빠짐"
                }
            }
        }
        output.conditions.stage?.takeIf { it.status == ConditionStatus.SPECIFIED }?.let { stage ->
            val answer = expected.stage
            val missing = answer.allowed - stage.allowed.toSet()
            when {
                answer.status != ConditionStatus.SPECIFIED -> {
                    found +=
                        "창업 단계: 정답은 ${answer.status.json()}인데 ${stage.allowed.map { it.json() }}로 지정"
                }

                missing.isNotEmpty() -> {
                    found += "창업 단계: ${missing.map { it.json() }}가 빠짐"
                }
            }
        }
        return found
    }

    fun missed(
        output: AnalysisOutput,
        expected: GoldenExpected,
    ): List<String> =
        listOfNotNull(
            "나이".takeIf {
                expected.age.status == ConditionStatus.SPECIFIED &&
                    output.conditions.age?.status == ConditionStatus.NOT_MENTIONED
            },
            "지역".takeIf {
                expected.region.status == ConditionStatus.SPECIFIED &&
                    output.conditions.region?.status == ConditionStatus.NOT_MENTIONED
            },
            "창업 단계".takeIf {
                expected.stage.status == ConditionStatus.SPECIFIED &&
                    output.conditions.stage?.status == ConditionStatus.NOT_MENTIONED
            },
        )

    fun report(
        scores: List<EntryScore>,
        promptVersion: String,
        provider: String,
    ): String {
        val reviewed = scores.filter { it.reviewed }

        fun accuracy(
            subset: List<EntryScore>,
            field: GoldenField,
        ) = if (subset.isEmpty()) "-" else "${subset.count { it.correct[field] == true }}/${subset.size}"

        val lines = mutableListOf<String>()
        lines += "# 분석 골든셋 평가 — 프롬프트 $promptVersion / 제공자 $provider"
        lines += ""
        lines += "- 항목 ${scores.size}건 (검토 완료 ${reviewed.size}, 초안 ${scores.size - reviewed.size})"
        lines += "- 호출·파싱 실패 ${scores.count { it.failed != null }}건"
        lines += "- 근거 대조 실패 ${scores.sumOf { it.evidenceFailures }}건, 요약 대조 실패 ${scores.sumOf { it.summaryFailures }}건"
        val succeeded = scores.filter { it.failed == null }
        if (succeeded.isNotEmpty()) {
            lines +=
                "- 평균 토큰: 입력 ${succeeded.sumOf {
                    it.inputTokens
                } / succeeded.size}, 출력 ${succeeded.sumOf { it.outputTokens } / succeeded.size}"
        }
        lines += ""
        lines += "| 필드 | 정확도(검토 완료) | 정확도(전체) |"
        lines += "| --- | --- | --- |"
        GoldenField.entries.forEach { lines += "| ${it.label} | ${accuracy(reviewed, it)} | ${accuracy(scores, it)} |" }
        lines += ""
        lines += "## 잘못된 \"불가\"를 낼 수 있는 좁은 추출 (하나라도 늘면 채택하지 않는다)"
        lines += ""
        val narrowed = scores.filter { it.narrowing.isNotEmpty() }
        if (narrowed.isEmpty()) lines += "없음"
        narrowed.forEach { score ->
            lines +=
                "- ${score.id}${if (score.reviewed) "" else " (초안)"}: ${score.narrowing.joinToString("; ")}"
        }
        lines += ""
        lines += "## 놓친 제한 (잘못된 \"지원 가능\")"
        lines += ""
        val missed = scores.filter { it.missedLimits.isNotEmpty() }
        if (missed.isEmpty()) lines += "없음"
        missed.forEach { score -> lines += "- ${score.id}: ${score.missedLimits.joinToString(", ")}" }
        lines += ""
        lines += "## 실패"
        lines += ""
        val failed = scores.filter { it.failed != null }
        if (failed.isEmpty()) lines += "없음"
        failed.forEach { score -> lines += "- ${score.id}: ${score.failed}" }
        lines += ""
        lines += "## 필드별 불일치 (정답 검토용)"
        lines += ""
        val differing = scores.filter { it.mismatches.isNotEmpty() }
        if (differing.isEmpty()) lines += "없음"
        differing.forEach { score ->
            lines += "- ${score.id}${if (score.reviewed) "" else " (초안)"}"
            score.mismatches.forEach { lines += "  - $it" }
        }
        return lines.joinToString("\n") + "\n"
    }

    private const val NO_LIMIT = 1_000
}
