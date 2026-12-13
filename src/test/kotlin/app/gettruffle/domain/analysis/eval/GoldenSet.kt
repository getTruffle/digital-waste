package app.gettruffle.domain.analysis.eval

import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.StartupStage
import app.gettruffle.support.TEST_JSON
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.JsonNode
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.util.UUID

data class GoldenCondition(
    val status: ConditionStatus,
    val minAge: Int? = null,
    val maxAge: Int? = null,
    val regions: Set<Region> = emptySet(),
    val allowed: Set<StartupStage> = emptySet(),
)

data class GoldenExpected(
    val age: GoldenCondition,
    val region: GoldenCondition,
    val stage: GoldenCondition,
    val newLoan: Boolean?,
    val applicantType: ApplicantType,
    val hasAmount: Boolean,
    val deadline: LocalDate?,
    val notes: String,
)

// One announcement with the answer a person gave. Drafts (labeledBy "draft", reviewed false) are scored apart, so a
// version is never judged on answers nobody has checked.
data class GoldenEntry(
    val id: String,
    val why: String,
    val reviewed: Boolean,
    val labeledBy: String?,
    val input: ProfileInput,
    val expected: GoldenExpected?,
)

object GoldenSet {
    val DIRECTORY: Path = Path.of("src/test/resources/golden/analysis")
    private val MAP = object : TypeReference<Map<String, Any?>>() {}

    fun load(): List<GoldenEntry> =
        Files.list(DIRECTORY).use { files ->
            files
                .filter { it.toString().endsWith(".json") }
                .sorted()
                .map { parse(it) }
                .toList()
        }

    fun parse(file: Path): GoldenEntry {
        val root = TEST_JSON.readTree(Files.readString(file))
        val input = root.path("input")
        val id = root.path("id").asString()
        require(file.fileName.toString() == "$id.json") { "golden file name does not match its id: $file" }
        return GoldenEntry(
            id = id,
            why = root.path("why").asString(),
            reviewed = root.path("reviewed").booleanValue(),
            labeledBy = root.path("labeledBy").takeIf { it.isString }?.asString(),
            input =
                ProfileInput(
                    id = UUID.nameUUIDFromBytes(id.toByteArray()),
                    source = Source.valueOf(input.path("source").asString()),
                    title = input.path("title").asString(),
                    organization = text(input, "organization"),
                    category = text(input, "category"),
                    applyStartDate = text(input, "applyStartDate")?.let(LocalDate::parse),
                    applyEndDate = text(input, "applyEndDate")?.let(LocalDate::parse),
                    rolling = input.path("rolling").booleanValue(),
                    bodyText = input.path("bodyText").asString(),
                    sourceHints = TEST_JSON.convertValue(input.path("sourceHints"), MAP),
                    contentHash = "0".repeat(64),
                ),
            expected = root.path("expected").takeIf { it.isObject }?.let { expected(it) },
        )
    }

    private fun expected(node: JsonNode) =
        GoldenExpected(
            age = condition(node.path("age")),
            region = condition(node.path("region")),
            stage = condition(node.path("stage")),
            newLoan = node.path("newLoan").takeIf { it.isBoolean }?.booleanValue(),
            applicantType = enum(node.path("applicantType"), ApplicantType.entries, ApplicantType::json),
            hasAmount = node.path("hasAmount").booleanValue(),
            deadline = text(node, "deadline")?.let(LocalDate::parse),
            notes = text(node, "notes").orEmpty(),
        )

    private fun condition(node: JsonNode) =
        GoldenCondition(
            status = enum(node.path("status"), ConditionStatus.entries, ConditionStatus::json),
            minAge = node.path("minAge").takeIf { it.isIntegralNumber }?.intValue(),
            maxAge = node.path("maxAge").takeIf { it.isIntegralNumber }?.intValue(),
            regions =
                node
                    .path("regions")
                    .toList()
                    .map { enum(it, Region.entries, Region::json) }
                    .toSet(),
            allowed =
                node
                    .path("allowed")
                    .toList()
                    .map { enum(it, StartupStage.entries, StartupStage::json) }
                    .toSet(),
        )

    private fun <T : Enum<T>> enum(
        node: JsonNode,
        entries: List<T>,
        name: (T) -> String,
    ): T = entries.firstOrNull { name(it) == node.asString() } ?: error("unknown golden value: ${node.asString()}")

    private fun text(
        node: JsonNode,
        field: String,
    ): String? =
        node
            .path(field)
            .takeIf { it.isString }
            ?.asString()
            ?.ifEmpty { null }
}
