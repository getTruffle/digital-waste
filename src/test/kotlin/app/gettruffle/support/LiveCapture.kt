package app.gettruffle.support

import app.gettruffle.global.common.text.Contacts
import org.slf4j.LoggerFactory
import org.springframework.web.client.RestClient
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertFalse

// Stores real responses for `./gradlew liveTest`. Existing files are kept (a changed format gets a new file), and
// email local parts and mobile numbers are masked because announcements sometimes list private contacts.
class LiveCapture(
    baseUrl: String,
    private val directory: Path,
    // data.go.kr calls the key serviceKey; other providers name it differently.
    private val keyParam: String = "serviceKey",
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
                    serviceKey?.let { builder.queryParam(keyParam, "{serviceKey}") }
                    params.forEach { (key, value) -> builder.queryParam(key, value) }
                    builder.build(mapOf("serviceKey" to serviceKey))
                }.exchange { _, response -> response.statusCode.value() to String(response.body.readAllBytes(), UTF_8) }
        serviceKey?.let { assertFalse(body.contains(it), "$name echoes the service key; refusing to store it") }

        Files.createDirectories(directory)
        Files.writeString(file, mask(body))
        log.info("{} -> status={} bytes={}", file.fileName, status, body.length)
    }

    companion object {
        // Not right after a backslash: in raw JSON "\nname@" the "n" belongs to the escape, and eating it breaks the file.
        private val EMAIL_LOCAL_PART = Regex("""(?<!\\)[A-Za-z0-9._%+-]+@(?=[A-Za-z0-9.-]+\.[A-Za-z]{2,})""")

        // Bounded on both sides so digits inside URLs and ids are left alone.
        private val MOBILE_NUMBER = Contacts.MOBILE

        // Officer name fields ("...PicNm") identify a person and are blanked outright.
        private val OFFICER_NAME = Regex(""""(\w*PicNm)"\s*:\s*"[^"]*"""")

        fun mask(body: String): String =
            MOBILE_NUMBER.replace(
                EMAIL_LOCAL_PART.replace(OFFICER_NAME.replace(body, "\"$1\":\"\""), "masked@"),
                "010-0000-0000",
            )
    }
}
