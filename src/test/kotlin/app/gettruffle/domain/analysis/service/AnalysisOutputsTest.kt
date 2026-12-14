package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.client.ModelRequest
import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.analysis.dto.AnalysisAttributes
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.OtherCategory
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.StartupStage
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import org.springframework.core.io.ClassPathResource
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AnalysisOutputsTest {
    @Test
    fun `정상 출력에서 요약·공고 성격·조건을 읽고 모두 AI 추출로 표시한다`() {
        val output = AnalysisOutputs.parse(fixture("llm/valid.json"), TEST_JSON, 2)

        assertEquals("공고일 기준 만 39세 이하 예비창업자", output.summary.target)
        assertEquals(LocalDate.parse("2026-12-31"), output.summary.deadline)
        assertEquals(listOf("사업계획서", "신분증 사본"), output.summary.documents)
        assertEquals(
            AnalysisAttributes(newLoan = false, newLoanEvidence = null, ApplicantType.INDIVIDUAL),
            output.attributes,
        )
        val age = checkNotNull(output.conditions.age)
        assertEquals(ConditionStatus.SPECIFIED, age.status)
        assertEquals(39, age.maxAge)
        assertEquals(Provenance.LLM, age.provenance)
        assertEquals(ConditionStatus.NOT_MENTIONED, output.conditions.region?.status)
        assertEquals(listOf(StartupStage.PRE_FOUNDING), output.conditions.stage?.allowed)
        assertEquals(
            "소득",
            output.conditions.others
                .single()
                .label,
        )
    }

    @Test
    fun `제출 서류가 개수나 길이 제한을 넘으면 서류만 비우고 나머지 분석은 살린다`() {
        val valid = fixture("llm/valid.json")
        // The fixture already lists two documents; each case swaps the first one for several.
        val many = (1..10).joinToString(", ") { "\"서류 $it\"" }
        val long = "\"" + "가".repeat(101) + "\""

        listOf(
            valid.replace("\"사업계획서\"", many),
            valid.replace("\"신분증 사본\"", long),
        ).forEach { text ->
            val output = AnalysisOutputs.parse(text, TEST_JSON, 2)

            assertEquals(emptyList(), output.summary.documents)
            assertEquals(39, output.conditions.age?.maxAge)
        }
        val nine = (1..9).joinToString(", ") { "\"서류 $it\"" }
        assertEquals(
            10,
            AnalysisOutputs
                .parse(valid.replace("\"사업계획서\"", nine), TEST_JSON, 2)
                .summary.documents.size,
        )
    }

    @Test
    fun `추가 조건이 10개를 넘거나 글이 제한보다 길어도 분석 전체를 버리지 않는다`() {
        val tree = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        val long = "가".repeat(320)
        (tree.path("summary") as ObjectNode).put("target", "나".repeat(250))
        (tree.path("conditions").path("age") as ObjectNode).put("evidence", long)
        val others = tree.path("conditions").withArray("others")
        val first = others[0] as ObjectNode
        repeat(11) { others.add(first.deepCopy()) }
        (others[1] as ObjectNode).put("evidence", long)
        (others[2] as ObjectNode).put("description", long)

        val output = AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2)

        assertNull(output.summary.target)
        assertNull(output.conditions.age?.evidence)
        assertEquals(12, output.conditions.others.size)
        assertEquals("기준 중위소득 150% 초과 가구", output.conditions.others[0].evidence)
        // Kept whole for the checks and cut only after them, so the condition keeps counting.
        assertEquals(
            320,
            output.conditions.others[1]
                .evidence
                ?.length,
        )
        val shortened = AnalysisOutputs.shorten(output.conditions.others)
        assertEquals(300, shortened[1].evidence?.length)
        assertEquals("기준 중위소득 150% 초과 가구", shortened[2].evidence)
        assertEquals(300, shortened[2].description.length)

        repeat(19) { others.add(first.deepCopy()) }
        assertEquals(
            "others",
            assertFailsWith<InvalidAnalysisOutput> { AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2) }.problem,
        )
    }

    @Test
    fun `v1 출력도 읽고 공고 성격은 모름으로 둔다`() {
        val output = AnalysisOutputs.parse(fixture("llm/valid-v1.json"), TEST_JSON, 1)

        assertEquals(AnalysisAttributes.UNKNOWN, output.attributes)
        assertEquals(39, output.conditions.age?.maxAge)
    }

    @Test
    fun `깨진 JSON, 다른 스키마 버전, 모르는 값, 뒤집힌 나이, 잘못된 날짜는 받지 않는다`() {
        val valid = fixture("llm/valid.json")
        val cases =
            mapOf(
                fixture("llm/broken.json") to "json",
                fixture("llm/valid-v1.json") to "schemaVersion",
                fixture("llm/unknown-enum.json") to "region.regions",
                fixture("llm/range-error.json") to "age.range",
                valid.replace("\"2026-12-31\"", "\"2026-13-40\"") to "summary.deadline",
                valid.replace("\"maxAge\": 39", "\"maxAge\": 140") to "age.range",
                valid.replace("\"maxAge\": 39", "\"maxAge\": 99999999999") to "age.range",
                valid.replace("\"not_mentioned\"", "\"NOT_MENTIONED\"") to "region.status",
                valid.replace("\"individual\"", "\"person\"") to "attributes.applicantType",
                valid.replace("\"newLoan\": false", "\"newLoan\": \"no\"") to "attributes.newLoan",
                valid.replace("\"신분증 사본\"", "3") to "summary.documents",
            )

        cases.forEach { (text, problem) ->
            assertEquals(
                problem,
                assertFailsWith<InvalidAnalysisOutput> { AnalysisOutputs.parse(text, TEST_JSON, 2) }.problem,
            )
        }
    }

    @Test
    fun `지정이 아닌 조건에 붙은 값은 버린다`() {
        val tree = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        (tree.path("conditions").path("age") as ObjectNode).put("status", "ambiguous")

        val age = checkNotNull(AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2).conditions.age)

        assertEquals(ConditionStatus.AMBIGUOUS, age.status)
        assertNull(age.maxAge)
        assertNull(age.evidence)
    }

    @Test
    fun `스텁 모델은 요청한 스키마 버전으로 답하고 모든 조건이 모호하다`() {
        listOf(1, 2).forEach { version ->
            val request = ModelRequest("", "", schema("v$version"), 100)

            val output = AnalysisOutputs.parse(StubLanguageModel().complete(request).text, TEST_JSON, version)

            assertEquals(ConditionStatus.AMBIGUOUS, output.conditions.age?.status)
            assertEquals(ConditionStatus.AMBIGUOUS, output.conditions.region?.status)
            assertEquals(ConditionStatus.AMBIGUOUS, output.conditions.stage?.status)
            assertEquals(AnalysisAttributes.UNKNOWN, output.attributes)
            assertNull(output.summary.target)
        }
    }

    @Test
    fun `프롬프트 스키마의 지역·창업 단계·신청 주체 값은 어휘와 같다`() {
        listOf("v1", "v2").forEach { version ->
            val conditions =
                TEST_JSON
                    .readTree(
                        schema(version),
                    ).path("properties")
                    .path("conditions")
                    .path("properties")

            assertEquals(
                Region.entries.map {
                    it.json()
                },
                enumOf(
                    conditions
                        .path("region")
                        .path("properties")
                        .path("regions")
                        .path("items"),
                ),
            )
            // "No plan to found" is a member answer, never a stage an announcement allows.
            assertEquals(
                StartupStage.entries.filter { it != StartupStage.NONE }.map {
                    it.json()
                },
                enumOf(
                    conditions
                        .path("stage")
                        .path("properties")
                        .path("allowed")
                        .path("items"),
                ),
            )
        }
        val attributes =
            TEST_JSON
                .readTree(schema("v2"))
                .path("properties")
                .path("attributes")
                .path("properties")
        assertEquals(ApplicantType.entries.map { it.json() }, enumOf(attributes.path("applicantType")))
    }

    private fun schema(version: String) =
        ClassPathResource("prompts/analysis/$version.schema.json").getContentAsString(Charsets.UTF_8)

    private fun enumOf(node: tools.jackson.databind.JsonNode) = node.path("enum").toList().map { it.asString() }

    @Test
    fun `지정이라 하고 값을 비운 나이·지역·창업 단계는 분석 전체를 버리지 않고 모호함으로 읽는다`() {
        val valid = fixture("llm/valid.json")
        val tree = TEST_JSON.readTree(valid) as ObjectNode
        val conditions = tree.path("conditions") as ObjectNode
        (conditions.path("age") as ObjectNode).put("status", "specified").putNull("minAge").putNull("maxAge")
        (conditions.path("region") as ObjectNode).put("status", "specified").putArray("regions")
        (conditions.path("stage") as ObjectNode).put("status", "specified").putArray("allowed")

        val output = AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2)

        assertEquals(ConditionStatus.AMBIGUOUS, output.conditions.age?.status)
        assertEquals(ConditionStatus.AMBIGUOUS, output.conditions.region?.status)
        assertEquals(ConditionStatus.AMBIGUOUS, output.conditions.stage?.status)
        assertEquals("공고일 기준 만 39세 이하 예비창업자", output.summary.target)
    }

    @Test
    fun `v8 출력은 신청 대상 여부와 추가 조건 종류를 읽고 이전 출력에는 없어도 된다`() {
        val tree = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        (tree.path("attributes") as ObjectNode).put("applicable", false)
        val others = (tree.path("conditions") as ObjectNode).putArray("others")
        others
            .addObject()
            .put(
                "label",
                "군 복무",
            ).put("description", "군 복무 중인 병")
            .put("evidence", "만 39세 이하")
            .put("category", "military")

        val output = AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2)

        assertEquals(false, output.attributes.applicable)
        assertEquals(
            OtherCategory.MILITARY,
            output.conditions.others
                .single()
                .category,
        )
        val old = AnalysisOutputs.parse(fixture("llm/valid.json"), TEST_JSON, 2)
        assertEquals(null, old.attributes.applicable)
    }
}
