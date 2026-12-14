package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.service.KoreanDates
import app.gettruffle.domain.ingestion.service.PlainText
import app.gettruffle.global.common.text.Contacts
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate

object YouthCenterNormalizer {
    private const val HINTS_SCHEMA_VERSION = 1
    private const val ROLLING = "0057002"
    private const val NATIONWIDE = "전국"

    private val POLICY_NO = Regex("""\d{20}""")

    // "20260119 ~ 20260209"; a few policies list a second period after a literal "\N", and only the first is used.
    private val PERIOD = Regex("""^\s*(\d{8})\s*~\s*(\d{8})""")
    private val LIST_SEPARATOR = Regex("""[,\s]+""")

    // Officer names identify a person; the view count changes every day and is not content.
    private val DROPPED_FIELDS = listOf("sprvsnInstPicNm", "operInstPicNm", "inqCnt")
    private val FREE_TEXT_FIELDS =
        listOf(
            "plcyExplnCn",
            "plcySprtCn",
            "bizPrdEtcCn",
            "plcyAplyMthdCn",
            "srngMthdCn",
            "sbmsnDcmntCn",
            "etcMttrCn",
            "addAplyQlfcCndCn",
            "ptcpPrpTrgtCn",
            "earnEtcCn",
        )

    // Legal province codes (the first two digits of a district code) to province names, old codes included. Gwangju
    // and Jeonnam are one province since the 2026 merger (code 12).
    private val PROVINCES =
        mapOf(
            "11" to "서울특별시",
            "26" to "부산광역시",
            "27" to "대구광역시",
            "28" to "인천광역시",
            "29" to "전남광주통합특별시",
            "12" to "전남광주통합특별시",
            "46" to "전남광주통합특별시",
            "30" to "대전광역시",
            "31" to "울산광역시",
            "36" to "세종특별자치시",
            "41" to "경기도",
            "42" to "강원특별자치도",
            "51" to "강원특별자치도",
            "43" to "충청북도",
            "44" to "충청남도",
            "45" to "전북특별자치도",
            "52" to "전북특별자치도",
            "47" to "경상북도",
            "48" to "경상남도",
            "50" to "제주특별자치도",
        )
    private val ALL_PROVINCES = PROVINCES.values.toSet()

    // District codes per province in the portal's nationwide lists (2026-12); fewer codes than this mean the policy
    // covers only part of the province. A changed code set only makes more policies look partial, the safe side.
    private val DISTRICTS =
        mapOf(
            "서울특별시" to 25,
            "부산광역시" to 16,
            "대구광역시" to 9,
            "인천광역시" to 11,
            "전남광주통합특별시" to 27,
            "대전광역시" to 5,
            "울산광역시" to 5,
            "세종특별자치시" to 1,
            "경기도" to 47,
            "강원특별자치도" to 18,
            "충청북도" to 14,
            "충청남도" to 16,
            "전북특별자치도" to 15,
            "경상북도" to 23,
            "경상남도" to 22,
            "제주특별자치도" to 2,
        )

    // Throws IllegalArgumentException when the item cannot become a valid announcement; the run counts it as failed.
    fun normalize(
        node: JsonNode,
        json: JsonMapper,
    ): AnnouncementDraft {
        val item = json.treeToValue(node, YouthCenterItem::class.java)
        val externalId = item.plcyNo?.trim().orEmpty()
        require(POLICY_NO.matches(externalId)) { "plcyNo is not a 20-digit id" }
        val rolling = item.aplyPrdSeCd?.trim() == ROLLING
        val (start, end) = if (rolling) null to null else period(item.aplyYmd)
        return AnnouncementDraft(
            source = Source.YOUTH_CENTER,
            externalId = externalId,
            title = PlainText.of(item.plcyNm),
            organization = organization(item),
            category = category(item.mclsfNm) ?: category(item.lclsfNm),
            applyStartDate = start,
            applyEndDate = end,
            rolling = rolling,
            originalUrl = Source.YOUTH_CENTER.originalUrl(externalId),
            bodyText = body(item),
            sourceHints = hints(item),
            rawPayload = payload(node),
        )
    }

    // The registering top agency names the province or ministry; the supervising agency is often only a department.
    private fun organization(item: YouthCenterItem): String? {
        val top = PlainText.orNull(item.rgtrHghrkInstCdNm)
        val supervising = PlainText.orNull(item.sprvsnInstCdNm)
        val name =
            when {
                supervising == null -> top
                top == null || supervising.startsWith(top) -> supervising
                else -> "$top $supervising"
            }
        return name?.take(AnnouncementDraft.MAX_ORGANIZATION)
    }

