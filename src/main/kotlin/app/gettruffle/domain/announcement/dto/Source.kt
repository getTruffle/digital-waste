package app.gettruffle.domain.announcement.dto

import com.fasterxml.jackson.annotation.JsonValue
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class Source(
    val sourceName: String,
    val licenseNotice: String,
    private val officialHosts: Set<String>,
    private val urlRule: (String) -> String,
) {
    K_STARTUP(
        sourceName = "창업진흥원 K-Startup",
        licenseNotice = "공공데이터포털 Open API (이용허락범위 제한 없음)",
        officialHosts = setOf("www.k-startup.go.kr"),
        urlRule = { "https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=${encode(it)}" },
    ),
    BIZINFO(
        sourceName = "기업마당(중소벤처기업부)",
        licenseNotice = "공공데이터포털 Open API (공공누리 제3유형: 출처표시, 변경금지)",
        officialHosts = setOf("www.bizinfo.go.kr"),
        urlRule = { "https://www.bizinfo.go.kr/sii/siia/selectSIIA200Detail.do?pblancId=${encode(it)}" },
    ),

    // The dataset has no per-scholarship page and institution homepages are often http or blank, so the link points
    // at the official dataset; the homepage stays in the hints.
    KOSAF_SCHOLARSHIP(
        sourceName = "한국장학재단 학자금지원정보",
        licenseNotice = "공공데이터포털 파일데이터 (이용허락범위 제한 없음)",
        officialHosts = setOf("www.data.go.kr"),
        urlRule = { id ->
            val dataset =
                when {
                    id.startsWith(SCHOLARSHIP_HIGH_SCHOOL_PREFIX) -> "15116988"
                    id.startsWith(SCHOLARSHIP_OVERSEAS_PREFIX) -> "15145372"
                    else -> "15028252"
                }
            "https://www.data.go.kr/data/$dataset/fileData.do"
        },
    ),
    BIZINFO_EVENT(
        sourceName = "기업마당 행사정보(중소벤처기업연구원)",
        licenseNotice = "공공데이터포털 Open API (공공누리 제3유형: 출처표시, 변경금지)",
        officialHosts = setOf("www.bizinfo.go.kr"),
        urlRule = { "https://www.bizinfo.go.kr/web/lay1/bbs/S1T122C127/AX/210/view.do?eventInfoId=${encode(it)}" },
    ),

    // The detail page is built from the key ("2026-U-202600092": year, kind, number); the feed's own application link
    // points at many unverified hosts. The site disallows crawling, so it is only linked, never fetched.
    SOCIAL_ENTERPRISE(
        sourceName = "한국사회적기업진흥원 통합사업신청",
        licenseNotice = "공공데이터포털 Open API (이용허락범위 제한 없음)",
        officialHosts = setOf("www.seis.or.kr"),
        urlRule = { key ->
            val (kind, number) = key.split("-").let { it.getOrElse(1) { "" } to it.getOrElse(2) { "" } }
            val kindParam = if (kind == "G" || kind.isBlank()) "" else "pbancGbCd=${encode(kind)}&"
            "https://www.seis.or.kr/subPage.do?menuId=30400&tabId=view&${kindParam}itgrdAplyPbancSn=${encode(number)}"
        },
    ),

    // Always rebuilt from the announcement id in the feed's own shape: bojo.do opens whatever popShareUrl it is handed,
    // so feed links are never passed through.
    SUBSIDY(
        sourceName = "기획예산처 국고보조금 공모사업",
        licenseNotice = "공공데이터포털 Open API (이용허락범위 제한 없음)",
        officialHosts = setOf("www.bojo.go.kr"),
        urlRule = {
            "https://www.bojo.go.kr/bojo.do?popShareUrl=/ia/getIA005100Popup.do?&bsnsyear=&wdrLcgvCode=" +
                "&labSfrndCode=&manageBsnsId=&nttId=${encode(it)}&pid=POPUP&title=%EA%B3%B5%EB%AA%A8%EC%A0%95%EB%B3%B4"
        },
    ),
    GOV24(
        sourceName = "행정안전부 대한민국 공공서비스(혜택) 정보",
        licenseNotice = "공공데이터포털 Open API (이용허락범위 제한 없음)",
        officialHosts = setOf("plus.gov.kr"),
        urlRule = {
            "https://plus.gov.kr/portal/benefitV2/benefitTotalSrvcList/benefitSrvcDtl?bnefType=all&svcId=${encode(it)}"
        },
    ),

    // The portal's own policy view, filled in on the client; checked in a browser before release. Its terms forbid
    // commercial use without consent, and the owner relies on the approved key application (TODO D30).
    YOUTH_CENTER(
        sourceName = "온통청년",
        licenseNotice = "온통청년 Open API (국무조정실)",
        officialHosts = setOf("www.youthcenter.go.kr"),
        urlRule = { "https://www.youthcenter.go.kr/youthPolicy/ythPlcyTotalSearch/ythPlcyDetail/${encode(it)}" },
    ),
    ;

    fun originalUrl(externalId: String): String = urlRule(externalId)

    // Click tracking will redirect to stored links, so only plain https URLs on the source's own hosts are accepted.
    fun isOfficialUrl(url: String): Boolean {
        if (url.length > AnnouncementDraft.MAX_URL) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.host in officialHosts && uri.rawUserInfo == null && uri.port == -1
    }

    fun attribution(originalUrl: String) = Attribution(sourceName, licenseNotice, originalUrl)

    @JsonValue
    fun json(): String = name.lowercase()

    companion object {
        const val SCHOLARSHIP_UNIVERSITY_PREFIX = "u:"
        const val SCHOLARSHIP_HIGH_SCHOOL_PREFIX = "h:"
        const val SCHOLARSHIP_OVERSEAS_PREFIX = "o:"

        private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)
    }
}
