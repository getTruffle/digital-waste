package app.gettruffle.domain.announcement.dto

import com.fasterxml.jackson.annotation.JsonValue
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class Source(
    val sourceName: String,
    val licenseNotice: String,
    private val detailUrlPrefix: String,
) {
    K_STARTUP(
        sourceName = "창업진흥원 K-Startup",
        licenseNotice = "공공데이터포털 Open API (이용허락범위 제한 없음)",
        detailUrlPrefix = "https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=",
    ),
    ;

    fun originalUrl(externalId: String): String =
        detailUrlPrefix + URLEncoder.encode(externalId, StandardCharsets.UTF_8)

    fun attribution(originalUrl: String) = Attribution(sourceName, licenseNotice, originalUrl)

    @JsonValue
    fun json(): String = name.lowercase()
}
