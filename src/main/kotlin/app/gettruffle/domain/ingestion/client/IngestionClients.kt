package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.ingestion.config.IngestionProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.retry.RetryPolicy
import org.springframework.core.retry.RetryTemplate
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

@Configuration(proxyBeanMethods = false)
class IngestionClients(
    private val properties: IngestionProperties,
) {
    @Bean
    fun kStartupSource(json: JsonMapper): KStartupSource {
        val settings = properties.sources.kStartup
        return KStartupSource(publicApi(settings.baseUrl), settings, retryTemplate(properties), json)
    }

    @Bean
    fun bizinfoSource(json: JsonMapper): BizinfoSource {
        val settings = properties.sources.bizinfo
        return BizinfoSource(publicApi(settings.baseUrl), settings, retryTemplate(properties), json)
    }

    @Bean
    fun scholarshipSource(json: JsonMapper): ScholarshipSource {
        val settings = properties.sources.scholarship
        return ScholarshipSource(publicApi(settings.baseUrl), settings, retryTemplate(properties), json)
    }

    @Bean
    fun gov24Source(json: JsonMapper): Gov24Source {
        val settings = properties.sources.gov24
        return Gov24Source(publicApi(settings.baseUrl), settings, retryTemplate(properties), json)
    }

    @Bean
    fun bizinfoEventSource(json: JsonMapper): BizinfoEventSource {
        val settings = properties.sources.bizinfoEvent
        return BizinfoEventSource(publicApi(settings.baseUrl), settings, retryTemplate(properties), json)
    }

    @Bean
    fun socialEnterpriseSource(json: JsonMapper): SocialEnterpriseSource {
        val settings = properties.sources.socialEnterprise
        return SocialEnterpriseSource(publicApi(settings.baseUrl), settings, retryTemplate(properties), json)
    }

    @Bean
    fun subsidySource(
        json: JsonMapper,
        clock: Clock,
    ): SubsidySource {
        val settings = properties.sources.subsidy
        return SubsidySource(publicApi(settings.baseUrl), settings, retryTemplate(properties), json, clock)
    }

    @Bean
    fun youthCenterSource(json: JsonMapper): YouthCenterSource {
        val settings = properties.sources.youthCenter
        return YouthCenterSource(publicApi(settings.baseUrl), settings, retryTemplate(properties), json)
    }

    private fun publicApi(baseUrl: String): RestClient {
        val requestFactory =
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(properties.connectTimeout)
                setReadTimeout(properties.readTimeout)
            }
        return RestClient
            .builder()
            .baseUrl(baseUrl)
            .requestFactory(requestFactory)
            .build()
    }

    companion object {
        // Exponential backoff for transient failures only; auth, quota and parameter errors fail at once.
        fun retryTemplate(properties: IngestionProperties) =
            RetryTemplate(
                RetryPolicy
                    .builder()
                    .maxRetries(properties.maxRetries)
                    .delay(properties.retryDelay)
                    .multiplier(2.0)
                    .predicate { it is SourceFetchException && it.retryable }
                    .build(),
            )
    }
}
