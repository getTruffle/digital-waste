package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.dto.AnalysisAttributes
import app.gettruffle.domain.analysis.dto.AnalysisOutput
import app.gettruffle.domain.analysis.dto.AnalysisSummary
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.OtherCategory
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.RegionBasis
import app.gettruffle.domain.eligibility.dto.RegionCondition
import app.gettruffle.domain.eligibility.dto.StageCondition
import app.gettruffle.domain.eligibility.dto.StartupStage
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate
import java.time.format.DateTimeParseException

// The output did not match the v1 schema or its ranges. The problem names a field, never output text.
class InvalidAnalysisOutput(
    val problem: String,
) : RuntimeException(problem)

// Reads model output strictly: unknown enum values, out-of-range ages and malformed dates are rejected (and retried)
// rather than guessed. Values of conditions that are not SPECIFIED are dropped. The reply must be in the schema
// version of the prompt that asked for it; version 1 has no attributes, which then read as unknown.
object AnalysisOutputs {
    // A member answer, never a stage an announcement allows.
    private val FOUNDING_STAGES = StartupStage.entries.filter { it != StartupStage.NONE }

    private const val ATTRIBUTES_SINCE = 2
    private const val MAX_AGE = 100
    private const val SUMMARY_CHARS = 200
    private const val DOCUMENTS = 10
    private const val DOCUMENT_CHARS = 100

    // The schema asks for 10; the API cannot enforce it, so a few more are kept and only a runaway list is refused.
    private const val OTHERS = 30
    private const val LABEL_CHARS = 50
    private const val TEXT_CHARS = 300

    // How much of an over-long extra condition the checks read before it is cut to the limits above.
    private const val CHECKED_CHARS = 2_000

    fun parse(
        text: String,
        json: JsonMapper,
        schemaVersion: Int,
    ): AnalysisOutput {
        val root =
            try {
                json.readTree(text)
            } catch (_: JacksonException) {
                throw InvalidAnalysisOutput("json")
            }
        if (!root.isObject) invalid("root")
        val version = root.path("schemaVersion")
        if (!version.canConvertToInt() || !version.isIntegralNumber || version.intValue() != schemaVersion) {
            invalid("schemaVersion")
        }
        val conditions = obj(root, "conditions")
        return AnalysisOutput(
            summary = summary(obj(root, "summary")),
            attributes =
                if (schemaVersion >=
                    ATTRIBUTES_SINCE
                ) {
                    attributes(obj(root, "attributes"))
                } else {
                    AnalysisAttributes.UNKNOWN
                },
            conditions =
                ExtractedConditions(
                    age = age(obj(conditions, "age")),
                    region = region(obj(conditions, "region")),
                    stage = stage(obj(conditions, "stage")),
                    others = others(conditions.path("others")),
                ),
        )
    }

    private fun summary(node: JsonNode) =
        AnalysisSummary(
            target = text(node, "target", SUMMARY_CHARS, "summary.target"),
            benefit = text(node, "benefit", SUMMARY_CHARS, "summary.benefit"),
            deadline = text(node, "deadline", SUMMARY_CHARS, "summary.deadline")?.let { date(it) },
            documents = documents(node.path("documents")),
        )

    private fun attributes(node: JsonNode): AnalysisAttributes {
        val newLoan = node.path("newLoan")
        if (!newLoan.isMissingNode && !newLoan.isNull && !newLoan.isBoolean) invalid("attributes.newLoan")
        val applicable = node.path("applicable")
        if (!applicable.isMissingNode && !applicable.isNull && !applicable.isBoolean) invalid("attributes.applicable")
        return AnalysisAttributes(
            newLoan = if (newLoan.isBoolean) newLoan.booleanValue() else null,
            newLoanEvidence = text(node, "newLoanEvidence", TEXT_CHARS, "attributes.newLoanEvidence"),
            applicantType =
                enum(
                    node.path("applicantType"),
                    ApplicantType.entries,
                    ApplicantType::json,
                    "attributes.applicantType",
                ),
            applicable = if (applicable.isBoolean) applicable.booleanValue() else null,
        )
    }

    private fun age(node: JsonNode): AgeCondition {
        val status = status(node, "age")
        if (status != ConditionStatus.SPECIFIED) return AgeCondition(status, provenance = Provenance.LLM)
        val min = age(node, "minAge")
        val max = age(node, "maxAge")
        // "Specified" with no number says a limit exists without saying which: ambiguous, not a broken answer.
        if (min == null && max == null) return AgeCondition(ConditionStatus.AMBIGUOUS, provenance = Provenance.LLM)
        if (min != null && max != null && min > max) invalid("age.range")
        return AgeCondition(status, min, max, text(node, "evidence", TEXT_CHARS, "age.evidence"), Provenance.LLM)
    }

    private fun region(node: JsonNode): RegionCondition {
        val status = status(node, "region")
        if (status != ConditionStatus.SPECIFIED) return RegionCondition(status, provenance = Provenance.LLM)
        if (emptyList(
                node.path("regions"),
            )
        ) {
            return RegionCondition(ConditionStatus.AMBIGUOUS, provenance = Provenance.LLM)
        }
        val regions = enums(node.path("regions"), Region.entries, Region::json, "region.regions")
        val subRegionOnly = node.path("subRegionOnly")
        if (!subRegionOnly.isMissingNode && !subRegionOnly.isNull &&
            !subRegionOnly.isBoolean
        ) {
            invalid("region.subRegionOnly")
        }
        val basis = node.path("basis").takeUnless { it.isMissingNode || it.isNull }
        return RegionCondition(
            status = status,
            regions = regions,
            subRegionOnly = subRegionOnly.isBoolean && subRegionOnly.booleanValue(),
            basis =
                basis?.let { enum(it, RegionBasis.entries, RegionBasis::json, "region.basis") }
                    ?: RegionBasis.UNSPECIFIED,
            evidence = text(node, "evidence", TEXT_CHARS, "region.evidence"),
            provenance = Provenance.LLM,
        )
    }

