package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.dto.AnalysisOutput
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.support.ANALYSIS_BODY
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.ObjectNode
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EvidenceCheckTest {
    private val valid = AnalysisOutputs.parse(fixture("llm/valid.json"), TEST_JSON, 2)

    @Test
    fun `공백만 다른 근거는 원문에 있는 것으로 본다`() {
        val source = ANALYSIS_BODY.replace(" ", "  ").replace("\n", " \n ")

        val result = EvidenceCheck.apply(valid, source)

        assertEquals(emptyList(), result.failures)
        assertEquals(valid, result.output)
    }

    @Test
    fun `핵심 종류가 아닌 빠진 추가 조건에는 표시를 하나 더 남긴다`() {
        val minor =
            fixture("llm/invented-evidence.json")
                .replace("\"재직\"", "\"제출 서류\"")
                .replace("중소기업 재직자", "사업계획서 제출")
        val output = AnalysisOutputs.parse(minor, TEST_JSON, 2)

        val result = EvidenceCheck.apply(output, ANALYSIS_BODY)

        assertEquals(listOf("age", "region", "others[0]", "others[0].minor"), result.failures)

        // The model calls it "other", but its words name a job status: not marked.
        val misfiled =
            fixture("llm/invented-evidence.json")
                .replace("\"중소기업 재직자\"", "\"중소기업 재직자\", \"category\": \"other\"")
        val misfiledResult = EvidenceCheck.apply(AnalysisOutputs.parse(misfiled, TEST_JSON, 2), ANALYSIS_BODY)
        assertEquals(listOf("age", "region", "others[0]"), misfiledResult.failures)
    }

    @Test
    fun `대출이 아니라고 본 근거라도 연락처가 들어 있으면 저장하지 않는다`() {
        val output =
            valid.copy(
                attributes = valid.attributes.copy(newLoan = false, newLoanEvidence = "융자 아님(문의 02-123-4567)"),
            )

        val result = EvidenceCheck.apply(output, ANALYSIS_BODY)

        assertNull(result.output.attributes.newLoanEvidence)
        assertEquals(false, result.output.attributes.newLoan)

        // A real loan quote with a contact in it keeps the loan call; only the quote goes.
        val body = "$ANALYSIS_BODY\n본 사업은 융자 지원입니다(문의 02-123-4567)"
        val loan =
            valid.copy(
                attributes = valid.attributes.copy(newLoan = true, newLoanEvidence = "본 사업은 융자 지원입니다(문의 02-123-4567)"),
            )
        val loanResult = EvidenceCheck.apply(loan, body)
        assertEquals(true, loanResult.output.attributes.newLoan)
        assertNull(loanResult.output.attributes.newLoanEvidence)
    }

    @Test
    fun `원문에 없는 근거의 조건은 모호함으로 바꾸고 값을 버리며 그 밖의 조건은 뺀다`() {
        val output = AnalysisOutputs.parse(fixture("llm/invented-evidence.json"), TEST_JSON, 2)

        val result = EvidenceCheck.apply(output, ANALYSIS_BODY)

        assertEquals(listOf("age", "region", "others[0]"), result.failures)
        val age = checkNotNull(result.output.conditions.age)
        assertEquals(ConditionStatus.AMBIGUOUS, age.status)
        assertNull(age.maxAge)
        assertNull(age.evidence)
        assertTrue(checkNotNull(result.output.conditions.region).regions.isEmpty())
        assertEquals(
            ConditionStatus.NOT_MENTIONED,
            result.output.conditions.stage
                ?.status,
        )
        assertTrue(
            result.output.conditions.others
                .isEmpty(),
        )
    }

    @Test
    fun `근거에 나이 숫자가 없거나 너무 짧으면 받지 않는다`() {
        val wrongNumber = with(valid, "age", "maxAge" to 34)
        val tooShort = with(valid, "age", "evidence" to "39세")

        assertEquals(listOf("age"), EvidenceCheck.apply(wrongNumber, ANALYSIS_BODY).failures)
        assertEquals(listOf("age"), EvidenceCheck.apply(tooShort, ANALYSIS_BODY + " 39세").failures)
    }

    @Test
    fun `지역은 근거에 그 시도 이름이 있어야 하고 경기 광주시는 전남광주가 아니다`() {
        val body = "$ANALYSIS_BODY\n\n경기도 광주시에 사업장을 둔 기업\n\n광주광역시에 주민등록을 둔 청년"
        val gyeonggiCity = region(valid, Region.JEONNAM_GWANGJU, "경기도 광주시에 사업장을 둔 기업")
        val gwangju = region(valid, Region.JEONNAM_GWANGJU, "광주광역시에 주민등록을 둔 청년")

        assertEquals(listOf("region"), EvidenceCheck.apply(gyeonggiCity, body).failures)
        assertEquals(emptyList(), EvidenceCheck.apply(gwangju, body).failures)
        assertTrue(Region.GYEONGGI.mentionedIn("경기도 광주시"))
    }

    @Test
    fun `우대·조건부 문장은 지역 조건의 근거가 아니다`() {
        val body = "$ANALYSIS_BODY\n\n5인이상 기업 서울 소재 사업장 우대선발, 서울 외 사업장 조건부 참여가능"
        val preferred = region(valid, listOf(Region.SEOUL), "5인이상 기업 서울 소재 사업장")

        assertEquals(listOf("region"), EvidenceCheck.apply(preferred, body).failures)
    }

    @Test
    fun `근거 앞에 붙은 우대 표시도 우대 문장으로 본다`() {
        val body = "$ANALYSIS_BODY\n\n※ 우대: 만 29세 이하 청년"
        val preferred = age(valid, null, 29, "만 29세 이하 청년")

        assertEquals(listOf("age"), EvidenceCheck.apply(preferred, body).failures)
        val plain = "$ANALYSIS_BODY\n\n신청 자격: 만 29세 이하 청년"
        assertEquals(emptyList(), EvidenceCheck.apply(preferred, plain).failures)
    }

    @Test
    fun `경기 침체나 세종대왕처럼 다른 낱말 속 시도 이름은 근거의 시도로 세지 않는다`() {
        val body = "$ANALYSIS_BODY\n\n경기 침체로 피해를 입은 서울시 소재 소상공인"
        val seoul = region(valid, listOf(Region.SEOUL), "경기 침체로 피해를 입은 서울시 소재 소상공인")

        assertEquals(emptyList(), EvidenceCheck.apply(seoul, body).failures)
    }

    @Test
    fun `빠진 추가 조건과 근거만 뺀 추가 조건은 모델이 준 목록의 번호로 남긴다`() {
        val body = "$ANALYSIS_BODY\n\n소득 확인 서류는 담당자 032-890-8083 문의"
        val output =
            valid.copy(
                conditions =
                    valid.conditions.copy(
                        others =
                            listOf(
                                OtherCondition("소득", "지어낸 조건", "본문에 없는 문장입니다"),
                                OtherCondition("소득", "소득 확인 서류 필요", "소득 확인 서류는 담당자 032-890-8083 문의"),
                            ),
                    ),
            )

        assertEquals(listOf("others[0]", "others[1].evidence"), EvidenceCheck.apply(output, body).failures)
    }

    @Test
    fun `근거에 나온 시도가 지역 목록에서 빠지면 받지 않는다`() {
        val body = "$ANALYSIS_BODY\n\n서울·경기·인천 소재 기업"

        assertEquals(
            listOf("region"),
            EvidenceCheck.apply(region(valid, listOf(Region.SEOUL), "서울·경기·인천 소재 기업"), body).failures,
        )
        val all = region(valid, listOf(Region.SEOUL, Region.INCHEON, Region.GYEONGGI), "서울·경기·인천 소재 기업")
        assertEquals(emptyList(), EvidenceCheck.apply(all, body).failures)
    }

    @Test
    fun `창업 단계는 예비창업자 언급과 가장 높은 단계의 업력 숫자가 근거와 맞아야 한다`() {
        val body = "$ANALYSIS_BODY\n\n예비창업자 및 창업 3년 이내 기업\n\n업력 7년 이내 중소기업"
        val withoutPre = stage(valid, listOf("under_1_year", "years_1_to_3"), "예비창업자 및 창업 3년 이내 기업")
        val cutShort = stage(valid, listOf("under_1_year", "years_1_to_3"), "업력 7년 이내 중소기업")
        val matched = stage(valid, listOf("under_1_year", "years_1_to_3", "years_3_to_7"), "업력 7년 이내 중소기업")

        assertEquals(listOf("stage"), EvidenceCheck.apply(withoutPre, body).failures)
        assertEquals(listOf("stage"), EvidenceCheck.apply(cutShort, body).failures)
        assertEquals(emptyList(), EvidenceCheck.apply(matched, body).failures)
    }

    @Test
    fun `미만·초과로 적힌 나이는 이웃 숫자로 적어도 근거로 인정한다`() {
        val body = "$ANALYSIS_BODY\n\n공고일 기준 40세 미만인 자"
        val upTo39 = with(valid, "age", "maxAge" to 39)
        val age = upTo39.conditions.age?.copy(evidence = "공고일 기준 40세 미만인 자")
        val under40 = upTo39.copy(conditions = upTo39.conditions.copy(age = age))

        assertEquals(emptyList(), EvidenceCheck.apply(under40, body).failures)
    }

    @Test
    fun `'26년 같은 연도 약칭은 더 긴 업력으로 읽지 않는다`() {
        val sevenYears = listOf("pre_founding", "under_1_year", "years_1_to_3", "years_3_to_7")
        val body = "$ANALYSIS_BODY\n\n(성장도약형) 창업 3년 이상 ~ 7년 미만 ※ 세부 입주기준은 '26년 중 수립 예정"

        assertEquals(
            emptyList(),
            EvidenceCheck.apply(stage(valid, sevenYears, "(성장도약형) 창업 3년 이상 ~ 7년 미만"), body).failures,
        )
    }

    @Test
    fun `위가 열린 업력 조건은 가장 낮은 단계의 하한 숫자로 확인한다`() {
        val body = "$ANALYSIS_BODY\n\n접수마감일 기준 창업 후 1년이상 경과한 기업"
        val openEnded =
            stage(valid, listOf("years_1_to_3", "years_3_to_7", "over_7_years"), "접수마감일 기준 창업 후 1년이상 경과한 기업")
        val wrongFloor = stage(valid, listOf("years_3_to_7", "over_7_years"), "접수마감일 기준 창업 후 1년이상 경과한 기업")

        assertEquals(emptyList(), EvidenceCheck.apply(openEnded, body).failures)
        assertEquals(listOf("stage"), EvidenceCheck.apply(wrongFloor, body).failures)
    }

    @Test
    fun `연락처가 든 근거는 보이지 않는다 - 조건은 모호함으로, 추가 확인은 근거만 뺀다`() {
        val body = "$ANALYSIS_BODY\n\n만 39세 이하 신청자는 담당자 032-890-8083으로 확인\n\n소득 확인 서류는 담당자 032-890-8083 문의"
        val age = with(valid, "age", "evidence" to "만 39세 이하 신청자는 담당자 032-890-8083으로 확인")
        val other =
            valid.copy(
                conditions =
                    valid.conditions.copy(
                        others = listOf(OtherCondition("소득", "소득 확인 서류 필요", "소득 확인 서류는 담당자 032-890-8083 문의")),
                    ),
            )

        val ageResult = EvidenceCheck.apply(age, body)
        val otherResult = EvidenceCheck.apply(other, body)

        assertEquals(
            ConditionStatus.AMBIGUOUS,
            ageResult.output.conditions.age
                ?.status,
        )
        assertEquals(1, otherResult.output.conditions.others.size)
        assertNull(
            otherResult.output.conditions.others
                .single()
                .evidence,
        )
        assertEquals(listOf("others[0].evidence"), otherResult.failures)
    }

    @Test
    fun `보호자 주소나 학교처럼 다른 길로도 지역 조건을 채울 수 있으면 근거가 앞에서 잘려도 모호함으로 바꾼다`() {
        val body = "$ANALYSIS_BODY\n\n[지역 거주] 공고일 기준 본인이나 그 보호자가 전남광주통합특별시 남구에 주민등록상 1년 이상 주소를 두고 있는 사람"
        val fromApplicant = region(valid, Region.JEONNAM_GWANGJU, "본인이나 그 보호자가 전남광주통합특별시 남구에 주민등록상 1년 이상 주소를 두고 있는 사람")
        val cutShort = region(valid, Region.JEONNAM_GWANGJU, "전남광주통합특별시 남구에 주민등록상 1년 이상 주소를 두고 있는 사람")

        assertEquals(listOf("region"), EvidenceCheck.apply(fromApplicant, body).failures)
        assertEquals(listOf("region"), EvidenceCheck.apply(cutShort, body).failures)
        val plain = "$ANALYSIS_BODY\n\n공고일 기준 서울특별시에 주민등록을 둔 청년"
        assertEquals(emptyList(), EvidenceCheck.apply(region(valid, Region.SEOUL, "서울특별시에 주민등록을 둔 청년"), plain).failures)
    }

    @Test
    fun `괄호 속 예외로 나이가 더 넓어지면 근거가 예외 앞에서 끝나도 모호함으로 바꾼다`() {
        val body = "$ANALYSIS_BODY\n\n○ 연령: 만 55세 이하(만 55세 이전 입학자는 만 59세까지)○ 신용: 연체자 제한"

        val result = EvidenceCheck.apply(age(valid, null, 55, "연령: 만 55세 이하"), body)

        assertEquals(listOf("age"), result.failures)
        assertEquals(
            ConditionStatus.AMBIGUOUS,
            result.output.conditions.age
                ?.status,
        )
        val extended = "$ANALYSIS_BODY\n\n만 39세 이하인 자(단, 군 복무자는 복무기간만큼 연장)"
        assertEquals(listOf("age"), EvidenceCheck.apply(age(valid, null, 39, "만 39세 이하인 자"), extended).failures)
        val ranged = "$ANALYSIS_BODY\n\n공고일 기준 만 19세 이상 34세 이하인 청년"
        assertEquals(emptyList(), EvidenceCheck.apply(age(valid, 19, 34, "만 19세 이상 34세 이하인 청년"), ranged).failures)
    }

    @Test
    fun `신규창업처럼 예비창업자가 들 수 있는 말이나 더 긴 업력 예외가 있으면 창업 단계를 모호함으로 바꾼다`() {
        val founding = "$ANALYSIS_BODY\n\n만18~45세의 청년(법인 제외) 중 신규창업 또는 업력 7년 미만의 사업자"
        val deepTech = "$ANALYSIS_BODY\n\n업력 7년 이내 스타트업 (초격차 분야 스타트업은 업력 10년 이내까지 신청 가능)"
        val sevenYears = listOf("under_1_year", "years_1_to_3", "years_3_to_7")

        assertEquals(listOf("stage"), EvidenceCheck.apply(stage(valid, sevenYears, "업력 7년 미만의 사업자"), founding).failures)
        assertEquals(listOf("stage"), EvidenceCheck.apply(stage(valid, sevenYears, "업력 7년 이내 스타트업"), deepTech).failures)
        val plain = "$ANALYSIS_BODY\n\n2026년 공고일 기준 업력 7년 이내 중소기업"
        assertEquals(emptyList(), EvidenceCheck.apply(stage(valid, sevenYears, "업력 7년 이내 중소기업"), plain).failures)
    }

    @Test
    fun `예비창업자만 허용으로 뽑았는데 근거 뒤에 기창업 집단이나 업력이 이어지면 창업 단계를 모호함으로 바꾼다`() {
        val joined = "$ANALYSIS_BODY\n\n○ 모집 대상: 경기도 내 예비창업자 및 스타트업 임직원"
        val withYears = "$ANALYSIS_BODY\n\n지원 대상: 예비창업자 또는 창업 3년 이내 기업"
        val preOnly = listOf("pre_founding")

        assertEquals(listOf("stage"), EvidenceCheck.apply(stage(valid, preOnly, "경기도 내 예비창업자"), joined).failures)
        assertEquals(listOf("stage"), EvidenceCheck.apply(stage(valid, preOnly, "지원 대상: 예비창업자"), withYears).failures)
        val unregistered = "$ANALYSIS_BODY\n\n신청 자격: 사업자 등록(개인, 법인)이 없는 예비창업자"
        assertEquals(
            emptyList(),
            EvidenceCheck.apply(stage(valid, preOnly, "사업자 등록(개인, 법인)이 없는 예비창업자"), unregistered).failures,
        )
    }

    @Test
    fun `소상공인이나 재창업자가 예비창업자와 함께 나오면 앞뒤 어느 쪽이든 예비창업자만 허용을 모호함으로 바꾼다`() {
        val preOnly = listOf("pre_founding")
        val after = "경기도 내 예비창업자 및 소상공인, 폐업자, 재창업자 등"
        val before = "전남광주통합특별시 내 소상공인 및 예비창업자"

        listOf(after, before).forEach { target ->
            val body = "$ANALYSIS_BODY\n\n[지원 대상] $target"
            assertEquals(listOf("stage"), EvidenceCheck.apply(stage(valid, preOnly, target), body).failures, target)
        }
    }

    @Test
    fun `일반인이나 누구나처럼 열린 대상이 예비창업자와 함께 나오면 예비창업자만 허용을 모호함으로 바꾼다`() {
        val preOnly = listOf("pre_founding")
        val open = "창업에 관심 있는 일반인 및 예비창업자"
        val body = "$ANALYSIS_BODY\n\n[지원 대상] $open"

        assertEquals(listOf("stage"), EvidenceCheck.apply(stage(valid, preOnly, open), body).failures)
        listOf("사업자 등록을 하지 않은 예비창업자", "주민등록상 서울시 거주 예비창업자", "서울시민인 예비창업자").forEach { narrow ->
            val plain = "$ANALYSIS_BODY\n\n[지원 대상] $narrow"
            assertEquals(emptyList(), EvidenceCheck.apply(stage(valid, preOnly, narrow), plain).failures, narrow)
        }
    }

    @Test
    fun `같은 시도를 말하는 다른 줄에 재학이나 부모 같은 다른 길이 있으면 근거 줄이 달라도 지역을 모호함으로 바꾼다`() {
        val purpose = "세종시 거주 다문화가정 또는 북한이탈주민 대상으로 장학금 지원"
        val body =
            "$ANALYSIS_BODY\n\n[서비스 목적]\n$purpose\n\n[특정 자격]\n" +
                "○ 세종시 관내 대학교 재학생 또는 공고일 기준 1년 이상 세종시 계속 거주자 (부/모 또는 본인)"

        assertEquals(listOf("region"), EvidenceCheck.apply(region(valid, Region.SEJONG, purpose), body).failures)
        val plain = "$ANALYSIS_BODY\n\n[서비스 목적]\n$purpose\n\n[특정 자격]\n○ 공고일 기준 1년 이상 세종시 계속 거주자"
        assertEquals(emptyList(), EvidenceCheck.apply(region(valid, Region.SEJONG, purpose), plain).failures)
    }

    @Test
    fun `조사나 괄호가 낀 예비창업자 문구도 찾아 예비창업자를 뺀 창업 단계는 모호함으로 바꾼다`() {
        val founded = listOf("under_1_year", "years_1_to_3")
        val preparing = "$ANALYSIS_BODY\n\n사업 개시일로부터 3년 미만인 기업 및 창업을 준비 중인 자"
        val planned = "$ANALYSIS_BODY\n\n창업(예정) 법인 또는 창업 3년 이내 법인"
        val unregistered = "$ANALYSIS_BODY\n\n창업 3년 이내 기업 또는 사업자 등록을 하지 않은 자"

        assertEquals(
            listOf("stage"),
            EvidenceCheck.apply(stage(valid, founded, "사업 개시일로부터 3년 미만인 기업 및 창업을 준비 중인 자"), preparing).failures,
        )
        assertEquals(
            listOf("stage"),
            EvidenceCheck.apply(stage(valid, founded, "창업(예정) 법인 또는 창업 3년 이내 법인"), planned).failures,
        )
        assertEquals(
            listOf("stage"),
            EvidenceCheck.apply(stage(valid, founded, "창업 3년 이내 기업 또는 사업자 등록을 하지 않은 자"), unregistered).failures,
        )
        val included = listOf("pre_founding", "under_1_year", "years_1_to_3")
        assertEquals(
            emptyList(),
            EvidenceCheck.apply(stage(valid, included, "사업 개시일로부터 3년 미만인 기업 및 창업을 준비 중인 자"), preparing).failures,
        )
    }

    @Test
    fun `여러 사람 중 한 명만 채우거나 다른 기준으로 대신할 수 있는 나이는 모호함으로 바꾼다`() {
        val coFounder = "$ANALYSIS_BODY\n\n대표자 또는 공동대표 중 1인이 만 39세 이하인 기업"
        val alternative = "$ANALYSIS_BODY\n\n대표자가 만 39세 이하이거나 청년 고용 비율 50% 이상인 기업"

        assertEquals(
            listOf("age"),
            EvidenceCheck.apply(age(valid, null, 39, "공동대표 중 1인이 만 39세 이하인 기업"), coFounder).failures,
        )
        assertEquals(listOf("age"), EvidenceCheck.apply(age(valid, null, 39, "대표자가 만 39세 이하"), alternative).failures)
        val single = "$ANALYSIS_BODY\n\n대표자가 만 39세 이하인 기업"
        assertEquals(emptyList(), EvidenceCheck.apply(age(valid, null, 39, "대표자가 만 39세 이하인 기업"), single).failures)
    }

    @Test
    fun `대출이라는 판단에 본문 근거가 없으면 모름으로 바꾼다`() {
        val claimed = valid.copy(attributes = valid.attributes.copy(newLoan = true, newLoanEvidence = "연 2% 저금리 융자 지원"))

        val result = EvidenceCheck.apply(claimed, ANALYSIS_BODY)

        assertEquals(listOf("newLoan"), result.failures)
        assertNull(result.output.attributes.newLoan)
        assertEquals(emptyList(), EvidenceCheck.apply(claimed, ANALYSIS_BODY + "\n연 2% 저금리 융자 지원").failures)
    }

    private fun with(
        output: AnalysisOutput,
        condition: String,
        change: Pair<String, Any>,
    ): AnalysisOutput {
        val tree = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        val node = tree.path("conditions").path(condition) as ObjectNode
        when (val value = change.second) {
            is Int -> node.put(change.first, value)
            else -> node.put(change.first, value.toString())
        }
        return AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2).also { check(it.summary == output.summary) }
    }

    private fun region(
        output: AnalysisOutput,
        region: Region,
        evidence: String,
    ) = region(output, listOf(region), evidence)

    private fun region(
        output: AnalysisOutput,
        regions: List<Region>,
        evidence: String,
    ): AnalysisOutput {
        val tree = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        val node = tree.path("conditions").path("region") as ObjectNode
        node.put("status", "specified").put("basis", "residence").put("evidence", evidence)
        node.putArray("regions").apply { regions.forEach { add(it.json()) } }
        return AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2).also { check(it.summary == output.summary) }
    }

    private fun age(
        output: AnalysisOutput,
        minAge: Int?,
        maxAge: Int?,
        evidence: String,
    ): AnalysisOutput {
        val tree = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        val node = tree.path("conditions").path("age") as ObjectNode
        node.put("status", "specified").put("evidence", evidence)
        if (minAge == null) node.putNull("minAge") else node.put("minAge", minAge)
        if (maxAge == null) node.putNull("maxAge") else node.put("maxAge", maxAge)
        return AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2).also { check(it.summary == output.summary) }
    }

    private fun stage(
        output: AnalysisOutput,
        allowed: List<String>,
        evidence: String,
    ): AnalysisOutput {
        val tree = TEST_JSON.readTree(fixture("llm/valid.json")) as ObjectNode
        val node = tree.path("conditions").path("stage") as ObjectNode
        node.put("evidence", evidence)
        node.putArray("allowed").apply { allowed.forEach { add(it) } }
        return AnalysisOutputs.parse(tree.toString(), TEST_JSON, 2).also { check(it.summary == output.summary) }
    }
}
