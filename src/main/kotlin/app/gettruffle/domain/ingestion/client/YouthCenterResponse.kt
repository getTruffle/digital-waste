package app.gettruffle.domain.ingestion.client

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

data class YouthCenterPage(
    val totalCount: Int,
    val items: List<JsonNode>,
)

// Only the fields we use; new fields in the feed must not break ingestion.
@JsonIgnoreProperties(ignoreUnknown = true)
data class YouthCenterItem(
    val plcyNo: String?,
    val plcyNm: String?,
    val plcyKywdNm: String?,
    val plcyExplnCn: String?,
    val plcySprtCn: String?,
    val lclsfNm: String?,
    val mclsfNm: String?,
    val sprvsnInstCdNm: String?,
    val operInstCdNm: String?,
    val rgtrHghrkInstCdNm: String?,
    val aplyPrdSeCd: String?,
    val aplyYmd: String?,
    val bizPrdBgngYmd: String?,
    val bizPrdEndYmd: String?,
    val bizPrdEtcCn: String?,
    val plcyAplyMthdCn: String?,
    val srngMthdCn: String?,
    val sbmsnDcmntCn: String?,
    val etcMttrCn: String?,
    val addAplyQlfcCndCn: String?,
    val ptcpPrpTrgtCn: String?,
    val earnCndSeCd: String?,
    val earnMinAmt: String?,
    val earnMaxAmt: String?,
    val earnEtcCn: String?,
    val sprtTrgtMinAge: String?,
    val sprtTrgtMaxAge: String?,
    val sprtTrgtAgeLmtYn: String?,
    val zipCd: String?,
    val mrgSttsCd: String?,
    val plcyMajorCd: String?,
    val jobCd: String?,
    val schoolCd: String?,
    val sbizCd: String?,
    val pvsnInstGroupCd: String?,
    val plcyPvsnMthdCd: String?,
)

object YouthCenterResponse {
    private const val NORMAL = "200"

    // Feed values reach run records and operator mail, so only the expected shape passes through; messages are free
    // Korean text and are dropped.
    private val RESULT_CODE = Regex("""\d{1,3}""")
    private val ERROR_CODE = Regex("""[a-z]\d{3}""")

    fun parse(
        json: JsonMapper,
        status: Int,
        body: String,
    ): YouthCenterPage {
        val root =
            try {
                json.readTree(body)
            } catch (_: JacksonException) {
                if (status !in 200..299) {
                    throw SourceFetchException("YouthCenter HTTP $status", retryable = status >= 500 || status == 429)
                }
                throw SourceFetchException("YouthCenter response is not JSON")
            }
        // A bad key answers HTTP 403 with {"errorCode":"e001"}; retrying cannot fix it.
        root.path("errorCode").asString("").takeIf { it.isNotEmpty() }?.let { raw ->
            val code = raw.takeIf { ERROR_CODE.matches(it) } ?: "unknown"
            throw SourceFetchException(
                "YouthCenter error $code (HTTP $status)",
                retryable =
                    status >= 500 || status == 429,
            )
        }
        if (status !in 200..299) {
            throw SourceFetchException("YouthCenter HTTP $status", retryable = status >= 500 || status == 429)
        }
        val code = root.path("resultCode").asString("").takeIf { RESULT_CODE.matches(it) } ?: "unknown"
        if (code != NORMAL) throw SourceFetchException("YouthCenter result $code", retryable = code.startsWith("5"))
        val result = root.path("result")
        val list = result.path("youthPolicyList")
        return YouthCenterPage(
            totalCount = result.path("pagging").path("totCount").asInt(0),
            items = if (list.isArray) list.toList() else emptyList(),
        )
    }
}
