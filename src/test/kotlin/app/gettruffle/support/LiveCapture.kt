package app.gettruffle.support

import org.slf4j.LoggerFactory
import org.springframework.web.client.RestClient
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertFalse

// Stores real responses for `./gradlew liveTest`. Existing files are kept (a changed format gets a new file), and
// email local parts and mobile numbers are masked because announcements sometimes list private contacts.
class LiveCapture(
    baseUrl: String,
    private val directory: Path,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val client = RestClient.builder().baseUrl(baseUrl).build()

    fun capture(
        name: String,
        operation: String,
        serviceKey: String?,
        vararg params: Pair<String, String>,
    ) {
        val file = directory.resolve(name)
        if (Files.exists(file)) {
            log.info("{} exists, kept", file.fileName)
            return
        }
        val (status, body) =
            client
                .get()
                .uri { builder ->
                    builder.path(operation)
                    serviceKey?.let { builder.queryParam("serviceKey", "{serviceKey}") }
                    params.forEach { (key, value) -> builder.queryParam(key, value) }
                    builder.build(mapOf("serviceKey" to serviceKey))
                }.exchange {
                    _,
                    response,
                    ->
                    response.statusCode.value() to response.bodyTo(String::class.java).orEmpty()
                }
        serviceKey?.let { assertFalse(body.contains(it), "$name echoes the service key; refusing to store it") }

        Files.createDirectories(directory)
        Files.writeString(file, mask(body))
        log.info("{} -> status={} bytes={}", file.fileName, status, body.length)
    }

    companion object {
        private val EMAIL_LOCAL_PART = Regex("""[A-Za-z0-9._%+-]+@(?=[A-Za-z0-9.-]+\.[A-Za-z]{2,})""")
        private val MOBILE_NUMBER = Regex("""01[016789][- .]?\d{3,4}[- .]?\d{4}""")

        fun mask(body: String): String =
            MOBILE_NUMBER.replace(EMAIL_LOCAL_PART.replace(body, "masked@"), "010-0000-0000")
    }
}