    private fun period(raw: String?): Pair<LocalDate?, LocalDate?> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null to null
        val match = requireNotNull(PERIOD.find(text)) { "application period is not yyyyMMdd ~ yyyyMMdd" }
        val (start, end) = match.destructured
        return requireNotNull(KoreanDates.parse(start)) { "start is not a date" } to
            requireNotNull(KoreanDates.parse(end)) { "end is not a date" }
    }

    // A class repeated in the list collapses to one; past the column limit only the first is kept.
    private fun category(raw: String?): String? {
        val classes =
            PlainText
                .orNull(raw)
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
        if (classes.isNullOrEmpty()) return null
        val joined = classes.joinToString(", ")
        return if (joined.length <= AnnouncementDraft.MAX_CATEGORY) joined else classes.first()
    }

    // Only free text the agency wrote. Agency names and the business period are structured values: restated here they
    // could be quoted as a region or deadline the text never states, so they stay in the hints.
    private fun body(item: YouthCenterItem): String =
        listOf(
            "정책 설명" to item.plcyExplnCn,
            "지원 내용" to item.plcySprtCn,
            "추가 신청 자격" to item.addAplyQlfcCndCn,
            "참여 제한 대상" to item.ptcpPrpTrgtCn,
            "소득 조건" to item.earnEtcCn,
            "신청 방법" to item.plcyAplyMthdCn,
            "심사 방법" to item.srngMthdCn,
            "제출 서류" to item.sbmsnDcmntCn,
            "기타" to item.etcMttrCn,
        ).mapNotNull { (label, raw) -> PlainText.orNull(raw)?.let { "[$label]\n${Contacts.redact(it)}" } }
            .joinToString("\n\n")

    // Province names from the district codes, or nationwide when every province is listed.
    fun provinces(zipCodes: String?): List<String> {
        val names = districts(zipCodes).keys
        if (names == ALL_PROVINCES) return listOf(NATIONWIDE)
        return names.sorted()
    }

    // Provinces of which only some districts are listed.
    fun partialProvinces(zipCodes: String?): List<String> =
        districts(zipCodes)
            .filter { (name, codes) -> codes.size < (DISTRICTS[name] ?: Int.MAX_VALUE) }
            .keys
            .sorted()

    private fun districts(zipCodes: String?): Map<String, Set<String>> =
        zipCodes
            .orEmpty()
            .split(LIST_SEPARATOR)
            .filter { it.length >= 2 }
            .mapNotNull { code -> PROVINCES[code.take(2)]?.let { it to code } }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }

    // Structured signals kept verbatim, except that district codes become province names: hundreds of codes would
    // only crowd the model's input, and the full list stays in the payload. The application link points at many
    // unverified hosts and stays in the payload only.
    private fun hints(item: YouthCenterItem): Map<String, Any?> =
        linkedMapOf(
            "schemaVersion" to HINTS_SCHEMA_VERSION,
            "lclsfNm" to item.lclsfNm,
            "mclsfNm" to item.mclsfNm,
            "plcyKywdNm" to item.plcyKywdNm,
            "aplyPrdSeCd" to item.aplyPrdSeCd,
            "aplyYmd" to item.aplyYmd,
            "sprtTrgtMinAge" to item.sprtTrgtMinAge,
            "sprtTrgtMaxAge" to item.sprtTrgtMaxAge,
            "sprtTrgtAgeLmtYn" to item.sprtTrgtAgeLmtYn,
            "regions" to provinces(item.zipCd),
            "partialRegions" to partialProvinces(item.zipCd),
            "mrgSttsCd" to item.mrgSttsCd,
            "earnCndSeCd" to item.earnCndSeCd,
            "earnMinAmt" to item.earnMinAmt,
            "earnMaxAmt" to item.earnMaxAmt,
            "jobCd" to item.jobCd,
            "schoolCd" to item.schoolCd,
            "plcyMajorCd" to item.plcyMajorCd,
            "sbizCd" to item.sbizCd,
            "sprvsnInstCdNm" to item.sprvsnInstCdNm,
            "operInstCdNm" to item.operInstCdNm,
            "rgtrHghrkInstCdNm" to item.rgtrHghrkInstCdNm,
            "pvsnInstGroupCd" to item.pvsnInstGroupCd,
            "plcyPvsnMthdCd" to item.plcyPvsnMthdCd,
            "bizPrdBgngYmd" to item.bizPrdBgngYmd?.trim(),
            "bizPrdEndYmd" to item.bizPrdEndYmd?.trim(),
            "bizPrdEtcCn" to item.bizPrdEtcCn,
        )

    // Free text in the copy is masked like the body; link fields are left alone because query values such as
    // "mid=010..." would be mistaken for mobile numbers.
    private fun payload(node: JsonNode): String {
        val item = requireNotNull(node as? ObjectNode) { "item is not an object" }
        val copy = item.deepCopy().apply { DROPPED_FIELDS.forEach { remove(it) } }
        FREE_TEXT_FIELDS.forEach { field ->
            copy.path(field).takeIf { it.isString }?.let { copy.put(field, Contacts.redact(it.asString())) }
        }
        return copy.toString()
    }
}
