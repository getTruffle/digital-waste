package app.gettruffle.global.config

import app.gettruffle.global.error.ErrorAlerts
import org.slf4j.LoggerFactory
import org.springframework.boot.task.SimpleAsyncTaskSchedulerCustomizer
import org.springframework.boot.task.ThreadPoolTaskSchedulerCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.util.ErrorHandler

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfig {
    private val log = LoggerFactory.getLogger(javaClass)

    // Virtual threads use the simple scheduler, platform threads the pool; both report failed jobs the same way.
    @Bean
    fun simpleSchedulerErrors(errorAlerts: ErrorAlerts) =
        SimpleAsyncTaskSchedulerCustomizer { it.setErrorHandler(jobErrors(errorAlerts)) }

    @Bean
    fun poolSchedulerErrors(errorAlerts: ErrorAlerts) =
        ThreadPoolTaskSchedulerCustomizer { it.setErrorHandler(jobErrors(errorAlerts)) }

    private fun jobErrors(errorAlerts: ErrorAlerts) =
        ErrorHandler { ex ->
            log.error("Scheduled job failed", ex)
            errorAlerts.report("스케줄 잡", ex)
        }
}
