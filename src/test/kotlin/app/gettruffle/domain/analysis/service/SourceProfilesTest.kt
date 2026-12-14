package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.LinkKind
import app.gettruffle.domain.announcement.dto.PeriodType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileDraft
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.dto.SectionKey
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.ingestion.client.ScholarshipDataset
import app.gettruffle.domain.ingestion.client.YouthCenterNormalizer
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.bizinfoBatch
import app.gettruffle.support.bizinfoEventBatch
import app.gettruffle.support.fixture
import app.gettruffle.support.gov24Batch
import app.gettruffle.support.kStartupBatch
import app.gettruffle.support.scholarshipBatch
import app.gettruffle.support.socialEnterpriseBatch
import app.gettruffle.support.subsidyBatch
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SourceProfilesTest {
    private val kStartup = kStartupBatch("kstartup/announcements-open-all.json").drafts
    private val bizinfo = bizinfoBatch("bizinfo/announcements-all.json").drafts
    private val events = bizinfoEventBatch("bizinfo-event/events-page1.json").drafts
    private val scholarships =
        scholarshipBatch(
            ScholarshipDataset.UNIVERSITY,
            "scholarship/university-page1.json",
            "scholarship/university-page2.json",
        ).drafts + scholarshipBatch(ScholarshipDataset.HIGH_SCHOOL, "scholarship/high-school-page1.json").drafts
    private val overseas = scholarshipBatch(ScholarshipDataset.OVERSEAS, "scholarship/overseas-page1.json").drafts
    private val gov24 = gov24Batch().drafts
    private val socialEnterprise = socialEnterpriseBatch("social-enterprise/announcements-page1.json").drafts
    private val subsidy = subsidyBatch("subsidy/updated-20261007.json", "subsidy/updated-20261118.json").drafts
    private val youthCenter =
        TEST_JSON
            .readTree(fixture("youth-center/policies-page1.json"))
            .path("result")
            .path("youthPolicyList")
            .toList()
            .map { YouthCenterNormalizer.normalize(it, TEST_JSON) }

    @Test
    fun `모든 출처의 저장된 응답이 공통 서식으로 빠짐없이 옮겨진다`() {
        val all =
            kStartup + bizinfo + events + scholarships + overseas + gov24 + socialEnterprise + subsidy + youthCenter
        val vocabulary = InterestField.entries.map { it.json() }.toSet()

        val drafts = all.map { build(it) }

        assertEquals(all.size, drafts.size)
        assertTrue(drafts.all { vocabulary.containsAll(it.interestFields) })
        assertTrue(drafts.all { it.conditions["schemaVersion"] == 1 })
        assertTrue(drafts.all { it.sections.isNotEmpty() })
    }

    @Test
    fun `K-Startup은 신청 대상·분류를 옮기고 지원 지역은 노출 지역으로만 둔다`() {
        val draft = build(kStartup.byId("179986"))

        assertEquals(AnnouncementKind.SUPPORT_PROGRAM, draft.kind)
        assertEquals(ApplicantType.BOTH, draft.applicantType)
        assertEquals(listOf("facility_incubation"), draft.interestFields)
        assertEquals(listOf(Place("nationwide", PlaceBasis.COVERAGE)), draft.places)
        assertEquals(PeriodType.DATED, draft.periodType)
        assertNull(draft.conditions["age"])
        assertNull(draft.conditions["region"])
        // The 10-year bucket only partly covers the last stage, so the stage stays unknown.
        assertNull(draft.conditions["stage"])
    }

    @Test
    fun `K-Startup 지원 지역과 나이 구간은 본문과 어긋날 수 있어 조건으로 옮기지 않는다`() {
        // A Daegu cohort listed under the organiser's Seoul seat.
        val daegu = build(kStartup.byId("179828"))
        assertEquals(listOf(Place("seoul", PlaceBasis.COVERAGE)), daegu.places)
        assertNull(daegu.conditions["region"])

        // Every age bucket ticked and listed nationwide, while the text asks for 40-and-over Gyeonggi residents.
        val midlife = build(kStartup.byId("177922"))
        assertNull(midlife.conditions["age"])
        assertNull(midlife.conditions["region"])

        assertTrue(kStartup.map { build(it) }.all { it.conditions["age"] == null && it.conditions["region"] == null })
    }

    @Test
    fun `K-Startup 업력 구간이 단계와 맞으면 허용 단계로, 일부만 걸치면 비워 둔다`() {
        val seoul = build(kStartup.byId("179975"))
        assertEquals(listOf("pre_founding", "under_1_year", "years_1_to_3"), condition(seoul, "stage")["allowed"])
        assertEquals("specified", condition(seoul, "stage")["status"])
        assertEquals("source", condition(seoul, "stage")["provenance"])

        val incheon = build(kStartup.byId("179935"))
        assertEquals(ApplicantType.INDIVIDUAL, incheon.applicantType)
        assertEquals(listOf("pre_founding"), condition(incheon, "stage")["allowed"])

        assertNull(build(kStartup.byId("179983")).conditions["stage"])
        assertEquals(AnnouncementKind.EVENT, build(kStartup.byId("179950")).kind)
        assertNull(build(kStartup.byId("179985")).conditions["age"])
    }

    @Test
    fun `기업마당은 분야를 관심 분야로, 모든 시도 해시태그를 전국으로 옮긴다`() {
        val drafts = bizinfo.map { build(it) }

        assertTrue(drafts.all { it.kind == AnnouncementKind.SUPPORT_PROGRAM })
        assertTrue(drafts.any { it.places == listOf(Place("nationwide", PlaceBasis.COVERAGE)) })
        assertTrue(drafts.all { draft -> draft.places.all { it.basis == PlaceBasis.COVERAGE } })
        assertTrue(drafts.none { it.applicantType == ApplicantType.INDIVIDUAL })
        assertTrue(drafts.all { it.conditions["age"] == null })
        // Region tags are the one source condition; a nationwide announcement has none.
        assertTrue(
            drafts.filter { it.places == listOf(Place("nationwide", PlaceBasis.COVERAGE)) }.all {
                it.conditions["region"] == null
            },
        )
        val export = bizinfo.first { it.category == "수출" }
        assertTrue("global" in build(export).interestFields)
    }

    @Test
    fun `행사정보는 행사로, 제목의 지역 표시는 노출 지역으로, 개최지는 표시만, 행사일로 닫은 마감은 행사일 기준으로 둔다`() {
        val drafts = events.map { build(it) }

        assertTrue(drafts.all { it.kind == AnnouncementKind.EVENT && "event_network" in it.interestFields })
        assertTrue(drafts.all { draft -> draft.places.any { it.basis == PlaceBasis.VENUE } })
        assertTrue(
            drafts.all { draft ->
                draft.regions == draft.places.filter { it.basis == PlaceBasis.COVERAGE }.map { it.region }
            },
        )
        // Listed as nationwide though most are held in one or two provinces.
        val nationwide = events.filter { it.title.startsWith("[전국]") }.map { build(it) }
        assertEquals(42, nationwide.size)
        assertTrue(nationwide.all { it.regions == listOf("nationwide") })
        assertEquals(
            listOf("seoul", "incheon", "gyeonggi"),
            build(events.single { it.title.startsWith("[서울ㆍ인천ㆍ경기]") }).regions,
        )
        assertTrue(events.filter { it.title.startsWith("[비수도권]") }.all { build(it).regions.isEmpty() })
        assertEquals(PeriodType.EVENT_BASED, build(events.byId("EVEN_000000000069977")).periodType)
        assertEquals(PeriodType.DATED, build(events.byId("EVEN_000000000069976")).periodType)
        assertEquals(PeriodType.ROLLING, build(events.byId("EVEN_000000000069206")).periodType)
    }

    @Test
    fun `장학금은 데이터셋 링크이고 대출만 대출로 표시하며 해외유학은 날짜 없음이다`() {
        val drafts = scholarships.map { it to build(it) }
        val loans = drafts.filter { (_, draft) -> draft.loan }.map { (original, _) -> original.title }

        assertTrue(
            drafts.all { (_, draft) ->
                draft.kind == AnnouncementKind.SCHOLARSHIP &&
                    draft.linkKind == LinkKind.DATASET
            },
        )
        assertTrue(drafts.all { (_, draft) -> draft.applicantType == ApplicantType.INDIVIDUAL })
        assertEquals(7, loans.size)
        assertTrue("일반 상환 학자금대출" in loans && "대여학자금" in loans)
        assertTrue(loans.none { "이자" in it || "연체" in it || "상환지원" in it })
        assertTrue(drafts.filter { (_, draft) -> draft.loan }.all { (_, draft) -> "loan" in draft.interestFields })
        assertTrue(overseas.map { build(it) }.all { it.periodType == PeriodType.UNDATED })
    }

    @Test
    fun `보조금24는 상시 서비스이고 사용자 구분으로 신청 주체를, 지원유형으로 대출을 정한다`() {
        val fund = build(gov24.byId("142000000099"))
        assertEquals(AnnouncementKind.PUBLIC_SERVICE, fund.kind)
        assertEquals(ApplicantType.ORGANIZATION, fund.applicantType)
        assertTrue(fund.loan)
        assertEquals(listOf("commercialization", "loan", "youth_jobs"), fund.interestFields.sorted())
        assertEquals(emptyList(), fund.places)

        val counselling = build(gov24.byId("135200005045"))
        assertEquals(ApplicantType.INDIVIDUAL, counselling.applicantType)
        // 0~120 is the portal default, not a statement that anyone may apply; a real limit becomes a source age.
        gov24.forEach { draft ->
            val ages = draft.sourceHints["지원조건"] as? Map<*, *>
            val min = ages?.get("JA0110")?.toString()?.toIntOrNull() ?: 0
            val max = ages?.get("JA0111")?.toString()?.toIntOrNull() ?: 120
            val limited =
                (min in 1 until 120 || max in 1 until 120) && !(min in 1 until 120 && max in 1 until 120 && min > max)
            assertEquals(limited, build(draft).conditions["age"] != null, draft.externalId)
        }
        assertTrue(gov24.any { build(it).conditions["age"] != null })
    }

    @Test
    fun `대출 표시는 새로 돈을 빌리게 되는 공고이고 학자금 이자·보증료·보험·평가 지원은 아니다`() {
        val template = input(bizinfo.first())

        fun loan(title: String) = SourceProfiles.build(template.copy(title = title), TEST_JSON).loan

        listOf(
            "[강원] 2026년 청년창업자금 무이자 대출지원 사업시행 변경 공고",
            "[경기] 화성시 2026년 중소기업 특례보증 지원계획 공고",
            "[충북] 2026년 사회적기업 육성자금 이차보전금 지원계획 공고",
            "[경기] 안양시 2026년 소상공인 이자차액 보전금 지원계획 공고",
            "2026년 중소기업 정책자금 융자계획 변경 공고",
            "[서울] 서초구 2026년 시중은행 협력자금 대출이자 지원 계획 공고",
            "[충북] 충주시 2026년 2차 소상공인 이자비용 지원사업 공고",
            "주택금융공사 월세자금보증",
        ).forEach { assertTrue(loan(it), it) }
        listOf(
            "2026년 투ㆍ융자 연계 기술개발사업 지원계획 수정 공고(스케일업 팁스ㆍ글로벌 팁스ㆍ딥테크 챌린지 프로젝트)",
            "[경남] 2026년 소상공인 상생보험 지원사업 (경남 민생회복대출 안심보험) 가입 희망자 모집 연장 공고",
            "2026년 IP담보대출연계 지식재산평가지원사업 변경 공고",
            "[강원] 속초시 2026년 소상공인 특례보증 수수료 지원 사업 공고",
            "[광주] 2026년 평동산업단지 중소기업 보증료 지원사업 공고",
            "[충남] 2026년 보증기업 위기극복 패키지 지원사업 모집 공고",
            "2026년 판교테크노밸리 입주기업 임대보증금 지원사업",
            "학자금대출 장기연체자 지원사업",
            "청년대학생 학자금대출  이자지원 장학금",
            "2026년 방사선 기술 IP보증연계 지식재산평가 지원사업 공고",
            "경기신용보증재단 소상공인 경영 컨설팅 지원",
            "전세보증금 반환보증 가입 지원",
        ).forEach { assertFalse(loan(it), it) }
    }

    @Test
    fun `보조금24 지방 기관은 기관 이름의 시도를 수행기관 소재지로 둔다`() {
        val local =
            input(gov24.byId("142000000099")).let {
                it.copy(organization = "서울특별시 강남구", sourceHints = it.sourceHints + ("소관기관유형" to "시군구"))
            }

        assertEquals(listOf(Place("seoul", PlaceBasis.AGENCY)), SourceProfiles.build(local, TEST_JSON).places)
    }

    @Test
    fun `사회적기업진흥원은 행사·교육만인 공고를 행사로, 소셜벤처 대상은 개인도 신청 가능으로 본다`() {
        val drafts = socialEnterprise.map { it to build(it) }

        assertTrue(drafts.any { (_, draft) -> draft.kind == AnnouncementKind.EVENT })
        assertTrue(drafts.any { (_, draft) -> draft.kind == AnnouncementKind.SUPPORT_PROGRAM })
        drafts.forEach { (original, draft) ->
            val targets = original.sourceHints["pbancTrgtCdNm"] as? String ?: ""
            if ("소셜벤처" in targets) assertEquals(ApplicantType.BOTH, draft.applicantType, original.externalId)
        }
        assertTrue(drafts.all { (_, draft) -> draft.places.all { it.basis == PlaceBasis.COVERAGE } })
    }

    @Test
    fun `국고보조금은 수행기관 소재지 목록과 서비스 분류만 옮기고 신청 주체는 모름이다`() {
        val drafts = subsidy.map { build(it) }

        assertTrue(drafts.all { it.applicantType == ApplicantType.UNKNOWN })
        assertTrue(drafts.all { draft -> draft.places.all { it.basis == PlaceBasis.AGENCY } })
        assertTrue(drafts.all { it.conditions["age"] == null && it.conditions["region"] == null })
    }

    @Test
    fun `국고보조금은 수행기관이 모두 지자체일 때만 그 시도를 지역으로 둔다`() {
        val byAgency = subsidy.associate { (it.sourceHints["DLVPL_NM"] as List<*>).joinToString() to build(it) }

        // Seoul associations running national programs, and a foundation whose name carries no district.
        val nonGovernment = byAgency.filterKeys { "협회" in it || "재단법인" in it }.values
        assertEquals(3, nonGovernment.size)
        assertTrue(nonGovernment.all { it.places.isEmpty() && it.regions.isEmpty() })
        assertEquals(
            listOf("gyeongnam"),
            byAgency.entries
                .single { "함안군" in it.key }
                .value.regions,
        )
    }

    @Test
    fun `국고보조금 수행기관 목록이 불완전하면 지자체 이름만 있어도 지역을 비운다`() {
        val haman = input(subsidy.single { "경상남도 함안군" in (it.sourceHints["DLVPL_NM"] as List<*>) })
        val incomplete = haman.copy(sourceHints = haman.sourceHints + ("deliveryAgenciesIncomplete" to true))

        val draft = SourceProfiles.build(incomplete, TEST_JSON)

        assertEquals(emptyList(), draft.places)
        assertEquals(emptyList(), draft.regions)
    }

    @Test
    fun `본문은 표준 절로 나뉜다`() {
        val sections = build(gov24.byId("142000000099")).sections

        assertEquals(SectionKey.PURPOSE, sections.first().key)
        assertTrue(sections.any { it.key == SectionKey.TARGET && it.label == "지원 대상" })
        assertTrue(sections.any { it.key == SectionKey.DOCUMENTS && it.label == "구비 서류" })
    }

    private fun List<AnnouncementDraft>.byId(id: String) = single { it.externalId == id }

    private fun build(draft: AnnouncementDraft): ProfileDraft = SourceProfiles.build(input(draft), TEST_JSON)

    private fun condition(
        draft: ProfileDraft,
        name: String,
    ): Map<*, *> = draft.conditions[name] as Map<*, *>

    private fun input(draft: AnnouncementDraft) =
        ProfileInput(
            id = UUID.randomUUID(),
            source = draft.source,
            title = draft.title,
            organization = draft.organization,
            category = draft.category,
            applyStartDate = draft.applyStartDate,
            applyEndDate = draft.applyEndDate,
            rolling = draft.rolling,
            bodyText = draft.bodyText,
            sourceHints = draft.sourceHints,
            contentHash = "0".repeat(64),
        )

    @Test
    fun `온통청년 교육비 지원은 장학금 제목일 때만 장학금이고 정책 인프라 구축은 신청 대상이 아니다`() {
        val base = youthCenter[0]

        fun youth(
            title: String,
            middle: String,
        ) = build(base.copy(title = title, sourceHints = base.sourceHints + ("mclsfNm" to middle)))

        val course = youth("한국형 온라인 공개강좌(K-MOOC)", "교육비지원")
        assertTrue("mentoring_education" in course.interestFields)
        assertFalse("scholarship" in course.interestFields)
        assertTrue("scholarship" in youth("청년 학자금 대출이자 지원", "교육비지원").interestFields)
        assertTrue(course.applicable)
        assertFalse(youth("청년통계 기반 강화", "정책인프라구축").applicable)
    }

    @Test
    fun `온통청년은 지역 코드에서 나온 시도를 지원 지역으로 두고 중분류를 관심 분야로 옮긴다`() {
        val local = build(youthCenter[0])
        assertEquals(listOf("chungnam"), local.regions)
        assertEquals(listOf("youth_jobs"), local.interestFields)
        assertEquals(ApplicantType.INDIVIDUAL, local.applicantType)
        assertEquals(AnnouncementKind.PUBLIC_SERVICE, local.kind)

        val startup = build(youthCenter[4])
        assertEquals(listOf("daegu"), startup.regions)
        assertTrue("commercialization" in startup.interestFields)
        assertEquals(ApplicantType.UNKNOWN, startup.applicantType)

        val housing = build(youthCenter[6])
        assertEquals(listOf("housing"), housing.interestFields)
        val region = TEST_JSON.convertValue(housing.conditions, ExtractedConditions::class.java).region
        assertEquals(listOf(Region.CHUNGNAM), region?.regions)
        assertTrue(region?.subRegionOnly == true)
        assertEquals(Provenance.SOURCE, region.provenance)

        // All districts of one province: the whole province, so its residents still read as eligible.
        val province = TEST_JSON.convertValue(build(youthCenter[1]).conditions, ExtractedConditions::class.java).region
        assertEquals(listOf(Region.JEONNAM_GWANGJU), province?.regions)
        assertTrue(province?.subRegionOnly == false)
    }

    @Test
    fun `보조금24 지자체 서비스는 소관기관의 시도를 출처 지역 조건으로, 중앙부처 서비스는 조건 없이 둔다`() {
        val central = gov24.first { it.sourceHints["소관기관유형"] == "중앙행정기관" }
        // The captured page holds central agencies only, so a district service is made from one of them.
        val local = central.copy(organization = "경기도 과천시", sourceHints = central.sourceHints + ("소관기관유형" to "시군구"))
        val province = central.copy(organization = "경기도", sourceHints = central.sourceHints + ("소관기관유형" to "광역시도"))

        val region = TEST_JSON.convertValue(build(local).conditions, ExtractedConditions::class.java).region
        assertEquals(listOf(Region.GYEONGGI), region?.regions)
        assertTrue(region?.subRegionOnly == true)
        assertEquals(Provenance.SOURCE, region.provenance)
        assertNull(TEST_JSON.convertValue(build(central).conditions, ExtractedConditions::class.java).region)
        val whole = TEST_JSON.convertValue(build(province).conditions, ExtractedConditions::class.java).region
        assertTrue(whole?.subRegionOnly == false)
    }

    @Test
    fun `보조금24 지원 대상 나이는 포털 기본값이 아니면 출처 나이 조건이 된다`() {
        val central = gov24.first { it.sourceHints["소관기관유형"] == "중앙행정기관" }

        fun withAges(
            min: Int,
            max: Int,
        ) = central.copy(sourceHints = central.sourceHints + ("지원조건" to mapOf("JA0110" to min, "JA0111" to max)))

        val youth = TEST_JSON.convertValue(build(withAges(19, 39)).conditions, ExtractedConditions::class.java).age
        assertEquals(19, youth?.minAge)
        assertEquals(39, youth?.maxAge)
        assertEquals(Provenance.SOURCE, youth?.provenance)
        val adults = TEST_JSON.convertValue(build(withAges(18, 120)).conditions, ExtractedConditions::class.java).age
        assertEquals(18, adults?.minAge)
        assertNull(adults?.maxAge)
        assertNull(TEST_JSON.convertValue(build(withAges(0, 120)).conditions, ExtractedConditions::class.java).age)
    }

    @Test
    fun `온통청년 지자체 정책이 지역 코드를 전국으로 넣었으면 등록 기관의 시도로 본다`() {
        val base = youthCenter[0]

        fun local(organization: String) =
            base.copy(
                organization = organization,
                sourceHints = base.sourceHints + mapOf("regions" to listOf("전국"), "pvsnInstGroupCd" to "0054002"),
            )

        val district = build(local("서울특별시 은평구"))
        val region = TEST_JSON.convertValue(district.conditions, ExtractedConditions::class.java).region
        assertEquals(listOf(Region.SEOUL), region?.regions)
        assertTrue(region?.subRegionOnly == true)
        assertEquals(listOf("seoul"), district.regions)

        val province =
            TEST_JSON.convertValue(
                build(local("전남광주통합특별시 청년교육국 청년정책과")).conditions,
                ExtractedConditions::class.java,
            )
        assertEquals(listOf(Region.JEONNAM_GWANGJU), province.region?.regions)
        assertTrue(province.region?.subRegionOnly == false)

        // A ministry's nationwide policy stays nationwide.
        val ministry =
            base.copy(
                organization = "고용노동부",
                sourceHints = base.sourceHints + mapOf("regions" to listOf("전국"), "pvsnInstGroupCd" to "0054001"),
            )
        assertNull(TEST_JSON.convertValue(build(ministry).conditions, ExtractedConditions::class.java).region)
    }

    @Test
    fun `채무 조정은 대출이 아니고 주택 대출은 대출이지만 사업 자금 관심 분야가 아니다`() {
        val central = gov24.first { it.sourceHints["소관기관유형"] == "중앙행정기관" }

        fun loanService(title: String) =
            central.copy(title = title, category = "생활안정", sourceHints = central.sourceHints + ("지원유형" to "현금(융자)"))

        listOf("분할상환제도 지원", "정상화(기한이익회복) 제도 지원").forEach { title ->
            val draft = build(loanService(title))
            assertFalse(draft.loan, title)
            assertFalse("loan" in draft.interestFields, title)
        }
        val housing = build(loanService("청년 전세자금 대출이자 지원"))
        assertTrue(housing.loan)
        assertFalse("loan" in housing.interestFields)
        val business = build(loanService("청년전용 창업자금 융자"))
        assertTrue(business.loan)
        assertTrue("loan" in business.interestFields)
    }

    @Test
    fun `보조금24 생활안정 서비스는 사업자도 신청하면 복지 관심 분야로 보지 않는다`() {
        val central = gov24.first { it.sourceHints["소관기관유형"] == "중앙행정기관" }

        fun service(users: String) =
            central.copy(title = "고효율 펌프 지원", category = "생활안정", sourceHints = central.sourceHints + ("사용자구분" to users))

        assertFalse("welfare_culture" in build(service("개인||소상공인||법인/시설/단체")).interestFields)
        assertTrue("welfare_culture" in build(service("개인")).interestFields)
    }

    @Test
    fun `온통청년 학력·취업 상태 코드가 제한 없음이 아니면 대상 조건으로, 나이 숫자는 출처 나이 조건으로 옮긴다`() {
        val base = youthCenter[0]

        fun policy(
            schools: String,
            jobs: String,
            min: String,
            max: String,
        ) = base.copy(
            sourceHints =
                base.sourceHints +
                    mapOf("schoolCd" to schools, "jobCd" to jobs, "sprtTrgtMinAge" to min, "sprtTrgtMaxAge" to max),
        )

        val students = build(policy("0049005,0049006", "0013001", "19", "34"))
        assertEquals(listOf("school", "employment"), students.audience)
        val age = TEST_JSON.convertValue(students.conditions, ExtractedConditions::class.java).age
        assertEquals(19, age?.minAge)
        assertEquals(34, age?.maxAge)

        val open = build(policy("0049010", "0013010", "0", "0"))
        assertEquals(emptyList(), open.audience)
        assertNull(TEST_JSON.convertValue(open.conditions, ExtractedConditions::class.java).age)
        // A founders-only policy is what the startup stage already covers.
        assertEquals(emptyList(), build(policy("0049010", "0013006", "19", "39")).audience)
    }

    @Test
    fun `보조금24 대학생 표시만 있으면 학생 대상이고 근로자·구직자와 함께면 아니다`() {
        val central = gov24.first { it.sourceHints["소관기관유형"] == "중앙행정기관" }

        fun flags(vararg codes: String) =
            central.copy(sourceHints = central.sourceHints + ("지원조건" to codes.associateWith { "Y" }))

        assertEquals(listOf("school"), build(flags("JA0101", "JA0320")).audience)
        assertEquals(emptyList(), build(flags("JA0320", "JA0326")).audience)
        assertEquals(emptyList(), build(flags("JA0101")).audience)
    }

    @Test
    fun `사회적기업진흥원 지원 지역은 출처 지역 조건이고 전국이면 조건이 없다`() {
        val base = socialEnterprise.first()

        fun region(names: String) =
            TEST_JSON
                .convertValue(
                    build(base.copy(sourceHints = base.sourceHints + ("sprtRgnNm" to names))).conditions,
                    ExtractedConditions::class.java,
                ).region

        assertEquals(listOf(Region.GYEONGGI), region("경기")?.regions)
        assertEquals(Provenance.SOURCE, region("경기")?.provenance)
        assertNull(region("전국"))
    }

    @Test
    fun `기업마당 지역 태그는 출처 지역 조건이고 모든 시도면 조건이 없다`() {
        fun region(draft: AnnouncementDraft) =
            TEST_JSON.convertValue(build(draft).conditions, ExtractedConditions::class.java).region
        val biz = bizinfo.first()
        val everyProvince = Region.entries.joinToString(",") { it.label }

        val ulsan = region(biz.copy(sourceHints = biz.sourceHints + ("hashtags" to "기술,울산,울주군,울산광역시,컨설팅")))
        assertEquals(listOf(Region.ULSAN), ulsan?.regions)
        assertEquals(Provenance.SOURCE, ulsan?.provenance)
        assertNull(region(biz.copy(sourceHints = biz.sourceHints + ("hashtags" to "경영,$everyProvince,2026"))))
    }

    @Test
    fun `행사 정보의 인력 분류는 채용 지원이 아니라 교육 관심 분야다`() {
        val event = events.first().copy(category = "인력")

        val fields = build(event).interestFields

        assertTrue("mentoring_education" in fields)
        assertFalse("hiring" in fields)
    }

    @Test
    fun `출처마다 매핑기가 있다`() {
        Source.entries.forEach { SourceProfiles.of(it) }
    }
}
