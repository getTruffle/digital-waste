package app.gettruffle.domain.ingestion.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.task.SimpleAsyncTaskExecutor
import org.springframework.core.task.TaskExecutor

@Configuration(proxyBeanMethods = false)
class IngestionConfig {
    // Manual runs from the admin API answer 202 at once and finish on this executor.
    @Bean
    fun ingestionExecutor(): TaskExecutor =
        SimpleAsyncTaskExecutor("ingestion-").apply {
            setVirtualThreads(true)
            setConcurrencyLimit(2)
        }
}