    private fun stage(node: JsonNode): StageCondition {
        val status = status(node, "stage")
        if (status != ConditionStatus.SPECIFIED) return StageCondition(status, provenance = Provenance.LLM)
        if (emptyList(
                node.path("allowed"),
            )
        ) {
            return StageCondition(ConditionStatus.AMBIGUOUS, provenance = Provenance.LLM)
        }
        return StageCondition(
            status = status,
            allowed = enums(node.path("allowed"), FOUNDING_STAGES, StartupStage::json, "stage.allowed"),
            evidence = text(node, "evidence", TEXT_CHARS, "stage.evidence"),
            provenance = Provenance.LLM,
        )
    }

    // An item whose text runs over a limit is kept whole here and cut only after the checks (shorten), so a contact
    // across the cut is still seen; the start of a word-for-word quote is still the body's own words, so the condition
    // keeps counting rather than failing the whole analysis.
    private fun others(node: JsonNode): List<OtherCondition> {
        if (!node.isArray || node.size() > OTHERS) invalid("others")
        return node.toList().map { item ->
            if (!item.isObject) invalid("others")
            val label = text(item, "label", CHECKED_CHARS, "others.label", cut = true) ?: invalid("others.label")
            val description =
                text(item, "description", CHECKED_CHARS, "others.description", cut = true)
                    ?: invalid("others.description")
            OtherCondition(
                label = label,
                description = description,
                evidence = text(item, "evidence", CHECKED_CHARS, "others.evidence", cut = true),
                category =
                    item.path("category").takeUnless { it.isMissingNode || it.isNull }?.let {
                        enum(it, OtherCategory.entries, OtherCategory::json, "others.category")
                    },
            )
        }
    }

    // Extra conditions cut to their limits once the evidence and summary checks have read them whole.
    fun shorten(others: List<OtherCondition>): List<OtherCondition> =
        others.map { other ->
            other.copy(
                label = other.label.take(LABEL_CHARS).trim(),
                description = other.description.take(TEXT_CHARS).trim(),
                evidence = other.evidence?.take(TEXT_CHARS)?.trim(),
            )
        }

    private fun status(
        node: JsonNode,
        field: String,
    ) = enum(node.path("status"), ConditionStatus.entries, ConditionStatus::json, "$field.status")

    private fun age(
        node: JsonNode,
        field: String,
    ): Int? {
        val value = node.path(field)
        if (value.isMissingNode || value.isNull) return null
        if (!value.isIntegralNumber || !value.canConvertToInt() || value.intValue() !in 0..MAX_AGE) invalid("age.range")
        return value.intValue()
    }

    private fun emptyList(node: JsonNode) = node.isArray && node.isEmpty

    private fun <T : Enum<T>> enums(
        node: JsonNode,
        entries: List<T>,
        name: (T) -> String,
        field: String,
    ): List<T> {
        if (!node.isArray || node.isEmpty) invalid(field)
        return node
            .toList()
            .map { enum(it, entries, name, field) }
            .distinct()
            .sortedBy { it.ordinal }
    }

    private fun <T : Enum<T>> enum(
        node: JsonNode,
        entries: List<T>,
        name: (T) -> String,
        field: String,
    ): T {
        if (!node.isString) invalid(field)
        return entries.firstOrNull { name(it) == node.asString() } ?: invalid(field)
    }

    // The API cannot hold the model to the list limits, so a list over them is dropped (shown as "check the original")
    // instead of failing the whole analysis over a display field; a list cut short would read as complete.
    private fun documents(node: JsonNode): List<String> {
        val items = if (node.isArray) node.toList() else invalid("summary.documents")
        if (items.any { !it.isString }) invalid("summary.documents")
        val names = items.map { it.asString() }
        if (names.size > DOCUMENTS || names.any { it.length > DOCUMENT_CHARS }) return emptyList()
        return names.map { it.trim() }.filter { it.isNotEmpty() }
    }

    // Text over its limit reads as missing: a summary line becomes "check the original" and a quote no longer backs its
    // condition, which the evidence check then turns ambiguous. Cut keeps the start instead, for a text nobody sees.
    private fun text(
        node: JsonNode,
        field: String,
        maxChars: Int,
        name: String,
        cut: Boolean = false,
    ): String? {
        val value = node.path(field)
        if (value.isMissingNode || value.isNull) return null
        if (!value.isString) invalid(name)
        val raw = value.asString()
        if (raw.length > maxChars && !cut) return null
        return raw.take(maxChars).trim().ifEmpty { null }
    }

    private fun obj(
        node: JsonNode,
        field: String,
    ): JsonNode = node.path(field).takeIf { it.isObject } ?: invalid(field)

    private fun date(raw: String): LocalDate =
        try {
            LocalDate.parse(raw)
        } catch (_: DateTimeParseException) {
            invalid("summary.deadline")
        }

    private fun invalid(problem: String): Nothing = throw InvalidAnalysisOutput(problem)
}
