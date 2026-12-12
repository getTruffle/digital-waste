package app.gettruffle.domain.announcement.dto

import com.fasterxml.jackson.annotation.JsonValue
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class Source(
    val sourceName: String,
    val licenseNotice: String,
    private val detailUrlPrefix: String,
    private val officialHosts: Set<String>,
) {
    K_STARTUP(
        sourceName = "창업진흥원 K-Startup",
        licenseNotice = "공공데이터포털 Open API (이용허락범위 제한 없음)",
        detailUrlPrefix = "https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=",
        officialHosts = setOf("www.k-startup.go.kr"),
    ),
    BIZINFO(
        sourceName = "기업마당(중소벤처기업부)",
        licenseNotice = "공공데이터포털 Open API (공공누리 제3유형: 출처표시, 변경금지)",
        detailUrlPrefix = "https://www.bizinfo.go.kr/sii/siia/selectSIIA200Detail.do?pblancId=",
        officialHosts = setOf("www.bizinfo.go.kr"),
    ),
    ;

    fun originalUrl(externalId: String): String =
        detailUrlPrefix + URLEncoder.encode(externalId, StandardCharsets.UTF_8)

    // Click tracking will redirect to stored links, so only plain https URLs on the source's own hosts are accepted.
    fun isOfficialUrl(url: String): Boolean {
        if (url.length > AnnouncementDraft.MAX_URL) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.host in officialHosts && uri.rawUserInfo == null && uri.port == -1
    }

    fun attribution(originalUrl: String) = Attribution(sourceName, licenseNotice, originalUrl)

    @JsonValue
    fun json(): String = name.lowercase()
}
