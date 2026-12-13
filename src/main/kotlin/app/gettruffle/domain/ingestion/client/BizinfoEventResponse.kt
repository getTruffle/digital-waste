package app.gettruffle.domain.ingestion.client

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

data class BizinfoEventPage(
    val totalCount: Int,
    val items: List<JsonNode>,
)

// Only the fields we use; new fields in the feed must not break ingestion.
@JsonIgnoreProperties(ignoreUnknown = true)
data class BizinfoEventItem(
    val eventInfoId: String?,
    val nttNm: String?,
    val nttCn: String?,
    val areaNm: String?,
    val eventInfoTyNm: String?,
    val originEngnNm: String?,
    val rceptPd: String?,
    val eventBeginEndDe: String?,
    val pldirSportRealmLclasCodeNm: String?,
    val bizinfoUrl: String?,
    val hashtags: String?,
)

object BizinfoEventResponse {
    private const val NORMAL = "00"
    private const val NO_DATA = "03"

    // data.go.kr result codes worth another attempt: application, database, upstream and timeout errors, rate limit.
    private val RETRYABLE_CODES = setOf("01", "02", "04", "05", "23", "99")
    private val REASON_CODE =
        Regex(""""returnReasonCode"\s*:\s*"?(\d+)"?|<returnReasonCode>\s*(\d+)\s*</returnReasonCode>""")
    private val ERROR_NAME = Regex(""""errMsg"\s*:\s*"([A-Z_]+)"|<errMsg>\s*([A-Z_]+)\s*</errMsg>""")
    private val NOT_A_NAME = Regex("[^A-Z_]")

    // Feed values reach run records and operator mail, so only the expected shape passes through.
    private val RESULT_CODE = Regex("""\d{1,3}""")

    fun parse(
        json: JsonMapper,
        status: Int,
        body: String,
    ): BizinfoEventPage {
        gatewayError(body)?.let { throw it }
        if (status !in 200..299) {
            throw SourceFetchException("Bizinfo event HTTP $status", retryable = status >= 500 || status == 429)
        }
        val root =
            try {
                json.readTree(body).path("response")
            } catch (_: JacksonException) {
                throw SourceFetchException("Bizinfo event response is not JSON")
            }
        val code =
            root
                .path("header")
                .path("resultCode")
                .asString("")
                .takeIf { RESULT_CODE.matches(it) } ?: "unknown"
        if (code == NO_DATA) return BizinfoEventPage(0, emptyList())
        if (code != NORMAL) {
            val name =
                root
                    .path("header")
                    .path("resultMsg")
                    .asString("UNKNOWN_ERROR")
                    .replace(NOT_A_NAME, "")
            throw SourceFetchException("Bizinfo event result $code $name", retryable = code in RETRYABLE_CODES)
        }
        val content = root.path("body")
        // The portal returns a bare object instead of an array when a page holds a single item.
        val item = content.path("items").path("item")
        val items =
            when {
                item.isArray -> item.toList()
                item.isObject -> listOf(item)
                else -> emptyList()
            }
        return BizinfoEventPage(totalCount = content.path("totalCount").asInt(0), items = items)
    }

    // The data.go.kr gateway reports key and quota errors in its own envelope (seen with HTTP 403 for this API).
    private fun gatewayError(body: String): SourceFetchException? {
        if ("OpenAPI_ServiceResponse" !in body && "cmmMsgHeader" !in body) return null
        val code =
            REASON_CODE
                .find(body)
                ?.groupValues
                ?.drop(1)
                ?.firstOrNull { it.isNotEmpty() } ?: "unknown"
        val name =
            ERROR_NAME
                .find(body)
                ?.groupValues
                ?.drop(1)
                ?.firstOrNull { it.isNotEmpty() } ?: "UNKNOWN_ERROR"
        return SourceFetchException("Bizinfo event gateway error $code $name", retryable = code in RETRYABLE_CODES)
    }
}
