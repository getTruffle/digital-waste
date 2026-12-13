package app.gettruffle.domain.ingestion.client

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

data class Gov24Page(
    val totalCount: Int,
    val items: List<JsonNode>,
)

enum class Gov24Operation(
    val path: String,
) {
    SERVICES("/gov24/v3/serviceList"),
    DETAILS("/gov24/v3/serviceDetail"),
    CONDITIONS("/gov24/v3/supportConditions"),
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class Gov24Service(
    @JsonProperty("서비스ID") val id: String?,
    @JsonProperty("서비스명") val name: String?,
    @JsonProperty("서비스목적요약") val purposeSummary: String?,
    @JsonProperty("지원유형") val supportType: String?,
    @JsonProperty("지원대상") val target: String?,
    @JsonProperty("선정기준") val criteria: String?,
    @JsonProperty("지원내용") val benefit: String?,
    @JsonProperty("신청방법") val howToApply: String?,
    @JsonProperty("신청기한") val deadline: String?,
    @JsonProperty("신청기한유형") val deadlineType: String?,
    @JsonProperty("상세조회URL") val detailUrl: String?,
    @JsonProperty("소관기관코드") val agencyCode: String?,
    @JsonProperty("소관기관명") val agency: String?,
    @JsonProperty("소관기관유형") val agencyType: String?,
    @JsonProperty("사용자구분") val userType: String?,
    @JsonProperty("서비스분야") val field: String?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class Gov24Detail(
    @JsonProperty("서비스목적") val purpose: String?,
    @JsonProperty("구비서류") val documents: String?,
    @JsonProperty("온라인신청사이트URL") val onlineApplyUrl: String?,
)

object Gov24Response {
    const val SERVICE_ID = "서비스ID"
    private val CODE = Regex("-?\\d{1,4}")

    // Errors come back as {"code": -401, "msg": ...} with a 4xx status; the message is dropped because it is free text.
    fun parse(
        json: JsonMapper,
        status: Int,
        body: String,
    ): Gov24Page {
        val root =
            try {
                json.readTree(body)
            } catch (_: JacksonException) {
                throw SourceFetchException("Gov24 response is not JSON", retryable = status >= 500)
            }
        if (status !in 200..299 || root.has("code")) {
            val code = root.path("code").asString("").takeIf { it.matches(CODE) } ?: "unknown"
            throw SourceFetchException("Gov24 HTTP $status code $code", retryable = status >= 500 || status == 429)
        }
        val data = root.path("data")
        if (!data.isArray) throw SourceFetchException("Gov24 response has no data array")
        return Gov24Page(totalCount = root.path("totalCount").asInt(0), items = data.toList())
    }
}
