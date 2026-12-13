package app.gettruffle.support

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.client.AnnouncementSource
import app.gettruffle.domain.ingestion.client.BizinfoEventNormalizer
import app.gettruffle.domain.ingestion.client.BizinfoEventResponse
import app.gettruffle.domain.ingestion.client.BizinfoNormalizer
import app.gettruffle.domain.ingestion.client.BizinfoResponse
import app.gettruffle.domain.ingestion.client.Gov24Normalizer
import app.gettruffle.domain.ingestion.client.Gov24Response
import app.gettruffle.domain.ingestion.client.KStartupNormalizer
import app.gettruffle.domain.ingestion.client.KStartupResponse
import app.gettruffle.domain.ingestion.client.ScholarshipDataset
import app.gettruffle.domain.ingestion.client.ScholarshipNormalizer
import app.gettruffle.domain.ingestion.client.ScholarshipResponse
import app.gettruffle.domain.ingestion.client.SocialEnterpriseNormalizer
import app.gettruffle.domain.ingestion.client.SocialEnterpriseResponse
import app.gettruffle.domain.ingestion.client.SourceBatch
import app.gettruffle.domain.ingestion.client.SourceFetchException
import app.gettruffle.domain.ingestion.client.SubsidyNormalizer
import app.gettruffle.domain.ingestion.client.SubsidyResponse
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.core.io.ClassPathResource
import org.springframework.core.task.SyncTaskExecutor
import org.springframework.core.task.TaskExecutor
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.time.DayOfWeek
import java.util.concurrent.atomic.AtomicInteger

@TestConfiguration(proxyBeanMethods = false)
class FakeIngestionConfiguration {
    @Bean
    fun fakeAnnouncementSource() = FakeAnnouncementSource()

    // Manual runs finish inside the request, so tests can assert on them without waiting.
    @Bean
    @Primary
    fun syncIngestionExecutor(): TaskExecutor = SyncTaskExecutor()
}

// Plays K-Startup in integration tests: returns the batch it is given, or fails once on request.
class FakeAnnouncementSource : AnnouncementSource {
    @Volatile
    override var source = Source.K_STARTUP

    override val enabled = true

    @Volatile
    override var configured = true

    @Volatile
    override var runOn: Set<DayOfWeek> = DayOfWeek.entries.toSet()

    @Volatile
    override var incremental = false

    @Volatile
    var next = SourceBatch(emptyList(), emptyList(), 1)

    @Volatile
    var failNext: SourceFetchException? = null

    @Volatile
    var onFetch: () -> Unit = {}

    val calls = AtomicInteger()

    override fun fetch(): SourceBatch {
        calls.incrementAndGet()
        onFetch()
        failNext?.let {
            failNext = null
            throw it
        }
        return next
    }

    fun reset() {
        source = Source.K_STARTUP
        configured = true
        runOn = DayOfWeek.entries.toSet()
        incremental = false
        next = SourceBatch(emptyList(), emptyList(), 1)
        failNext = null
        onFetch = {}
        calls.set(0)
    }
}

val TEST_JSON: JsonMapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()

fun fixture(path: String): String = ClassPathResource("fixtures/$path").getContentAsString(Charsets.UTF_8)

// Runs a stored K-Startup page through the real parser and normalizer, the way KStartupSource does.
fun kStartupBatch(
    path: String,
    apiCalls: Int = 1,
): SourceBatch {
    val page = KStartupResponse.parse(TEST_JSON, 200, fixture(path))
    val drafts = mutableListOf<AnnouncementDraft>()
    val rejected = mutableListOf<String>()
    page.items.forEach { node ->
        runCatching { KStartupNormalizer.normalize(node, TEST_JSON) }
            .onSuccess { drafts += it }
            .onFailure { rejected += node.path("pbanc_sn").asString("?") }
    }
    return SourceBatch(drafts, rejected, apiCalls)
}

// Same for a stored Bizinfo page.
fun bizinfoBatch(
    path: String,
    apiCalls: Int = 1,
): SourceBatch {
    val page = BizinfoResponse.parse(TEST_JSON, 200, fixture(path))
    val drafts = mutableListOf<AnnouncementDraft>()
    val rejected = mutableListOf<String>()
    page.items.forEach { node ->
        runCatching { BizinfoNormalizer.normalize(node, TEST_JSON) }
            .onSuccess { drafts += it }
            .onFailure { rejected += node.path("pblancId").asString("?") }
    }
    return SourceBatch(drafts, rejected, apiCalls)
}

// Same for a stored Bizinfo event page.
fun bizinfoEventBatch(
    path: String,
    apiCalls: Int = 1,
): SourceBatch {
    val page = BizinfoEventResponse.parse(TEST_JSON, 200, fixture(path))
    val drafts = mutableListOf<AnnouncementDraft>()
    val rejected = mutableListOf<String>()
    page.items.forEach { node ->
        runCatching { BizinfoEventNormalizer.normalize(node, TEST_JSON) }
            .onSuccess { drafts += it }
            .onFailure { rejected += node.path("eventInfoId").asString("?") }
    }
    return SourceBatch(drafts, rejected, apiCalls)
}

// Same for a stored social enterprise page.
fun socialEnterpriseBatch(
    path: String,
    apiCalls: Int = 1,
): SourceBatch {
    val page = SocialEnterpriseResponse.parse(TEST_JSON, 200, fixture(path))
    val drafts = mutableListOf<AnnouncementDraft>()
    val rejected = mutableListOf<String>()
    page.items.forEach { node ->
        runCatching { SocialEnterpriseNormalizer.normalize(node, TEST_JSON) }
            .onSuccess { drafts += it }
            .onFailure { rejected += node.path("pbancKey").asString("?") }
    }
    return SourceBatch(drafts, rejected, apiCalls)
}

// Same for stored scholarship pages of one dataset.
fun scholarshipBatch(
    dataset: ScholarshipDataset,
    vararg paths: String,
): SourceBatch {
    val drafts = mutableListOf<AnnouncementDraft>()
    val rejected = mutableListOf<String>()
    paths.forEach { path ->
        ScholarshipResponse.parse(TEST_JSON, 200, fixture(path)).items.forEach { node ->
            runCatching { ScholarshipNormalizer.normalize(node, dataset, TEST_JSON) }
                .onSuccess { drafts += it }
                .onFailure { rejected += node.path("번호").asString("?") }
        }
    }
    return SourceBatch(drafts, rejected, paths.size)
}

// Same for the three stored Gov24 first pages, joined and scoped the way Gov24Source does.
fun gov24Batch(apiCalls: Int = 3): SourceBatch {
    val (services, details, conditions) =
        listOf(
            "gov24/service-list-page1.json",
            "gov24/service-detail-page1.json",
            "gov24/support-conditions-page1.json",
        ).map { Gov24Response.parse(TEST_JSON, 200, fixture(it)).items }
    val batch = Gov24Normalizer.normalizeAll(services, details, conditions, TEST_JSON)
    return SourceBatch(batch.drafts, batch.rejected.map { it.serviceId }, apiCalls)
}

// Same for stored subsidy day pages, joined and scoped the way SubsidySource does.
fun subsidyBatch(vararg paths: String): SourceBatch {
    val rows = paths.flatMap { SubsidyResponse.parse(TEST_JSON, 200, fixture(it)).items }
    val batch = SubsidyNormalizer.normalizeAll(rows, TEST_JSON)
    return SourceBatch(batch.drafts, batch.rejectedIds, paths.size)
}
