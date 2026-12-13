package app.gettruffle.domain.ingestion.client

import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode

data class SubsidyPage(
    val totalCount: Int,
    val items: List<ObjectNode>,
)

object SubsidyResponse {
    const val NTT_ID = "nttId"
    private const val NORMAL = "00"
    private const val NO_DATA = "03"

    // data.go.kr result codes worth another attempt: application, database, upstream and timeout errors, rate limit.
    private val RETRYABLE_CODES = setOf("01", "02", "04", "05", "23", "99")
    private val REASON_CODE =
        Regex(""""returnReasonCode"\s*:\s*"?(\d+)"?|<returnReasonCode>\s*(\d+)\s*</returnReasonCode>""")
    private val ERROR_NAME = Regex(""""errMsg"\s*:\s*"([A-Z_]+)"|<errMsg>\s*([A-Z_]+)\s*</errMsg>""")
    private val RESULT_CODE = Regex("""\d{1,3}""")
    private val CDATA = Regex("""^<!\[CDATA\[(.*)]]>$""", RegexOption.DOT_MATCHES_ALL)
    private val ANNOUNCEMENT_ID = Regex("""[?&]nttId=([0-9A-Za-z]+)""")

    fun parse(
        json: JsonMapper,
        status: Int,
        body: String,
    ): SubsidyPage {
        gatewayError(body)?.let { throw it }
        if (status !in 200..299) {
            throw SourceFetchException("Subsidy HTTP $status", retryable = status >= 500 || status == 429)
        }
        val root =
            try {
                json.readTree(body).path("response")
            } catch (_: JacksonException) {
                throw SourceFetchException("Subsidy response is not JSON")
            }
        val code =
            root
                .path("header")
                .path("resultCode")
                .asString("")
                .takeIf { RESULT_CODE.matches(it) } ?: "unknown"
        if (code == NO_DATA) return SubsidyPage(0, emptyList())
        if (code != NORMAL) throw SourceFetchException("Subsidy result $code", retryable = code in RETRYABLE_CODES)
        val content = root.path("body")
        val item = content.path("items").path("item")
        val items =
            when {
                item.isArray -> item.toList()
                item.isObject -> listOf(item)
                else -> emptyList()
            }
        return SubsidyPage(
            content.path("totalCount").asInt(0),
            items.mapNotNull { (it as? ObjectNode)?.let(::unwrapped) },
        )
    }

    // The announcement id lives only inside the popup link.
    fun announcementId(item: JsonNode): String? =
        ANNOUNCEMENT_ID.find(item.path("PBLANC_POPUP_URL").asString(""))?.groupValues?.get(1)

    // Every text value arrives wrapped as <![CDATA[...]]>.
    private fun unwrapped(item: ObjectNode): ObjectNode {
        val copy = item.deepCopy()
        item.properties().filter { (_, value) -> value.isString }.forEach { (name, value) ->
            CDATA.matchEntire(value.asString())?.let { copy.put(name, it.groupValues[1]) }
        }
        return copy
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
        return SourceFetchException("Subsidy gateway error $code $name", retryable = code in RETRYABLE_CODES)
    }
}
