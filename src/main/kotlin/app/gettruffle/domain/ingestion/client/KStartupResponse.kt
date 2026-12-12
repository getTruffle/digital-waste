package app.gettruffle.domain.ingestion.client

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

data class KStartupPage(
    val matchCount: Int,
    val items: List<JsonNode>,
)

// Only the fields we use; new fields in the feed must not break ingestion.
@JsonIgnoreProperties(ignoreUnknown = true)
data class KStartupItem(
    @JsonProperty("pbanc_sn") val pbancSn: String?,
    @JsonProperty("biz_pbanc_nm") val bizPbancNm: String?,
    @JsonProperty("pbanc_ntrp_nm") val pbancNtrpNm: String?,
    @JsonProperty("supt_biz_clsfc") val suptBizClsfc: String?,
    @JsonProperty("pbanc_rcpt_bgng_dt") val pbancRcptBgngDt: String?,
    @JsonProperty("pbanc_rcpt_end_dt") val pbancRcptEndDt: String?,
    @JsonProperty("detl_pg_url") val detlPgUrl: String?,
    @JsonProperty("pbanc_ctnt") val pbancCtnt: String?,
    @JsonProperty("aply_trgt_ctnt") val aplyTrgtCtnt: String?,
    @JsonProperty("aply_excl_trgt_ctnt") val aplyExclTrgtCtnt: String?,
    @JsonProperty("support_ctnt") val supportCtnt: String?,
    @JsonProperty("prfn_matr") val prfnMatr: String?,
    @JsonProperty("eval_method") val evalMethod: String?,
    @JsonProperty("biz_trgt_age") val bizTrgtAge: String?,
    @JsonProperty("supt_regin") val suptRegin: String?,
    @JsonProperty("biz_enyy") val bizEnyy: String?,
    @JsonProperty("aply_trgt") val aplyTrgt: String?,
)

object KStartupResponse {
    // data.go.kr gateway codes worth another attempt: internal error, upstream failure, timeout, per-second limit.
    private val RETRYABLE_CODES = setOf("01", "04", "05", "23", "99")
    private val REASON_CODE =
        Regex(""""returnReasonCode"\s*:\s*"?(\d+)"?|<returnReasonCode>\s*(\d+)\s*</returnReasonCode>""")
    private val ERROR_NAME = Regex(""""errMsg"\s*:\s*"([A-Z_]+)"|<errMsg>\s*([A-Z_]+)\s*</errMsg>""")

    fun parse(
        json: JsonMapper,
        status: Int,
        body: String,
    ): KStartupPage {
        gatewayError(body)?.let { throw it }
        if (status !in 200..299) {
            throw SourceFetchException("K-Startup HTTP $status", retryable = status >= 500 || status == 429)
        }
        val root =
            try {
                json.readTree(body)
            } catch (_: JacksonException) {
                throw SourceFetchException("K-Startup response is not JSON")
            }
        val data = root.path("data")
        if (!data.isArray) throw SourceFetchException("K-Startup response has no data array")
        return KStartupPage(matchCount = root.path("matchCount").asInt(0), items = data.toList())
    }

    // The gateway reports errors in its own envelope, as JSON or XML, sometimes with HTTP 200.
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
        return SourceFetchException("K-Startup gateway error $code $name", retryable = code in RETRYABLE_CODES)
    }
}
