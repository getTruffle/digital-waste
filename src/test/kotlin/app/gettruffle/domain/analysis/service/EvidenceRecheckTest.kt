package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.OtherCategory
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.support.ANALYSIS_BODY
import app.gettruffle.support.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EvidenceRecheckTest : IntegrationTest() {
    @Autowired
    private lateinit var recheck: EvidenceRecheck

    private val preferredAge =
        ExtractedConditions(
            age =
                AgeCondition(
                    ConditionStatus.SPECIFIED,
                    maxAge = 29,
                    evidence = "만 29세 이하 청년",
                    provenance = Provenance.LLM,
                ),
        )

    @Test
    fun `옛 근거 대조로 검사한 저장분은 모델 호출 없이 새 규칙으로 다시 검사하고 한 번만 한다`() {
        val id = createAnnouncement(bodyText = "$ANALYSIS_BODY\n\n※ 우대: 만 29세 이하 청년")
        val analysis = insert(id, flags = """{"truncated":false,"evidenceFailures":["others[0]"]}""")

        assertEquals(1, recheck.run())

        val row = row(analysis)
        assertTrue("\"status\": \"ambiguous\"" in row["conditions"].toString())
        assertTrue("\"evidenceFailures\": [\"others[0]\", \"age\"]" in row["flags"].toString())
        assertTrue("\"evidenceCheckVersion\": ${EvidenceCheck.VERSION}" in row["flags"].toString())
        assertEquals(0, recheck.run())
        assertEquals(0, fakeModel.requests().size)
    }

    @Test
    fun `예전 검사가 근거만 지워 남긴 추가 조건은 다시 검사해도 지우지 않는다`() {
        val id = createAnnouncement(bodyText = "$ANALYSIS_BODY\n\n※ 우대: 만 29세 이하 청년")
        val kept = preferredAge.copy(others = listOf(OtherCondition("소득", "소득 확인 서류 필요", null, OtherCategory.INCOME)))
        val analysis = insert(id, flags = """{"truncated":false}""", conditions = kept)

        assertEquals(1, recheck.run())

        val row = row(analysis)
        assertTrue("소득 확인 서류 필요" in row["conditions"].toString())
        assertTrue("others[" !in row["flags"].toString())
    }

    @Test
    fun `다시 검사할 때 저장된 추가 조건과 요약 줄의 연락처만 지운다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        val withContact =
            ExtractedConditions(
                others = listOf(OtherCondition("소득", "소득 확인 서류 필요", "소득 확인(☎ 1588-1234)", OtherCategory.INCOME)),
            )
        val analysis =
            insert(
                id,
                flags = """{"truncated":false}""",
                conditions = withContact,
                summary = """{"target":"청년","benefit":"문의 02-123-4567","documents":["신청서","담당자 연락처"]}""",
            )

        assertEquals(1, recheck.run())

        val row = row(analysis)
        assertTrue("소득 확인 서류 필요" in row["conditions"].toString())
        assertTrue("1588" !in row["conditions"].toString())
        assertTrue("\"target\": \"청년\"" in row["summary"].toString())
        assertTrue("\"benefit\": null" in row["summary"].toString())
        assertTrue("\"documents\": []" in row["summary"].toString())
    }

    @Test
    fun `버전 2로 검사한 분석도 다시 검사해 대출 근거의 연락처를 지운다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        val analysis =
            insert(
                id,
                flags = """{"truncated":false,"evidenceCheckVersion":2}""",
                summary = """{"target":"청년","newLoan":true,"newLoanEvidence":"융자 지원(문의 02-123-4567)"}""",
            )

        assertEquals(1, recheck.run())

        val row = row(analysis)
        assertTrue("\"newLoanEvidence\": null" in row["summary"].toString())
        assertTrue("\"newLoan\": true" in row["summary"].toString())
    }

    @Test
    fun `지금 버전으로 검사한 분석과 바뀌기 전 내용의 분석은 건드리지 않는다`() {
        val current = createAnnouncement(bodyText = "$ANALYSIS_BODY\n\n※ 우대: 만 29세 이하 청년")
        val checked =
            insert(current, flags = """{"truncated":false,"evidenceCheckVersion":${EvidenceCheck.VERSION}}""")
        val changed = createAnnouncement(bodyText = "$ANALYSIS_BODY\n\n※ 우대: 만 29세 이하 청년")
        val outdated = insert(changed, flags = """{"truncated":false}""", contentHash = "f".repeat(64))

        // The older text's row is only marked (no contact in it); the current one was already checked.
        assertEquals(1, recheck.run())

        listOf(
            checked,
            outdated,
        ).forEach { assertTrue("\"status\": \"specified\"" in row(it)["conditions"].toString()) }
        assertEquals(0, recheck.run())
    }

    @Test
    fun `바뀌기 전 내용의 분석은 다시 검사하지 못해도 연락처는 지운다`() {
        val changed = createAnnouncement(bodyText = ANALYSIS_BODY)
        val withContact =
            preferredAge.copy(
                age = preferredAge.age?.copy(evidence = "만 29세 이하 청년(문의 02-123-4567)"),
                others = listOf(OtherCondition("소득", "소득 확인(☎ 1588-1234)", null, OtherCategory.INCOME)),
            )
        val outdated =
            insert(
                changed,
                flags = """{"truncated":false}""",
                contentHash = "f".repeat(64),
                conditions = withContact,
                summary = """{"target":"청년","benefit":"문의 02-123-4567","documents":[]}""",
            )

        assertEquals(1, recheck.run())

        val row = row(outdated)
        assertTrue("\"status\": \"ambiguous\"" in row["conditions"].toString())
        assertTrue("02-123" !in row["conditions"].toString())
        assertTrue("1588" !in row["conditions"].toString())
        assertTrue("\"benefit\": null" in row["summary"].toString())
    }

    private fun insert(
        announcementId: UUID,
        flags: String,
        contentHash: String? = null,
        conditions: ExtractedConditions = preferredAge,
        summary: String = """{"target":"청년"}""",
    ): UUID {
        val id = UUID.randomUUID()
        val at = clock.instant().atOffset(ZoneOffset.UTC)
        jdbc.update(
            """
            insert into announcement_analysis (
                id, announcement_id, content_hash, prompt_version, status, attempts, summary, conditions, flags, model,
                completed_at, created_at, updated_at
            )
            select ?, a.id, coalesce(?, a.content_hash), 'v8', 'SUCCEEDED', 1, cast(? as jsonb),
                cast(? as jsonb), cast(? as jsonb), 'test-model', ?, ?, ?
            from announcement a where a.id = ?
            """.trimIndent(),
            id,
            contentHash,
            summary,
            json.writeValueAsString(conditions),
            flags,
            at,
            at,
            at,
            announcementId,
        )
        return id
    }

    private fun row(id: UUID): Map<String, Any?> =
        jdbc.queryForMap(
            "select summary::text as summary, conditions::text as conditions, flags::text as flags " +
                "from announcement_analysis where id = ?",
            id,
        )
}
