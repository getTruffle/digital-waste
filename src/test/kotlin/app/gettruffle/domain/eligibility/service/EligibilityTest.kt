package app.gettruffle.domain.eligibility.service

import app.gettruffle.domain.eligibility.dto.AgeBand
import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ApplicantProfile
import app.gettruffle.domain.eligibility.dto.ConditionKey
import app.gettruffle.domain.eligibility.dto.ConditionResult
import app.gettruffle.domain.eligibility.dto.ConditionResult.MATCH
import app.gettruffle.domain.eligibility.dto.ConditionResult.MISMATCH
import app.gettruffle.domain.eligibility.dto.ConditionResult.UNKNOWN
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.EligibilityResult
import app.gettruffle.domain.eligibility.dto.EvaluationFlags
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.MemberStatus
import app.gettruffle.domain.eligibility.dto.OtherCategory
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.RegionBasis
import app.gettruffle.domain.eligibility.dto.RegionCondition
import app.gettruffle.domain.eligibility.dto.StageCondition
import app.gettruffle.domain.eligibility.dto.StartupStage
import app.gettruffle.domain.eligibility.dto.Verdict
import app.gettruffle.support.TEST_JSON
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EligibilityTest {
    private val open = ConditionStatus.NOT_MENTIONED
    private val notLimited =
        ExtractedConditions(
            age = AgeCondition(open, provenance = Provenance.LLM),
            region = RegionCondition(open, provenance = Provenance.LLM),
            stage = StageCondition(open, provenance = Provenance.LLM),
        )
    private val member = ApplicantProfile(AgeBand.AGE_30_34, Region.SEOUL, StartupStage.YEARS_1_TO_3)
    private val upTo29 =
        AgeCondition(ConditionStatus.SPECIFIED, maxAge = 29, evidence = "만 29세 이하", provenance = Provenance.LLM)

    @Test
    fun `나이는 구간 전체가 범위 안이면 충족, 겹치지 않으면 불일치, 일부 겹치거나 하한 바로 아래면 확인 필요다`() {
        val table =
            listOf(
                Triple(AgeBand.AGE_30_34, null to 39, MATCH),
                Triple(AgeBand.AGE_35_39, null to 34, MISMATCH),
                Triple(AgeBand.AGE_35_39, null to 39, MATCH),
                Triple(AgeBand.AGE_20_24, 22 to null, UNKNOWN),
                Triple(AgeBand.AGE_14_19, 19 to 34, UNKNOWN),
                Triple(AgeBand.AGE_14_19, 20 to 34, UNKNOWN),
                Triple(AgeBand.AGE_30_34, 35 to null, UNKNOWN),
                Triple(AgeBand.AGE_25_29, 35 to null, MISMATCH),
                Triple(AgeBand.AGE_40_PLUS, 40 to null, MATCH),
                Triple(AgeBand.AGE_40_PLUS, null to 45, UNKNOWN),
                Triple(AgeBand.AGE_40_PLUS, null to 39, MISMATCH),
                Triple(AgeBand.AGE_25_29, 19 to 39, MATCH),
            )

        table.forEach { (band, range, expected) ->
            val age = AgeCondition(ConditionStatus.SPECIFIED, range.first, range.second, "근거", Provenance.LLM)
            val result = Eligibility.evaluate(notLimited.copy(age = age), null, member.copy(ageBand = band))
            assertEquals(expected, result.of(ConditionKey.AGE), "$band ${range.first}~${range.second}")
        }
    }

    @Test
    fun `지역은 근거로 확인된 거주 조건일 때만 불일치로 보고 사업장이거나 기준을 모르면 확인 필요다`() {
        data class Case(
            val home: Region,
            val regions: List<Region>,
            val basis: RegionBasis,
            val evidence: String,
            val subRegionOnly: Boolean,
            val expected: ConditionResult,
        )
        val table =
            listOf(
                Case(
                    Region.SEOUL,
                    listOf(Region.SEOUL, Region.GYEONGGI),
                    RegionBasis.RESIDENCE,
                    "서울·경기 거주자",
                    false,
                    MATCH,
                ),
                Case(Region.BUSAN, listOf(Region.SEOUL), RegionBasis.RESIDENCE, "서울에 주민등록을 둔 청년", false, MISMATCH),
                Case(Region.BUSAN, listOf(Region.SEOUL), RegionBasis.RESIDENCE, "서울 거주 또는 서울 소재 사업장", false, UNKNOWN),
                Case(Region.BUSAN, listOf(Region.SEOUL), RegionBasis.RESIDENCE, "서울 소재 대학 재학생", false, UNKNOWN),
                Case(
                    Region.BUSAN,
                    listOf(Region.GYEONGGI),
                    RegionBasis.RESIDENCE,
                    "주된 사무소 주소지가 경기도인 법인",
                    false,
                    UNKNOWN,
                ),
                Case(Region.BUSAN, listOf(Region.SEOUL), RegionBasis.BUSINESS_LOCATION, "서울 소재 기업", false, UNKNOWN),
                Case(Region.BUSAN, listOf(Region.SEOUL), RegionBasis.UNSPECIFIED, "서울 지역", false, UNKNOWN),
                Case(Region.SEOUL, listOf(Region.SEOUL), RegionBasis.RESIDENCE, "서울 강남구 거주자", true, UNKNOWN),
                Case(Region.BUSAN, listOf(Region.SEOUL), RegionBasis.RESIDENCE, "서울 강남구 거주자", true, MISMATCH),
                // The member runs a business (1-3 years), which may sit outside the province they live in.
                Case(
                    Region.JEONNAM_GWANGJU,
                    listOf(Region.JEONNAM_GWANGJU),
                    RegionBasis.BUSINESS_LOCATION,
                    "광주 소재",
                    false,
                    UNKNOWN,
                ),
            )

        table.forEach { case ->
            val region =
                RegionCondition(
                    ConditionStatus.SPECIFIED,
                    case.regions,
                    case.subRegionOnly,
                    case.basis,
                    case.evidence,
                    Provenance.LLM,
                )
            val result = Eligibility.evaluate(notLimited.copy(region = region), null, member.copy(region = case.home))
            assertEquals(case.expected, result.of(ConditionKey.REGION), case.toString())
        }
    }

    @Test
    fun `사업장 소재지 조건은 사업을 하고 있을 수 있는 회원에게 충족이 아니라 확인 필요다`() {
        val region =
            RegionCondition(
                ConditionStatus.SPECIFIED,
                listOf(Region.SEOUL),
                false,
                RegionBasis.BUSINESS_LOCATION,
                "서울 소재 기업",
                Provenance.LLM,
            )
        val conditions = notLimited.copy(region = region)

        val founded = Eligibility.evaluate(conditions, null, member)
        assertEquals(UNKNOWN, founded.of(ConditionKey.REGION))
        assertTrue(
            founded.reasons
                .single { it.condition == ConditionKey.REGION }
                .message
                .contains("사업장이 사는 곳과"),
        )
        assertEquals(UNKNOWN, Eligibility.evaluate(conditions, null, member.copy(stage = null)).of(ConditionKey.REGION))
        assertEquals(
            MATCH,
            Eligibility
                .evaluate(
                    conditions,
                    null,
                    member.copy(stage = StartupStage.PRE_FOUNDING),
                ).of(ConditionKey.REGION),
        )
    }

    @Test
    fun `사업 운영 중이라고 답한 회원과 사무소·법인을 말하는 인용은 사업장 기준처럼 확인 필요다`() {
        fun region(
            basis: RegionBasis,
            evidence: String,
            provenance: Provenance = Provenance.LLM,
        ) = notLimited.copy(
            region =
                RegionCondition(
                    ConditionStatus.SPECIFIED,
                    listOf(Region.SEOUL),
                    false,
                    basis,
                    evidence,
                    provenance,
                ),
        )
        val preFounder = member.copy(stage = StartupStage.PRE_FOUNDING)
        val runsOne = preFounder.copy(statuses = setOf(MemberStatus.BUSINESS_OWNER))

        val business = region(RegionBasis.BUSINESS_LOCATION, "서울 소재 기업")
        assertEquals(UNKNOWN, Eligibility.evaluate(business, null, runsOne).of(ConditionKey.REGION))
        assertEquals(MATCH, Eligibility.evaluate(business, null, preFounder).of(ConditionKey.REGION))

        // Read as residence, but the quote is about where the company's office is.
        val office = region(RegionBasis.RESIDENCE, "주된 사무소 주소지가 서울인 법인")
        val officeResult = Eligibility.evaluate(office, null, member)
        assertEquals(UNKNOWN, officeResult.of(ConditionKey.REGION))
        assertTrue(
            officeResult.reasons
                .single { it.condition == ConditionKey.REGION }
                .message
                .contains("사업장 소재지 기준일 수 있음"),
        )
        assertEquals(MATCH, Eligibility.evaluate(office, null, preFounder).of(ConditionKey.REGION))
        assertEquals(
            UNKNOWN,
            Eligibility.evaluate(region(RegionBasis.UNSPECIFIED, "서울 소재 기업"), null, member).of(ConditionKey.REGION),
        )
        // A plain region with no office word, and a source region whose agency name has one, stay as they were.
        assertEquals(
            MATCH,
            Eligibility.evaluate(region(RegionBasis.UNSPECIFIED, "서울 지역 청년"), null, member).of(ConditionKey.REGION),
        )
        assertEquals(
            MATCH,
            Eligibility
                .evaluate(
                    region(RegionBasis.UNSPECIFIED, "보조금24 소관기관(시도): 서울특별시 사무소", Provenance.SOURCE),
                    null,
                    member,
                ).of(ConditionKey.REGION),
        )
    }

    @Test
    fun `창업 단계는 허용 단계에 있으면 충족, 없으면 불일치다`() {
        val stage =
            StageCondition(
                ConditionStatus.SPECIFIED,
                listOf(StartupStage.PRE_FOUNDING, StartupStage.UNDER_1_YEAR),
                "근거",
                Provenance.LLM,
            )

        assertEquals(
            MATCH,
            Eligibility
                .evaluate(
                    notLimited.copy(stage = stage),
                    null,
                    member.copy(stage = StartupStage.UNDER_1_YEAR),
                ).of(ConditionKey.STAGE),
        )
        assertEquals(
            MISMATCH,
            Eligibility.evaluate(notLimited.copy(stage = stage), null, member).of(ConditionKey.STAGE),
        )
    }

    @Test
    fun `프로필 값이 없거나 조건이 모호하거나 값을 읽지 못하면 확인 필요다`() {
        val age = AgeCondition(ConditionStatus.SPECIFIED, maxAge = 39, evidence = "근거", provenance = Provenance.LLM)
        val ambiguous =
            notLimited.copy(
                region = RegionCondition(ConditionStatus.AMBIGUOUS, provenance = Provenance.LLM),
            )
        val empty =
            notLimited.copy(
                region = RegionCondition(ConditionStatus.SPECIFIED, emptyList(), provenance = Provenance.LLM),
            )

        assertEquals(
            UNKNOWN,
            Eligibility.evaluate(notLimited.copy(age = age), null, ApplicantProfile()).of(ConditionKey.AGE),
        )
        assertEquals(UNKNOWN, Eligibility.evaluate(ambiguous, null, member).of(ConditionKey.REGION))
        assertEquals("지역: 조건을 자동으로 확인하지 못함 → 확인 필요", Eligibility.evaluate(ambiguous, null, member).reasons[1].message)
        assertEquals(UNKNOWN, Eligibility.evaluate(empty, null, member).of(ConditionKey.REGION))
        assertEquals(Verdict.ELIGIBLE, Eligibility.evaluate(notLimited, null, member).verdict)
    }

    @Test
    fun `본문이 잘렸거나 개요뿐이거나 바뀌기 전 공고면 언급 없음도 불일치도 확인 필요다`() {
        val incomplete = EvaluationFlags(textIncomplete = true)

        val overview = Eligibility.evaluate(notLimited, null, member, incomplete)
        assertEquals(listOf(UNKNOWN, UNKNOWN, UNKNOWN), overview.reasons.map { it.result })
        assertEquals(
            Verdict.NEEDS_CHECK,
            Eligibility.evaluate(notLimited.copy(age = upTo29), null, member, incomplete).verdict,
        )
        assertEquals(
            Verdict.NEEDS_CHECK,
            Eligibility
                .evaluate(
                    notLimited.copy(age = upTo29),
                    null,
                    member,
                    EvaluationFlags(textOutdated = true),
                ).verdict,
        )
        assertEquals(Verdict.INELIGIBLE, Eligibility.evaluate(notLimited.copy(age = upTo29), null, member).verdict)

        // Outdated text decides nothing either way: a limit added since, or a narrower one, would not show.
        val outdated = EvaluationFlags(textOutdated = true)
        val silent = Eligibility.evaluate(notLimited, null, member, outdated)
        assertEquals(listOf(UNKNOWN, UNKNOWN, UNKNOWN), silent.reasons.map { it.result })
        assertEquals(Verdict.NEEDS_CHECK, silent.verdict)
        val upTo39 = upTo29.copy(maxAge = 39, evidence = "만 39세 이하")
        assertEquals(
            UNKNOWN,
            Eligibility.evaluate(notLimited.copy(age = upTo39), null, member, outdated).of(ConditionKey.AGE),
        )
        assertEquals(MATCH, Eligibility.evaluate(notLimited.copy(age = upTo39), null, member).of(ConditionKey.AGE))
    }

    @Test
    fun `원문 문장으로 확인하지 못해 빠진 추가 조건이 있으면 확인 필요다`() {
        val dropped = Eligibility.evaluate(notLimited, null, member, EvaluationFlags(unverifiedRequirements = true))

        assertEquals(Verdict.NEEDS_CHECK, dropped.verdict)
        assertTrue(
            dropped.reasons
                .single { it.condition == ConditionKey.REQUIREMENT }
                .message
                .contains("확인하지 못한"),
        )
        assertEquals(Verdict.ELIGIBLE, Eligibility.evaluate(notLimited, null, member).verdict)
        val both =
            Eligibility.evaluate(
                notLimited,
                null,
                member,
                EvaluationFlags(requirements = listOf(OtherCategory.INCOME), unverifiedRequirements = true),
            )
        assertEquals(1, both.reasons.count { it.condition == ConditionKey.REQUIREMENT })
    }

    @Test
    fun `출처 값만으로는 불가가 되지 않고 출처와 본문이 엇갈리면 확인 필요다`() {
        val allowsPre =
            StageCondition(
                ConditionStatus.SPECIFIED,
                listOf(StartupStage.PRE_FOUNDING),
                "K-Startup 업력 체크 항목: 예비창업자",
                Provenance.SOURCE,
            )
        val allowsMember =
            StageCondition(ConditionStatus.SPECIFIED, listOf(StartupStage.YEARS_1_TO_3), "근거", Provenance.LLM)
        val textPre = StageCondition(ConditionStatus.SPECIFIED, listOf(StartupStage.PRE_FOUNDING), "근거", Provenance.LLM)
        val source = ExtractedConditions(stage = allowsPre)
        val sourceMember =
            ExtractedConditions(
                stage = allowsMember.copy(provenance = Provenance.SOURCE, evidence = "K-Startup 업력 체크 항목: 2년미만,3년미만"),
            )

        assertEquals(UNKNOWN, Eligibility.evaluate(null, source, member).of(ConditionKey.STAGE))
        assertEquals(MATCH, Eligibility.evaluate(null, sourceMember, member).of(ConditionKey.STAGE))
        assertEquals(
            UNKNOWN,
            Eligibility.evaluate(notLimited.copy(stage = textPre), sourceMember, member).of(ConditionKey.STAGE),
        )
        assertEquals(UNKNOWN, Eligibility.evaluate(notLimited, source, member).of(ConditionKey.STAGE))
        assertEquals(
            MISMATCH,
            Eligibility.evaluate(notLimited.copy(stage = textPre), source, member).of(ConditionKey.STAGE),
        )
        assertEquals(
            MATCH,
            Eligibility.evaluate(notLimited.copy(stage = allowsMember), sourceMember, member).of(ConditionKey.STAGE),
        )
    }

    @Test
    fun `출처 지역은 본문에 지역 제한이 없을 때만 쓰여 다른 시도는 확인 필요가 되고 본문의 검증된 거주 조건은 그대로 둔다`() {
        val sourceJeonnam =
            ExtractedConditions(
                region =
                    RegionCondition(
                        ConditionStatus.SPECIFIED,
                        listOf(Region.JEONNAM_GWANGJU),
                        evidence = "온통청년 지역 코드: 전남광주통합특별시",
                        provenance = Provenance.SOURCE,
                    ),
            )
        val sourceGokseong = sourceJeonnam.copy(region = sourceJeonnam.region?.copy(subRegionOnly = true))
        val jeonnamMember = member.copy(region = Region.JEONNAM_GWANGJU)

        // The text states no region: outsiders are no longer told "eligible", insiders still are.
        assertEquals(Verdict.NEEDS_CHECK, Eligibility.evaluate(notLimited, sourceJeonnam, member).verdict)
        assertEquals(UNKNOWN, Eligibility.evaluate(notLimited, sourceJeonnam, member).of(ConditionKey.REGION))
        assertEquals(MATCH, Eligibility.evaluate(notLimited, sourceJeonnam, jeonnamMember).of(ConditionKey.REGION))
        // Only some districts are listed, so a resident elsewhere in the province is a check.
        assertEquals(UNKNOWN, Eligibility.evaluate(notLimited, sourceGokseong, jeonnamMember).of(ConditionKey.REGION))

        // A verified residence limit in the text keeps its clear answer.
        val daeguResidence =
            RegionCondition(
                ConditionStatus.SPECIFIED,
                listOf(Region.DAEGU),
                basis = RegionBasis.RESIDENCE,
                evidence = "19 ~ 39세 대구시 거주 무주택 청년",
                provenance = Provenance.LLM,
            )
        val sourceDaegu =
            ExtractedConditions(
                region = sourceJeonnam.region?.copy(regions = listOf(Region.DAEGU), evidence = "온통청년 지역 코드: 대구광역시"),
            )
        val result = Eligibility.evaluate(notLimited.copy(region = daeguResidence), sourceDaegu, member)
        assertEquals(MISMATCH, result.of(ConditionKey.REGION))
        assertEquals(Verdict.INELIGIBLE, result.verdict)
    }

    @Test
    fun `출처 나이는 본문에 나이가 없을 때 쓰이고, 본문 나이가 불가여도 출처 나이가 받아 주면 확인 필요다`() {
        val sourceUpTo30 =
            ExtractedConditions(
                age = AgeCondition(ConditionStatus.SPECIFIED, 6, 30, "보조금24 지원 대상 나이: 6~30세", Provenance.SOURCE),
            )
        val forty = member.copy(ageBand = AgeBand.AGE_40_PLUS)

        // The text says nothing about age: the source alone never rules out, but no longer reads as open.
        assertEquals(UNKNOWN, Eligibility.evaluate(notLimited, sourceUpTo30, member).of(ConditionKey.AGE))
        // The text says "39 or under" but the source admits up to 45: the two disagree, so a forty-year-old is a check.
        val sourceUpTo45 =
            ExtractedConditions(
                age = AgeCondition(ConditionStatus.SPECIFIED, 19, 45, "보조금24 지원 대상 나이: 19~45세", Provenance.SOURCE),
            )
        val upTo39 =
            AgeCondition(ConditionStatus.SPECIFIED, maxAge = 39, evidence = "만 39세 이하", provenance = Provenance.LLM)
        val disputed = Eligibility.evaluate(notLimited.copy(age = upTo39), sourceUpTo45, forty).reasons[0]
        assertEquals(UNKNOWN, disputed.result)
        assertEquals("나이: 공고 본문과 출처의 나이 조건이 다름 → 확인 필요", disputed.message)
        // Both rule the member out ("18-34" in the text, "18-39" at the source): still ineligible.
        val sourceUpTo39 =
            ExtractedConditions(
                age = AgeCondition(ConditionStatus.SPECIFIED, 18, 39, "온통청년 지원 대상 나이: 18~39세", Provenance.SOURCE),
            )
        val upTo34 =
            AgeCondition(ConditionStatus.SPECIFIED, 18, 34, "18~34세 청년임차인", Provenance.LLM)
        assertEquals(
            MISMATCH,
            Eligibility.evaluate(notLimited.copy(age = upTo34), sourceUpTo39, forty).of(ConditionKey.AGE),
        )
        val late30s = member.copy(ageBand = AgeBand.AGE_35_39)
        assertEquals(
            UNKNOWN,
            Eligibility.evaluate(notLimited.copy(age = upTo34), sourceUpTo39, late30s).of(ConditionKey.AGE),
        )
        // Without a source age the verified text still decides.
        assertEquals(MISMATCH, Eligibility.evaluate(notLimited.copy(age = upTo34), null, late30s).of(ConditionKey.AGE))
    }

    @Test
    fun `판정 이유는 모호한 쪽의 이유를 쓰고 같은 결과면 출처의 구체적 조건을 쓴다`() {
        val ambiguous = notLimited.copy(stage = StageCondition(ConditionStatus.AMBIGUOUS, provenance = Provenance.LLM))
        val sourceMember =
            ExtractedConditions(
                stage =
                    StageCondition(
                        ConditionStatus.SPECIFIED,
                        listOf(StartupStage.YEARS_1_TO_3),
                        "K-Startup 업력 체크 항목: 2년미만,3년미만",
                        Provenance.SOURCE,
                    ),
            )

        assertEquals(
            "창업 단계: 조건을 자동으로 확인하지 못함 → 확인 필요",
            Eligibility.evaluate(ambiguous, sourceMember, member).reasons[2].message,
        )
        val agreed = Eligibility.evaluate(notLimited, sourceMember, member).reasons[2]
        assertEquals("창업 단계: 공고 '창업 1년 이상 3년 미만' · 회원님 창업 1년 이상 3년 미만 → 충족", agreed.message)
        assertEquals("K-Startup 업력 체크 항목: 2년미만,3년미만", agreed.evidence)
        assertEquals(Provenance.SOURCE, agreed.provenance)
        assertEquals(Provenance.LLM, Eligibility.evaluate(ambiguous, sourceMember, member).reasons[2].provenance)
        assertEquals(null, Eligibility.evaluate(null, null, member).reasons[2].provenance)
        assertEquals("나이: 공고 본문에 명시된 제한 없음 → 충족", Eligibility.evaluate(notLimited, null, member).reasons[0].message)
    }

    @Test
    fun `불일치가 하나라도 있으면 불가, 확인 필요가 있으면 확인 필요이고 분석 전이면 모두 확인 필요다`() {
        assertEquals(Verdict.INELIGIBLE, Eligibility.evaluate(notLimited.copy(age = upTo29), null, member).verdict)
        val notAnalyzed = Eligibility.evaluate(null, null, member)
        assertEquals(Verdict.NEEDS_CHECK, notAnalyzed.verdict)
        assertEquals("나이: 아직 AI 분석 전 → 확인 필요", notAnalyzed.reasons.first().message)
    }

    @Test
    fun `기타 조건은 등급을 바꾸지 않고 추가 확인 건수로 센다`() {
        val withIncome = notLimited.copy(others = listOf(OtherCondition("소득", "중위소득 150% 이하", "근거")))

        val result = Eligibility.evaluate(withIncome, null, member)

        assertEquals(Verdict.ELIGIBLE, result.verdict)
        assertEquals(1, result.additionalCheckCount)
    }

    @Test
    fun `사업자·기관이 신청하는 공고는 최소 확인 필요이고 나이 불일치는 채용 대상일 수 있어 확인 필요다`() {
        val organizationOnly = EvaluationFlags(organizationOnly = true)
        val stage = StageCondition(ConditionStatus.SPECIFIED, listOf(StartupStage.PRE_FOUNDING), "근거", Provenance.LLM)

        val capped = Eligibility.evaluate(notLimited, null, member, organizationOnly)

        assertEquals(Verdict.NEEDS_CHECK, capped.verdict)
        assertEquals(UNKNOWN, capped.of(ConditionKey.APPLICANT))
        assertEquals(
            UNKNOWN,
            Eligibility.evaluate(notLimited.copy(age = upTo29), null, member, organizationOnly).of(ConditionKey.AGE),
        )
        assertEquals(
            Verdict.INELIGIBLE,
            Eligibility.evaluate(notLimited.copy(stage = stage), null, member, organizationOnly).verdict,
        )
    }

    @Test
    fun `학생 프로필 전에는 장학금이 모두 충족이어도 확인 필요다`() {
        val scholarship = Eligibility.evaluate(notLimited, null, member, EvaluationFlags(studentOnly = true))

        assertEquals(Verdict.NEEDS_CHECK, scholarship.verdict)
        assertEquals(UNKNOWN, scholarship.of(ConditionKey.STUDENT))
    }

    @Test
    fun `판정 이유는 공고 조건과 회원 값을 한 줄로 쓰고 근거와 엔진 버전을 함께 준다`() {
        val age =
            AgeCondition(
                ConditionStatus.SPECIFIED,
                maxAge = 39,
                evidence = "공고일 기준 만 39세 이하인 자",
                provenance = Provenance.LLM,
            )
        val region =
            RegionCondition(
                ConditionStatus.SPECIFIED,
                listOf(Region.GYEONGGI),
                basis = RegionBasis.BUSINESS_LOCATION,
                evidence = "경기도 소재 기업",
                provenance = Provenance.LLM,
            )

        val result = Eligibility.evaluate(notLimited.copy(age = age, region = region), null, member)

        assertEquals("나이: 공고 '만 39세 이하' · 회원님 30~34세 → 충족", result.reasons[0].message)
        assertEquals("공고일 기준 만 39세 이하인 자", result.reasons[0].evidence)
        assertEquals("지역: 공고 '경기 사업장 소재' · 회원님 거주 서울 (사업장 소재지 기준) → 확인 필요", result.reasons[1].message)
        assertEquals(Eligibility.VERSION, result.engineVersion)
    }

    private fun EligibilityResult.of(key: ConditionKey) = reasons.single { it.condition == key }.result

    @Test
    fun `군 복무·소득 같은 핵심 추가 조건이 있으면 지원 가능이 아니라 확인 필요다`() {
        val core = EvaluationFlags(requirements = listOf(OtherCategory.MILITARY, OtherCategory.INCOME))

        val result = Eligibility.evaluate(notLimited, null, member, core)

        assertEquals(Verdict.NEEDS_CHECK, result.verdict)
        assertEquals("추가 조건: 군 복무·소득·재산 조건이 있음 → 본인이 해당하는지 확인 필요", result.reasons.last().message)
        assertEquals(Verdict.ELIGIBLE, Eligibility.evaluate(notLimited, null, member).verdict)
    }

    @Test
    fun `종류가 없는 이전 분석의 추가 조건은 이름과 설명의 낱말로 종류를 읽는다`() {
        assertEquals(OtherCategory.MILITARY, OtherCondition("대상", "군 복무 중인 병", null).resolvedCategory())
        assertEquals(OtherCategory.INCOME, OtherCondition("소득", "중위소득 150% 이하", null).resolvedCategory())
        assertEquals(OtherCategory.EMPLOYMENT, OtherCondition("취업 상태", "미취업 청년", null).resolvedCategory())
        assertEquals(OtherCategory.OTHER, OtherCondition("중복 수혜", "타 사업 중복 지원 불가", null).resolvedCategory())
        assertEquals(
            OtherCategory.OTHER,
            OtherCondition("대상", "군 복무 중인 병", null, OtherCategory.OTHER).resolvedCategory(),
        )
        // An exception is an explanation, and "out of school" is a group rather than a student.
        assertEquals(OtherCategory.OTHER, OtherCondition("나이 예외", "군 복무자는 복무 기간만큼 연장", null).resolvedCategory())
        assertEquals(OtherCategory.SPECIAL_GROUP, OtherCondition("대상", "학교 밖 청소년", null).resolvedCategory())
        // Stored before kinds existed: the key is absent altogether.
        val stored = """{"label":"소득","description":"중위소득 150% 이하","evidence":null}"""
        assertEquals(null, TEST_JSON.readValue(stored, OtherCondition::class.java).category)
    }

    @Test
    fun `추가 조건은 저장했다 읽어도 같고 계산한 종류는 저장하지 않는다`() {
        val conditions =
            notLimited.copy(
                others = listOf(OtherCondition("소득", "중위소득 150% 이하", "중위소득 150% 이하인 자", OtherCategory.INCOME)),
            )

        val stored = TEST_JSON.writeValueAsString(conditions)

        assertEquals(conditions, TEST_JSON.readValue(stored, ExtractedConditions::class.java))
        assertFalse("resolvedCategory" in stored)
        assertTrue("\"category\":\"income\"" in stored)
    }

    @Test
    fun `창업 계획이 없는 회원에게 창업 단계를 정한 공고는 불가가 아니라 확인 필요다`() {
        val foundersOnly =
            notLimited.copy(
                stage =
                    StageCondition(
                        ConditionStatus.SPECIFIED,
                        listOf(StartupStage.UNDER_1_YEAR, StartupStage.YEARS_1_TO_3),
                        "창업 3년 이내 기업",
                        Provenance.LLM,
                    ),
            )
        val noPlan = member.copy(stage = StartupStage.NONE)

        assertEquals(UNKNOWN, Eligibility.evaluate(foundersOnly, null, noPlan).of(ConditionKey.STAGE))
        assertEquals(MATCH, Eligibility.evaluate(notLimited, null, noPlan).of(ConditionKey.STAGE))
    }
}
