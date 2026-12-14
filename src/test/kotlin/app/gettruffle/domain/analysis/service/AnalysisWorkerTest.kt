package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.client.LanguageModelException
import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.dto.AnalysisRun
import app.gettruffle.domain.announcement.service.AnnouncementOriginals
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.global.mail.AdminMail
import app.gettruffle.support.ANALYSIS_BODY
import app.gettruffle.support.FakeLanguageModel
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.io.ClassPathResource
import tools.jackson.databind.node.ObjectNode
import java.sql.Timestamp
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnalysisWorkerTest : IntegrationTest() {
    @Autowired
    private lateinit var worker: AnalysisWorker

    @Autowired
    private lateinit var queue: AnalysisQueue

    @Autowired
    private lateinit var conditions: AnalysisConditions

    @Autowired
    private lateinit var usage: AnalysisUsageLedger

    @Autowired
    private lateinit var originals: AnnouncementOriginals

    @Autowired
    private lateinit var call: AnalysisCall

    @Autowired
    private lateinit var properties: AnalysisProperties

    @Autowired
    private lateinit var adminMail: AdminMail

    @Test
    fun `공고를 분석해 요약·조건·모델·토큰을 저장하고 같은 내용은 다시 분석하지 않는다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)

        assertEquals(AnalysisRun(1, 1, 1, 0, 0, false), worker.runOnce())
        assertEquals(AnalysisRun(0, 0, 0, 0, 0, false), worker.runOnce())

        val row = analysis(id)
        assertEquals("SUCCEEDED", row["status"])
        assertEquals(properties.promptVersion, row["prompt_version"])
        assertEquals(FakeLanguageModel.MODEL, row["model"])
        assertEquals(1200, row["input_tokens"])
        assertEquals(300, row["output_tokens"])
        assertEquals(1, row["attempts"])
        assertTrue("\"target\": \"공고일 기준 만 39세 이하 예비창업자\"" in row["summary"].toString())
        assertTrue("\"applicantType\": \"individual\"" in row["summary"].toString())
        assertTrue("\"schemaVersion\": 2" in row["summary"].toString())
        assertTrue("\"maxAge\": 39" in row["conditions"].toString())
        assertTrue("\"provenance\": \"llm\"" in row["conditions"].toString())
        assertTrue("\"evidenceFailures\": []" in row["flags"].toString())
        assertTrue("\"summaryFailures\": []" in row["flags"].toString())
        assertEquals(1, fakeModel.requests().size)
        assertEquals(1, usage.today()?.calls)
        assertEquals(1500, usage.today()?.let { it.inputTokens + it.outputTokens })
    }

    @Test
    fun `모델에 보내는 입력은 공고 공개 필드로 만든 글과 활성 프롬프트뿐이다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)

        worker.runOnce()

        val request = fakeModel.requests().single()
        val expected = AnalysisInputs.build(originals.find(listOf(id)).single(), properties.maxInputChars, json).text
        assertEquals(expected, request.input)
        assertEquals(
            ClassPathResource("prompts/analysis/${properties.promptVersion}.md").getContentAsString(Charsets.UTF_8),
            request.system,
        )
        assertEquals(
            ClassPathResource(
                "prompts/analysis/${properties.promptVersion}.schema.json",
            ).getContentAsString(Charsets.UTF_8),
            request.outputSchema,
        )
    }

    @Test
    fun `분석이 본 신청 대상 여부는 저장되어 판정 입력으로 다시 읽힌다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        val output = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        (output.path("attributes") as ObjectNode).put("applicable", false)
        fakeModel.responder = { FakeLanguageModel.respond(output.toString()) }

        worker.runOnce()

        val stored =
            jdbc.queryForObject(
                "select summary ->> 'applicable' from announcement_analysis where announcement_id = ?",
                String::class.java,
                id,
            )
        assertEquals("false", stored)
        assertEquals(false, conditions.current(listOf(id)).getValue(id).applicable)
        assertEquals(false, conditions.current(listOf(id)).getValue(id).othersDropped)
    }

    @Test
    fun `바뀐 내용이 활성 버전이 아닌 행으로만 대기 중이면 옛 분석을 쓰지 않는다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        val oldHash = "f".repeat(64)
        insertAnalysis(id, oldHash, properties.promptVersion, "SUCCEEDED")
        insertAnalysis(id, currentHash(id), "v-retired", "PENDING")

        assertTrue(conditions.current(listOf(id)).isEmpty())

        insertAnalysis(id, currentHash(id), properties.promptVersion, "PENDING")
        assertEquals(oldHash, conditions.current(listOf(id)).getValue(id).contentHash)
    }

    @Test
    fun `같은 내용의 분석이 여러 버전이면 활성 프롬프트 버전을 먼저 쓴다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        insertAnalysis(id, currentHash(id), properties.promptVersion, "SUCCEEDED", applicable = true)
        clock.advance(Duration.ofHours(1))
        insertAnalysis(id, currentHash(id), "v-newer", "SUCCEEDED", applicable = false)

        assertEquals(true, conditions.current(listOf(id)).getValue(id).applicable)
    }

    @Test
    fun `긴 추가 조건은 자르기 전에 연락처를 검사해 잘린 번호 조각이 남지 않는다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        val tree = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        val other = tree.path("conditions").withArray("others")[0] as ObjectNode
        other.put("description", "가".repeat(295) + " 02-123-4567")
        fakeModel.responder = { FakeLanguageModel.respond(tree.toString()) }

        worker.runOnce()

        val stored = analysis(id)["conditions"].toString()
        assertEquals("SUCCEEDED", analysis(id)["status"])
        assertTrue("02-12" !in stored)
        assertTrue("가".repeat(295) !in stored)
    }

    @Test
    fun `원문에 없는 근거는 모호함으로 바꾸고 flags에 남긴다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { FakeLanguageModel.respond(fixture("llm/invented-evidence.json")) }

        worker.runOnce()

        val row = analysis(id)
        assertEquals("SUCCEEDED", row["status"])
        assertTrue("\"evidenceFailures\": [\"age\", \"region\", \"others[0]\"]" in row["flags"].toString())
        assertTrue("\"maxAge\": 45" !in row["conditions"].toString())
        // The dropped extra condition reaches the verdict as one the member must check.
        assertTrue(conditions.current(listOf(id)).getValue(id).othersDropped)

        // One of no core kind (a document) does not.
        val minorId = createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = {
            FakeLanguageModel.respond(
                fixture("llm/invented-evidence.json")
                    .replace("\"재직\"", "\"제출 서류\"")
                    .replace("중소기업 재직자", "사업계획서 제출"),
            )
        }
        worker.runOnce()
        assertFalse(conditions.current(listOf(minorId)).getValue(minorId).othersDropped)
    }

    @Test
    fun `깨진 출력은 두 배씩 늦춰 다시 시도하고 세 번째 실패에서 FAILED로 둔다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { FakeLanguageModel.respond(fixture("llm/broken.json")) }

        assertEquals(AnalysisRun(1, 1, 0, 1, 0, false), worker.runOnce())
        assertEquals("PENDING", analysis(id)["status"])
        assertEquals(0, worker.runOnce().claimed)

        clock.advance(Duration.ofMinutes(1))
        assertEquals(1, worker.runOnce().retried)
        clock.advance(Duration.ofMinutes(1))
        assertEquals(0, worker.runOnce().claimed)
        clock.advance(Duration.ofMinutes(1))
        assertEquals(1, worker.runOnce().failed)

        val row = analysis(id)
        assertEquals("FAILED", row["status"])
        assertEquals("INVALID_OUTPUT", row["failure_reason"])
        assertEquals("json", row["last_error"])
        assertEquals(3, row["attempts"])
        assertEquals(3, usage.today()?.calls)
        clock.advance(Duration.ofHours(1))
        assertEquals(0, worker.runOnce().claimed)
    }

    @Test
    fun `끝까지 답하지 않은 응답은 다시 시도하되 쓴 토큰은 일일 상한에 센다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = {
            FakeLanguageModel.respond(fixture("llm/valid.json")).copy(finished = false, stopReason = "max_tokens")
        }

        worker.runOnce()

        val row = analysis(id)
        assertEquals("PENDING", row["status"])
        assertEquals("INVALID_OUTPUT", row["failure_reason"])
        assertEquals(1200, usage.today()?.inputTokens)
        assertEquals(300, usage.today()?.outputTokens)
    }

    @Test
    fun `모델 호출이 실패하면 우리가 만든 오류 문구(상태 코드)만 남기고 다시 시도한다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { throw LanguageModelException("upstream 529") }

        worker.runOnce()

        val row = analysis(id)
        assertEquals("PENDING", row["status"])
        assertEquals("MODEL_ERROR", row["failure_reason"])
        assertEquals("upstream 529", row["last_error"])
        assertNull(row["model"])
    }

    @Test
    fun `제공자가 바쁘면 시도 횟수를 되돌려 대기열에 두고 잠시 점유하지 않는다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { throw LanguageModelException("Claude answered 429", busy = true) }

        worker.runOnce()

        val row = analysis(id)
        assertEquals("PENDING", row["status"])
        assertEquals(0, row["attempts"])
        assertEquals("MODEL_BUSY", row["failure_reason"])
        fakeModel.reset()
        assertEquals(0, worker.runOnce().claimed)
        assertEquals(0, fakeModel.requests().size)

        clock.advance(Duration.ofMinutes(2))
        assertEquals(1, worker.runOnce().succeeded)
        assertEquals("SUCCEEDED", analysis(id)["status"])
    }

    @Test
    fun `키·결제 오류면 시도 횟수를 쓰지 않고 10분 쉬며 한 건으로만 확인하고 관리자에게 바로 한 번, 복구도 알린다`() {
        val id = createAnnouncement(applyEndDate = TODAY.plusDays(1), bodyText = ANALYSIS_BODY)
        repeat(2) { createAnnouncement(bodyText = ANALYSIS_BODY) }
        fakeModel.responder = { throw LanguageModelException("Claude answered 401", unavailable = true) }
        val watched = workerWith(properties)

        assertEquals(3, watched.runOnce().claimed)

        val row = analysis(id)
        assertEquals("PENDING", row["status"])
        assertEquals(0, row["attempts"])
        assertEquals("MODEL_UNAVAILABLE", row["failure_reason"])
        val alert = mailer.sentTo(OPS).single()
        assertEquals("[Truffle 운영] 분석 모델을 쓸 수 없음", alert.subject)
        assertTrue("오류: Claude answered 401" in alert.text)
        clock.advance(Duration.ofMinutes(5))
        assertEquals(0, watched.runOnce().claimed)

        clock.advance(Duration.ofMinutes(6))
        assertEquals(1, watched.runOnce().claimed)
        assertEquals(0, analysis(id)["attempts"])
        assertEquals(1, mailer.sentTo(OPS).size)

        fakeModel.reset()
        clock.advance(Duration.ofMinutes(11))
        assertEquals(AnalysisRun(0, 1, 1, 0, 0, false), watched.runOnce())
        assertEquals("[Truffle 운영] 분석 호출 복구", mailer.sentTo(OPS).last().subject)
        assertEquals(2, mailer.sentTo(OPS).size)
        assertEquals(2, watched.runOnce().succeeded)
    }

    @Test
    fun `바쁨 알림 뒤에 키 오류가 나면 쓸 수 없음도 따로 알린다`() {
        createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { throw LanguageModelException("Claude answered 429", busy = true) }
        val watched = workerWith(properties)
        repeat(17) {
            watched.runOnce()
            clock.advance(Duration.ofMinutes(2))
        }
        assertEquals(listOf("[Truffle 운영] 분석 호출이 30분 넘게 막힘"), mailer.sentTo(OPS).map { it.subject })

        fakeModel.responder = { throw LanguageModelException("Claude answered 401", unavailable = true) }
        watched.runOnce()

        assertEquals("[Truffle 운영] 분석 모델을 쓸 수 없음", mailer.sentTo(OPS).last().subject)
        assertEquals(2, mailer.sentTo(OPS).size)
    }

    @Test
    fun `바쁨 응답이 30분 넘게 이어지면 한 번만 알린다`() {
        createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { throw LanguageModelException("Claude answered 429", busy = true) }
        val watched = workerWith(properties)

        repeat(15) {
            watched.runOnce()
            clock.advance(Duration.ofMinutes(2))
        }
        assertTrue(mailer.sentTo(OPS).isEmpty())

        watched.runOnce()
        watched.runOnce()
        clock.advance(Duration.ofMinutes(2))
        watched.runOnce()

        val alert = mailer.sentTo(OPS).single()
        assertEquals("[Truffle 운영] 분석 호출이 30분 넘게 막힘", alert.subject)
        assertTrue("오류: Claude answered 429" in alert.text)
    }

    @Test
    fun `한 실행의 호출이 모두 서버 오류·연결 실패면 장애로 보고 시도 횟수를 되돌리며 공고를 돌아가며 한 건씩 확인한다`() {
        val first = createAnnouncement(applyEndDate = TODAY.plusDays(1), bodyText = ANALYSIS_BODY)
        val second = createAnnouncement(applyEndDate = TODAY.plusDays(2), bodyText = ANALYSIS_BODY)
        fakeModel.responder = { throw LanguageModelException("Claude answered 502", transient = true) }
        val watched = workerWith(properties)

        assertEquals(AnalysisRun(2, 2, 0, 2, 0, false), watched.runOnce())
        listOf(first, second).forEach { id ->
            assertEquals("PENDING", analysis(id)["status"])
            assertEquals(0, analysis(id)["attempts"])
        }
        assertEquals(0, watched.runOnce().claimed)

        // Hours of outage cost no attempts, and each probe is one call.
        repeat(12) {
            clock.advance(Duration.ofMinutes(11))
            assertEquals(1, watched.runOnce().claimed)
        }
        listOf(first, second).forEach { id -> assertEquals(0, analysis(id)["attempts"]) }
        assertEquals("[Truffle 운영] 분석 호출이 30분 넘게 막힘", mailer.sentTo(OPS).single().subject)

        fakeModel.reset()
        clock.advance(Duration.ofMinutes(11))
        assertEquals(1, watched.runOnce().succeeded)
        assertEquals("[Truffle 운영] 분석 호출 복구", mailer.sentTo(OPS).last().subject)
        clock.advance(Duration.ofMinutes(11))
        watched.runOnce()
        listOf(first, second).forEach { id -> assertEquals("SUCCEEDED", analysis(id)["status"]) }
    }

    @Test
    fun `바쁨으로 시작한 장애가 서버 오류로 바뀌어도 한 건씩 확인하며 장애로 보고 시도 횟수를 아낀다`() {
        val ids =
            (1..3).map {
                createAnnouncement(
                    applyEndDate = TODAY.plusDays(it.toLong()),
                    bodyText = ANALYSIS_BODY,
                )
            }
        val watched = workerWith(properties)
        fakeModel.responder = { throw LanguageModelException("answered 529", busy = true) }
        watched.runOnce()
        fakeModel.responder = { throw LanguageModelException("answered 500", transient = true) }

        // An hour of one-call probes, each a server error.
        repeat(40) {
            clock.advance(Duration.ofSeconds(90))
            watched.runOnce()
        }

        // Only the first probe, before a second announcement had failed, spent an attempt.
        assertEquals(1, ids.sumOf { analysis(it)["attempts"] as Int })
        ids.forEach { assertEquals("PENDING", analysis(it)["status"]) }
        assertTrue(mailer.sentTo(OPS).any { "30분 넘게 막힘" in it.subject })
    }

    @Test
    fun `늘 서버 오류가 나는 공고 하나만 남으면 장애로 보지 않고 시도 횟수를 써 끝낸다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { throw LanguageModelException("Claude answered 500", transient = true) }
        val watched = workerWith(properties)

        repeat(properties.maxAttempts) {
            watched.runOnce()
            clock.advance(Duration.ofMinutes(10))
        }

        assertEquals("FAILED", analysis(id)["status"])
        assertEquals("MODEL_ERROR", analysis(id)["failure_reason"])
        assertTrue(mailer.sentTo(OPS).none { "막힘" in it.subject })
    }

    @Test
    fun `바쁨 응답과 서버 오류만 섞인 실행은 장애로 보고 서버 오류 공고의 시도 횟수를 되돌린다`() {
        val busy = createAnnouncement(bodyText = "$ANALYSIS_BODY\n바쁜 공고")
        val failing = listOf(createAnnouncement(bodyText = ANALYSIS_BODY), createAnnouncement(bodyText = ANALYSIS_BODY))
        fakeModel.responder = { request ->
            if ("바쁜 공고" in request.input) throw LanguageModelException("Claude answered 529", busy = true)
            throw LanguageModelException("Claude answered 500", transient = true)
        }

        workerWith(properties).runOnce()

        assertEquals("MODEL_BUSY", analysis(busy)["failure_reason"])
        failing.forEach { id ->
            assertEquals(0, analysis(id)["attempts"])
            assertEquals("MODEL_OUTAGE", analysis(id)["failure_reason"])
        }
    }

    @Test
    fun `다른 호출이 답을 받으면 서버 오류는 그 공고의 실패로 시도 횟수를 쓴다`() {
        val failing = createAnnouncement(bodyText = "$ANALYSIS_BODY\n늘 실패하는 공고")
        val fine = createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { request ->
            if ("늘 실패하는 공고" in request.input) {
                throw LanguageModelException("Claude answered 500", transient = true)
            }
            FakeLanguageModel.respond(fixture("llm/valid.json"))
        }

        assertEquals(AnalysisRun(2, 2, 1, 1, 0, false), worker.runOnce())

        assertEquals("SUCCEEDED", analysis(fine)["status"])
        assertEquals(1, analysis(failing)["attempts"])
        assertEquals("MODEL_ERROR", analysis(failing)["failure_reason"])
    }

    @Test
    fun `몇 시간 떨어진 두 번의 바쁨 응답은 30분 넘게 막힌 것으로 알리지 않는다`() {
        createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { throw LanguageModelException("Claude answered 429", busy = true) }
        val watched = workerWith(properties)

        watched.runOnce()
        clock.advance(Duration.ofHours(3))
        watched.runOnce()

        assertTrue(mailer.sentTo(OPS).isEmpty())
    }

    @Test
    fun `바쁨·쓸 수 없음 응답은 일일 호출 수에 넣지 않고 서버 오류는 넣는다`() {
        createAnnouncement(bodyText = ANALYSIS_BODY)
        val watched = workerWith(properties)
        fakeModel.responder = { throw LanguageModelException("Claude answered 529", busy = true) }
        watched.runOnce()
        clock.advance(Duration.ofMinutes(2))
        fakeModel.responder = { throw LanguageModelException("Claude answered 401", unavailable = true) }
        watched.runOnce()

        assertEquals(0, usage.today()?.calls)

        clock.advance(Duration.ofMinutes(11))
        fakeModel.responder = { throw LanguageModelException("Claude answered 500") }
        watched.runOnce()
        assertEquals(1, usage.today()?.calls)
    }

    @Test
    fun `모델 호출 오류로 시도 횟수를 다 쓴 실패는 관리자에게 한 시간에 한 번 알린다`() {
        val first = createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { throw LanguageModelException("Claude answered 500") }
        val watched = workerWith(properties)

        repeat(properties.maxAttempts) {
            watched.runOnce()
            clock.advance(Duration.ofMinutes(10))
        }

        assertEquals("FAILED", analysis(first)["status"])
        val alert = mailer.sentTo(OPS).single()
        assertEquals("[Truffle 운영] 분석 실패: 모델 호출 오류", alert.subject)
        assertTrue("1건이 모델 호출 오류로" in alert.text)
        assertTrue("오류: Claude answered 500" in alert.text)

        val second = createAnnouncement(bodyText = ANALYSIS_BODY)
        repeat(properties.maxAttempts) {
            watched.runOnce()
            clock.advance(Duration.ofMinutes(5))
        }
        assertEquals("FAILED", analysis(second)["status"])
        assertEquals(1, mailer.sentTo(OPS).size)

        // The held-back failure is counted in the next alert.
        clock.advance(Duration.ofHours(1))
        val third = createAnnouncement(bodyText = ANALYSIS_BODY)
        repeat(properties.maxAttempts) {
            watched.runOnce()
            clock.advance(Duration.ofMinutes(10))
        }
        assertEquals("FAILED", analysis(third)["status"])
        assertTrue("2건이 모델 호출 오류로" in mailer.sentTo(OPS).last().text)
    }

    @Test
    fun `lease가 지난 실행은 다시 점유하고 마지막 시도였으면 FAILED로 끝낸다`() {
        val resumed = createAnnouncement(bodyText = ANALYSIS_BODY)
        val exhausted = createAnnouncement(bodyText = ANALYSIS_BODY)
        queue.enqueue(properties.promptVersion)
        markRunning(resumed, attempts = 1)
        markRunning(exhausted, attempts = properties.maxAttempts)

        val run = worker.runOnce()

        assertEquals(1, run.succeeded)
        assertEquals("SUCCEEDED", analysis(resumed)["status"])
        assertEquals(2, analysis(resumed)["attempts"])
        assertEquals("FAILED", analysis(exhausted)["status"])
        assertEquals("LEASE_EXPIRED", analysis(exhausted)["failure_reason"])
    }

    @Test
    fun `내용이 바뀌거나 프롬프트 버전이 오르면 새 행을 분석하고 이전 결과는 남긴다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        worker.runOnce()

        jdbc.update("update announcement set content_hash = ? where id = ?", "1".repeat(64), id)
        assertEquals(AnalysisRun(1, 1, 1, 0, 0, false), worker.runOnce())

        val raised = workerWith(properties.copy(promptVersion = "v99"))
        assertEquals(AnalysisRun(1, 1, 1, 0, 0, false), raised.runOnce())

        val rows =
            jdbc.queryForList(
                "select content_hash, prompt_version, status from announcement_analysis where announcement_id = ?",
                id,
            )
        assertEquals(3, rows.size)
        assertTrue(rows.all { it["status"] == "SUCCEEDED" })
        assertEquals(setOf(properties.promptVersion, "v99"), rows.map { it["prompt_version"] }.toSet())
    }

    @Test
    fun `마감된 공고는 분석하지 않고 마감이 가까운 공고부터 분석한다`() {
        createAnnouncement(applyEndDate = TODAY.minusDays(1), bodyText = ANALYSIS_BODY)
        val closedBySource = createAnnouncement(applyEndDate = null, rolling = true, bodyText = ANALYSIS_BODY)
        jdbc.update("update announcement set closed_on = ? where id = ?", TODAY, closedBySource)
        val later = createAnnouncement(applyEndDate = TODAY.plusDays(30), bodyText = ANALYSIS_BODY)
        val sooner = createAnnouncement(applyEndDate = TODAY.plusDays(3), bodyText = ANALYSIS_BODY)
        val rolling = createAnnouncement(applyEndDate = null, rolling = true, bodyText = ANALYSIS_BODY)
        val oneAtATime = workerWith(properties.copy(concurrency = 1))

        assertEquals(3, oneAtATime.runOnce().enqueued)
        assertEquals("SUCCEEDED", analysis(sooner)["status"])
        assertEquals("PENDING", analysis(later)["status"])
        oneAtATime.runOnce()
        assertEquals("SUCCEEDED", analysis(later)["status"])
        assertEquals("PENDING", analysis(rolling)["status"])
        assertEquals(3, count("select count(*) from announcement_analysis"))
    }

    @Test
    fun `하루 호출 상한에 닿으면 멈추고 관리자에게 하루 한 번 알린 뒤 다음 날 이어 간다`() {
        val first = createAnnouncement(applyEndDate = TODAY.plusDays(3), bodyText = ANALYSIS_BODY)
        val second = createAnnouncement(applyEndDate = TODAY.plusDays(5), bodyText = ANALYSIS_BODY)
        val capped = workerWith(properties.copy(dailyCalls = 1))

        assertEquals(1, capped.runOnce().succeeded)
        assertTrue(capped.runOnce().limited)
        assertTrue(capped.runOnce().limited)

        val alert = mailer.sentTo("ops@gettruffle.app").single()
        assertEquals("[Truffle 운영] 분석 일일 상한 도달", alert.subject)
        assertTrue("호출: 1 / 1" in alert.text)
        assertEquals("SUCCEEDED", analysis(first)["status"])
        assertEquals("PENDING", analysis(second)["status"])

        clock.advance(Duration.ofDays(1))
        assertEquals(1, capped.runOnce().succeeded)
        assertEquals("SUCCEEDED", analysis(second)["status"])
    }

    @Test
    fun `실제 제공자로 바뀌면 스텁 결과를 다시 대기열에 넣어 분석한다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        val stubbed =
            workerWith(properties.copy(model = AnalysisProperties.Model(provider = StubLanguageModel.PROVIDER)))
        fakeModel.responder = { StubLanguageModel().complete(it) }
        stubbed.runOnce()
        assertEquals(StubLanguageModel.MODEL, analysis(id)["model"])
        stubbed.runOnce()
        assertEquals(1, fakeModel.requests().size)
        // The stub costs nothing, so it is not counted against the day's budget.
        assertNull(usage.today())

        fakeModel.reset()
        val run = worker.runOnce()

        assertEquals(1, run.succeeded)
        assertEquals(FakeLanguageModel.MODEL, analysis(id)["model"])
        assertEquals(1, count("select count(*) from announcement_analysis"))
    }

    @Test
    fun `프롬프트 버전이 바뀌면 이전 버전의 스텁 결과는 지운다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        fakeModel.responder = { StubLanguageModel().complete(it) }
        workerWith(properties.copy(model = AnalysisProperties.Model(provider = StubLanguageModel.PROVIDER))).runOnce()
        fakeModel.reset()

        workerWith(properties.copy(promptVersion = "v99")).runOnce()

        val rows =
            jdbc.queryForList(
                "select prompt_version, model from announcement_analysis where announcement_id = ?",
                id,
            )
        assertEquals(listOf(mapOf("prompt_version" to "v99", "model" to FakeLanguageModel.MODEL)), rows)
    }

    @Test
    fun `한 실행이 점유한 건은 차례로가 아니라 동시에 모델을 부른다`() {
        repeat(3) { createAnnouncement(bodyText = ANALYSIS_BODY) }
        val together = CountDownLatch(3)
        fakeModel.responder = {
            together.countDown()
            check(together.await(5, TimeUnit.SECONDS)) { "calls did not overlap" }
            FakeLanguageModel.respond(fixture("llm/valid.json"))
        }

        val run = workerWith(properties.copy(concurrency = 3)).runOnce()

        assertEquals(AnalysisRun(3, 3, 3, 0, 0, false), run)
        assertEquals(3, usage.today()?.calls)
    }

    private fun workerWith(changed: AnalysisProperties) =
        AnalysisWorker(
            queue,
            usage,
            originals,
            call,
            changed,
            adminMail,
            clock,
        )

    private fun markRunning(
        announcementId: UUID,
        attempts: Int,
    ) {
        jdbc.update(
            "update announcement_analysis set status = 'RUNNING', attempts = ?, lease_until = ? where announcement_id = ?",
            attempts,
            Timestamp.from(clock.instant().minusSeconds(1)),
            announcementId,
        )
    }

    private fun currentHash(announcementId: UUID): String =
        checkNotNull(
            jdbc.queryForObject(
                "select content_hash from announcement where id = ?",
                String::class.java,
                announcementId,
            ),
        )

    private fun insertAnalysis(
        announcementId: UUID,
        contentHash: String,
        promptVersion: String,
        status: String,
        applicable: Boolean = true,
    ) {
        val at = clock.instant().atOffset(ZoneOffset.UTC)
        val done = status == "SUCCEEDED"
        jdbc.update(
            """
            insert into announcement_analysis (
                id, announcement_id, content_hash, prompt_version, status, attempts, summary, conditions, flags, model,
                completed_at, created_at, updated_at
            ) values (?, ?, ?, ?, ?, 1, cast(? as jsonb), cast(? as jsonb), '{"truncated":false}'::jsonb, ?, ?, ?, ?)
            """.trimIndent(),
            UUID.randomUUID(),
            announcementId,
            contentHash,
            promptVersion,
            status,
            if (done) """{"target":"청년","applicable":$applicable}""" else null,
            if (done) json.writeValueAsString(ExtractedConditions()) else null,
            if (done) "test-model" else null,
            if (done) at else null,
            at,
            at,
        )
    }

    private fun analysis(announcementId: UUID): Map<String, Any?> =
        jdbc.queryForMap(
            """
            select status, prompt_version, model, input_tokens, output_tokens, attempts, failure_reason, last_error,
                   summary::text as summary, conditions::text as conditions, flags::text as flags
            from announcement_analysis where announcement_id = ? order by created_at desc, id desc limit 1
            """.trimIndent(),
            announcementId,
        )

    private fun count(sql: String) = checkNotNull(jdbc.queryForObject(sql, Int::class.java))

    private companion object {
        // DEFAULT_NOW is 2026-12-14T00:00Z, which is the 14th in Seoul.
        val TODAY: LocalDate = LocalDate.parse("2026-12-14")
        const val OPS = "ops@gettruffle.app"
    }
}
