package app.gettruffle.domain.ingestion.client

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

data class SocialEnterprisePage(
    val totalCount: Int,
    val items: List<JsonNode>,
)

// Only the fields we use; new fields in the feed must not break ingestion.
@JsonIgnoreProperties(ignoreUnknown = true)
data class SocialEnterpriseItem(
    val pbancKey: String?,
    val pbancNm: String?,
    val sprvsnInstNm: String?,
    val excnInstNm: String?,
    val pbancBgngYmd: String?,
    val pbancEndYmd: String?,
    val sprtRgnNm: String?,
    val content: String?,
    val pbancTrgtCdNm: String?,
    val bizClsfCdNm: String?,
)

object SocialEnterpriseResponse {
    private const val NORMAL = "00"
    private const val NO_DATA = "03"

    // data.go.kr result codes worth another attempt: application, database, upstream and timeout errors, rate limit.
    private val RETRYABLE_CODES = setOf("01", "02", "04", "05", "23", "99")
    private val REASON_CODE =
        Regex(""""returnReasonCode"\s*:\s*"?(\d+)"?|<returnReasonCode>\s*(\d+)\s*</returnReasonCode>""")
    private val ERROR_NAME = Regex(""""errMsg"\s*:\s*"([A-Z_]+)"|<errMsg>\s*([A-Z_]+)\s*</errMsg>""")

    // Feed values reach run records and operator mail, so only the expected shape passes through; the result message
    // is free Korean text and is dropped.
    private val RESULT_CODE = Regex("""\d{1,3}""")

    fun parse(
        json: JsonMapper,
        status: Int,
        body: String,
    ): SocialEnterprisePage {
        gatewayError(body)?.let { throw it }
        if (status !in 200..299) {
            throw SourceFetchException("Social enterprise HTTP $status", retryable = status >= 500 || status == 429)
        }
        val root =
            try {
                json.readTree(body).path("response")
            } catch (_: JacksonException) {
                throw SourceFetchException("Social enterprise response is not JSON")
            }
        val code =
            root
                .path("header")
                .path("resultCode")
                .asString("")
                .takeIf { RESULT_CODE.matches(it) } ?: "unknown"
        if (code == NO_DATA) return SocialEnterprisePage(0, emptyList())
        if (code != NORMAL) {
            throw SourceFetchException("Social enterprise result $code", retryable = code in RETRYABLE_CODES)
        }
        val content = root.path("body")
        val item = content.path("items").path("item")
        val items =
            when {
                item.isArray -> item.toList()
                item.isObject -> listOf(item)
                else -> emptyList()
            }
        return SocialEnterprisePage(totalCount = content.path("totalCount").asInt(0), items = items)
    }

    // The data.go.kr gateway reports key and quota errors in its own envelope (HTTP 403 for this API).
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
        return SourceFetchException("Social enterprise gateway error $code $name", retryable = code in RETRYABLE_CODES)
    }
}
