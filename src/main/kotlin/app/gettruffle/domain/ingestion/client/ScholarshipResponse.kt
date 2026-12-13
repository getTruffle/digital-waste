package app.gettruffle.domain.ingestion.client

import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

data class ScholarshipPage(
    val totalCount: Int,
    val items: List<JsonNode>,
)

// The datasets name a few columns differently (university, high school, study abroad); aliases map them onto one
// shape and only the fields we use are mapped.
@JsonIgnoreProperties(ignoreUnknown = true)
data class ScholarshipItem(
    @JsonProperty("운영기관명") @JsonAlias("해외유학설계지원기관명") val institution: String?,
    @JsonProperty("운영기관구분") val institutionType: String?,
    @JsonProperty("상품명") @JsonAlias("해외유학설계상품명") val name: String?,
    @JsonProperty("상품구분") val kind: String?,
    @JsonProperty("학자금유형구분") val supportType: String?,
    @JsonProperty("대학구분") val universityType: String?,
    @JsonProperty("학교구분") @JsonAlias("해외유학학교구분") val schoolType: String?,
    @JsonProperty("학년구분") @JsonAlias("해외유학학년구분") val grade: String?,
    @JsonProperty("학과구분") @JsonAlias("해외유학설계학과구분") val major: String?,
    @JsonProperty("성적기준 상세내용") @JsonAlias("성적기준내용") val grades: String?,
    @JsonProperty("언어기준내용") val language: String?,
    @JsonProperty("소득기준 상세내용") @JsonAlias("소득제한내용") val income: String?,
    @JsonProperty("지원내역 상세내용") @JsonAlias("최대지원내용") val benefit: String?,
    @JsonProperty("특정자격 상세내용") @JsonAlias("특정자격내용") val qualification: String?,
    @JsonProperty("지역거주여부 상세내용") val residence: String?,
    @JsonProperty("선발방법 상세내용") @JsonAlias("선발방법내용") val selection: String?,
    @JsonProperty("선발인원 상세내용") val quota: String?,
    @JsonProperty("자격제한 상세내용") @JsonAlias("자격제한내용") val restriction: String?,
    @JsonProperty("추천필요여부 상세내용") @JsonAlias("추천필요내용") val recommendation: String?,
    @JsonProperty("제출서류 상세내용") val documents: String?,
    @JsonProperty("홈페이지 주소") val homepage: String?,
    @JsonProperty("홈페이지주소") val homepageNoSpace: String?,
    @JsonProperty("모집시작일") val startDate: String?,
    @JsonProperty("모집종료일") val endDate: String?,
)

object ScholarshipResponse {
    private val FILE_DATE = Regex("""_(\d{8})$""")

    fun parse(
        json: JsonMapper,
        status: Int,
        body: String,
    ): ScholarshipPage {
        val root =
            try {
                json.readTree(body)
            } catch (_: JacksonException) {
                throw SourceFetchException("Scholarship response is not JSON", retryable = status >= 500)
            }
        if (status !in 200..299 || root.has("code")) {
            val code = root.path("code").asString("").takeIf { it.matches(Regex("-?\\d{1,4}")) } ?: "unknown"
            throw SourceFetchException(
                "Scholarship HTTP $status code $code",
                retryable = status >= 500 || status == 429,
            )
        }
        val data = root.path("data")
        if (!data.isArray) throw SourceFetchException("Scholarship response has no data array")
        return ScholarshipPage(totalCount = root.path("totalCount").asInt(0), items = data.toList())
    }

    // Every monthly CSV gets its own endpoint; the newest file is the one whose summary ends with the latest date.
    fun latestEndpoint(
        json: JsonMapper,
        namespace: String,
        body: String,
    ): String {
        val paths =
            try {
                json.readTree(body).path("paths")
            } catch (_: JacksonException) {
                throw SourceFetchException("Scholarship OpenAPI document is not JSON", retryable = true)
            }
        val latest =
            paths
                .properties()
                .mapNotNull { (path, operation) ->
                    val summary = operation.path("get").path("summary").asString("")
                    val date = FILE_DATE.find(summary)?.groupValues?.get(1)
                    if (date != null && path.startsWith("/$namespace/")) date to path else null
                }.maxByOrNull { it.first }
                ?.second
                ?: throw SourceFetchException("Scholarship OpenAPI document lists no dated endpoint for $namespace")
        // The path is external input expanded into the keyed request, so only the known shape passes.
        if (!endpointShape(namespace).matches(latest)) {
            throw SourceFetchException("Scholarship OpenAPI document lists an unexpected endpoint for $namespace")
        }
        return latest
    }

    private fun endpointShape(namespace: String) =
        Regex("""/${Regex.escape(namespace)}/uddi:[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}(_\d{1,14})?""")
}
