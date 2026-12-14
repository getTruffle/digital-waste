package app.gettruffle.domain.eligibility.service

import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ApplicantProfile
import app.gettruffle.domain.eligibility.dto.ConditionKey
import app.gettruffle.domain.eligibility.dto.ConditionReason
import app.gettruffle.domain.eligibility.dto.ConditionResult
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.EligibilityResult
import app.gettruffle.domain.eligibility.dto.EvaluationFlags
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.MemberStatus
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.RegionBasis
import app.gettruffle.domain.eligibility.dto.RegionCondition
import app.gettruffle.domain.eligibility.dto.StageCondition
import app.gettruffle.domain.eligibility.dto.StartupStage
import app.gettruffle.domain.eligibility.dto.Verdict

// Decides eligibility from extracted conditions and a member profile, with a reason line per condition. A wrong
// "ineligible" is the worst error, so MISMATCH needs a verified condition from the current, complete announcement
// text and a clear conflict; anything short of that is UNKNOWN. Source-provided conditions alone never produce
// MISMATCH, and a source value that conflicts with the text makes the condition UNKNOWN.
object Eligibility {
    // Bump on any rule change; stored with every verdict sent to a member.
    // 2 (2026-12-14): a source region counts only when the text names no region of its own.
    // 3 (2026-12-14): the same for a source age; announcements for a specific group are a check.
    // 4 (2026-12-14): a residence quote that names an office, head office or company is a business location.
    // 5 (2026-12-14): a text age that rules the member out is a check when the source's own age admits them.
    // 6 (2026-12-14): a core extra requirement (military service, income, job status) is a check (owner decision).
    // 7 (2026-12-14): a member with no plan to found is a check, never ineligible, for a stage-limited programme.
    // 8 (2026-12-14): outdated text decides nothing; an extra condition dropped for a bad quote, a business-location
    //   region for a member who may run a business elsewhere and a job-seeker answer next to an employed one are checks.
    // 9 (2026-12-14): "running a business" includes the status answer, a region whose quote names an office or company
    //   counts as a business location whatever its basis, and a dropped condition of no core kind is no check.
    // 10 (2026-12-15): a member's status does not settle a requirement that limits taking part or names a benefit
    //   received (unemployment benefit), so such a condition stays a check for a job seeker.
    const val VERSION = 10

    private val RESIDENCE_WORDS = Regex("거주|주민등록|주소|전입")
    private val LOCATION_WORDS = Regex("사업장|소재|사무소|본점|본사|법인")

    private data class Judged(
        val result: ConditionResult,
        val message: String,
        val evidence: String?,
        val specified: Boolean,
    )

    fun evaluate(
        text: ExtractedConditions?,
        source: ExtractedConditions?,
        profile: ApplicantProfile,
        flags: EvaluationFlags = EvaluationFlags(),
    ): EligibilityResult {
        val textFlags = flags
        val sourceFlags = flags.copy(textIncomplete = false, textOutdated = false)
        val reasons =
            mutableListOf(
                disputedAge(
                    combine(
                        ConditionKey.AGE,
                        text?.age?.let {
                            age(it, profile, textFlags)
                        },
                        sourceAge(text, source)?.let { age(it, profile, sourceFlags) },
                    ),
                    source?.age?.let { age(it, profile, sourceFlags) },
                ),
                combine(
                    ConditionKey.REGION,
                    text?.region?.let { region(it, profile, textFlags) },
                    sourceRegion(text, source)?.let { region(it, profile, sourceFlags) },
                ),
                combine(
                    ConditionKey.STAGE,
                    text?.stage?.let { stage(it, profile, textFlags) },
                    source?.stage?.let { stage(it, profile, sourceFlags) },
                ),
            )
        if (flags.organizationOnly) {
            reasons +=
                unknown(ConditionKey.APPLICANT, "신청 주체: 사업자(개인사업자 포함)·기관이 신청하는 공고로 보임 → 확인 필요", null)
        }
        if (flags.maybeNotApplicable) {
            reasons +=
                unknown(ConditionKey.APPLICANT, "신청 대상: 신청해서 받는 공고가 아닐 수 있음(기관 사업·안내·광고) → 원문 확인 필요", null)
        }
        requirement(flags)?.let { reasons += unknown(ConditionKey.REQUIREMENT, it, null) }
        flags.targetGroup?.let { group ->
            reasons += unknown(ConditionKey.TARGET_GROUP, "대상: '$group' 대상 공고로 보임 → 본인이 해당하는지 확인 필요", null)
        }
        if (flags.studentOnly) {
            reasons += unknown(ConditionKey.STUDENT, "학생 조건: 장학금은 학교·학년 조건을 원문에서 확인해야 함 → 확인 필요", null)
        }
        val verdict =
            when {
                reasons.any { it.result == ConditionResult.MISMATCH } -> Verdict.INELIGIBLE
                reasons.any { it.result == ConditionResult.UNKNOWN } -> Verdict.NEEDS_CHECK
                else -> Verdict.ELIGIBLE
            }
        // The kind shown with each extra check is the one the verdict used, even for analyses made before kinds.
        val checks = text?.others.orEmpty().map { it.copy(category = it.resolvedCategory()) }
        return EligibilityResult(verdict, reasons, checks, VERSION)
    }

    // An extra condition whose quote did not check out was dropped, and it may have been a core one.
    private fun requirement(flags: EvaluationFlags): String? {
        val kinds = flags.requirements.distinct().joinToString("·") { it.label }
        return when {
            kinds.isNotEmpty() && flags.unverifiedRequirements -> {
                "추가 조건: $kinds 조건과 원문 문장으로 확인하지 못한 조건이 있음 → 본인이 해당하는지 확인 필요"
            }

            kinds.isNotEmpty() -> {
                "추가 조건: $kinds 조건이 있음 → 본인이 해당하는지 확인 필요"
            }

            flags.unverifiedRequirements -> {
                "추가 조건: 원문 문장으로 확인하지 못한 조건이 있음 → 원문에서 확인 필요"
            }

            else -> {
                null
            }
        }
    }

    // A source region is where the program runs, with no word on whether it means residence. It keeps an unstated
    // text from reading as open to every province, but a verified region in the text is more precise and must not
    // be blurred into "check needed" by it.
    private fun sourceRegion(
        text: ExtractedConditions?,
        source: ExtractedConditions?,
    ): RegionCondition? = source?.region?.takeIf { text?.region?.status != ConditionStatus.SPECIFIED }

    // Same for a source age: a verified age in the text is the one that counts.
    private fun sourceAge(
        text: ExtractedConditions?,
        source: ExtractedConditions?,
    ): AgeCondition? = source?.age?.takeIf { text?.age?.status != ConditionStatus.SPECIFIED }

    // The text decides an age it states, but a source that states its own age and admits the member makes a text
    // mismatch disputed rather than clear (owner decision 2026-12-14: body 18-34 against a source field of 18-39).
    private fun disputedAge(
        decided: ConditionReason,
        source: Judged?,
    ): ConditionReason =
        if (decided.result == ConditionResult.MISMATCH && source != null && source.specified &&
            source.result != ConditionResult.MISMATCH
        ) {
            unknown(ConditionKey.AGE, "나이: 공고 본문과 출처의 나이 조건이 다름 → 확인 필요", decided.evidence, decided.provenance)
        } else {
            decided
        }

    // An UNKNOWN side wins (its reason says why); equal results keep the more specific reason; a real conflict
    // between MATCH and MISMATCH is UNKNOWN.
    private fun combine(
        key: ConditionKey,
        text: Judged?,
        source: Judged?,
    ): ConditionReason {
        val name = NAMES.getValue(key)
        return when {
            text == null && source == null -> {
                unknown(key, "$name: 아직 AI 분석 전 → 확인 필요", null)
            }

            text == null && source?.result == ConditionResult.MISMATCH -> {
                unknown(key, "$name: 출처 정보만으로는 불가로 보지 않음 → 확인 필요", source.evidence, Provenance.SOURCE)
            }

            text == null -> {
                reason(key, checkNotNull(source), Provenance.SOURCE)
            }

            source == null || text.result == ConditionResult.UNKNOWN -> {
                reason(key, text, Provenance.LLM)
            }

            source.result == ConditionResult.UNKNOWN -> {
                reason(key, source, Provenance.SOURCE)
            }

            source.result == text.result && !text.specified && source.specified -> {
                reason(key, source, Provenance.SOURCE)
            }

            source.result == text.result -> {
                reason(key, text, Provenance.LLM)
            }

            text.evidence != null -> {
                unknown(key, "$name: 출처 체크 항목과 공고 본문이 다름 → 확인 필요", text.evidence, Provenance.LLM)
            }

            else -> {
                unknown(key, "$name: 출처 체크 항목과 공고 본문이 다름 → 확인 필요", source.evidence, Provenance.SOURCE)
            }
        }
    }

    private fun age(
        condition: AgeCondition,
        profile: ApplicantProfile,
        flags: EvaluationFlags,
    ): Judged {
        val name = NAMES.getValue(ConditionKey.AGE)
        if (condition.status !=
            ConditionStatus.SPECIFIED
        ) {
            return unstated(name, condition.status, condition.evidence, flags)
        }
        if (condition.minAge == null && condition.maxAge == null) return unreadable(name, condition.evidence)
        val wanted = range(condition.minAge, condition.maxAge)
        val band =
            profile.ageBand
                ?: return judged(ConditionResult.UNKNOWN, "$name: 공고 '$wanted' · 프로필에 나이대 없음", condition.evidence)
        val low = condition.minAge ?: 0
        val high = condition.maxAge ?: Int.MAX_VALUE
        val bandHigh = band.maxAge ?: Int.MAX_VALUE
        // A band is stated once and ages upward, so the band just below a lower bound may have reached it since.
        val result =
            when {
                band.minAge >= low && bandHigh <= high -> ConditionResult.MATCH
                band.maxAge != null && band.maxAge + 1 == low -> ConditionResult.UNKNOWN
                bandHigh < low || band.minAge > high -> ConditionResult.MISMATCH
                else -> ConditionResult.UNKNOWN
            }
        val base = "$name: 공고 '$wanted' · 회원님 ${band.label}"
        return when {
            result == ConditionResult.MISMATCH && flags.organizationOnly -> {
                judged(ConditionResult.UNKNOWN, "$base (채용·수혜 대상의 나이일 수 있음)", condition.evidence)
            }

            band.maxAge != null && band.maxAge + 1 == low -> {
                judged(result, "$base (그사이 나이대가 바뀌었을 수 있음)", condition.evidence)
            }

            else -> {
                limit(result, base, condition.evidence, flags)
            }
        }
    }

    private fun region(
        condition: RegionCondition,
        profile: ApplicantProfile,
        flags: EvaluationFlags,
    ): Judged {
        val name = NAMES.getValue(ConditionKey.REGION)
        if (condition.status !=
            ConditionStatus.SPECIFIED
        ) {
            return unstated(name, condition.status, condition.evidence, flags)
        }
        if (condition.regions.isEmpty()) return unreadable(name, condition.evidence)
        // Residence is trusted only when the quote says so and does not also speak of a business location.
        val evidence = condition.evidence.orEmpty()
        val residence =
            condition.basis == RegionBasis.RESIDENCE && RESIDENCE_WORDS.containsMatchIn(evidence) &&
                !LOCATION_WORDS.containsMatchIn(evidence)
        val basis =
            if (condition.basis == RegionBasis.RESIDENCE &&
                !residence
            ) {
                RegionBasis.UNSPECIFIED
            } else {
                condition.basis
            }
        val part = if (condition.subRegionOnly) "(시·군·구 일부)" else ""
        val wanted = "${condition.regions.joinToString("·") { it.label }} ${BASES.getValue(basis)}$part"
        val home =
            profile.region
                ?: return judged(ConditionResult.UNKNOWN, "$name: 공고 '$wanted' · 프로필에 지역 없음", condition.evidence)
        val listed = home in condition.regions
        // The profile region is where they live, and a business may sit elsewhere: only a residence condition can rule
        // a member out, and a business-location one confirms nothing for a member who may run a business already. A
        // quote that names an office or company may mean the business too, whatever basis the model gave.
        val maybeBusiness =
            basis == RegionBasis.UNSPECIFIED && condition.provenance == Provenance.LLM &&
                LOCATION_WORDS.containsMatchIn(evidence)
        val elsewhere = (basis == RegionBasis.BUSINESS_LOCATION || maybeBusiness) && profile.mayRunBusiness()
        val result =
            when {
                listed && (condition.subRegionOnly || elsewhere) -> ConditionResult.UNKNOWN
                listed -> ConditionResult.MATCH
                basis == RegionBasis.RESIDENCE -> ConditionResult.MISMATCH
                else -> ConditionResult.UNKNOWN
            }
        val base = "$name: 공고 '$wanted' · 회원님 거주 ${home.label}"
        return when {
            result != ConditionResult.UNKNOWN -> {
                limit(result, base, condition.evidence, flags)
            }

            listed && condition.subRegionOnly -> {
                judged(result, "$base (시·군·구까지 맞는지)", condition.evidence)
            }

            listed && maybeBusiness -> {
                judged(result, "$base (사업장 소재지 기준일 수 있음, 사업장이 사는 곳과 다를 수 있음)", condition.evidence)
            }

            listed -> {
                judged(result, "$base (사업장 소재지 기준, 사업장이 사는 곳과 다를 수 있음)", condition.evidence)
            }

            basis == RegionBasis.BUSINESS_LOCATION -> {
                judged(result, "$base (사업장 소재지 기준)", condition.evidence)
            }

            else -> {
                judged(result, "$base (거주·사업장 중 어느 기준인지 분명하지 않음)", condition.evidence)
            }
        }
    }

    private fun stage(
        condition: StageCondition,
        profile: ApplicantProfile,
        flags: EvaluationFlags,
    ): Judged {
        val name = NAMES.getValue(ConditionKey.STAGE)
        if (condition.status !=
            ConditionStatus.SPECIFIED
        ) {
            return unstated(name, condition.status, condition.evidence, flags)
        }
        if (condition.allowed.isEmpty()) return unreadable(name, condition.evidence)
        val wanted = condition.allowed.joinToString("·") { it.label }
        val stage =
            profile.stage
                ?: return judged(ConditionResult.UNKNOWN, "$name: 공고 '$wanted' · 프로필에 창업 단계 없음", condition.evidence)
        // No plan to found says nothing certain about tomorrow, so a founders-only programme is a check, not a "no".
        if (stage == StartupStage.NONE) {
            return judged(ConditionResult.UNKNOWN, "$name: 공고 '$wanted' · 회원님 ${stage.label}", condition.evidence)
        }
        val result = if (stage in condition.allowed) ConditionResult.MATCH else ConditionResult.MISMATCH
        return limit(result, "$name: 공고 '$wanted' · 회원님 ${stage.label}", condition.evidence, flags)
    }

    // Outdated text may have changed since (a new age limit, a narrower region), so it decides nothing; a conflict found
    // in a cut or overview-only text may miss the exception that widens it.
    private fun limit(
        result: ConditionResult,
        base: String,
        evidence: String?,
        flags: EvaluationFlags,
    ): Judged =
        when {
            result == ConditionResult.UNKNOWN -> judged(result, base, evidence)
            flags.textOutdated -> judged(ConditionResult.UNKNOWN, "$base (바뀌기 전 공고 기준이라 다시 확인)", evidence)
            result == ConditionResult.MATCH -> judged(result, base, evidence)
            flags.textIncomplete -> judged(ConditionResult.UNKNOWN, "$base (본문이 잘렸거나 개요뿐이라 예외를 확인 못 함)", evidence)
            else -> judged(result, base, evidence)
        }

    // NOT_MENTIONED is a match only when the whole, current body was read; AMBIGUOUS is always left to the member.
    private fun unstated(
        name: String,
        status: ConditionStatus,
        evidence: String?,
        flags: EvaluationFlags,
    ): Judged =
        when {
            status == ConditionStatus.AMBIGUOUS -> {
                Judged(
                    ConditionResult.UNKNOWN,
                    "$name: 조건을 자동으로 확인하지 못함 → 확인 필요",
                    evidence,
                    false,
                )
            }

            flags.textOutdated -> {
                Judged(ConditionResult.UNKNOWN, "$name: 공고 내용이 바뀌어 다시 분석하기 전 → 확인 필요", null, false)
            }

            flags.textIncomplete -> {
                Judged(
                    ConditionResult.UNKNOWN,
                    "$name: 공고 본문이 개요뿐이거나 잘려 제한을 알 수 없음 → 확인 필요",
                    null,
                    false,
                )
            }

            else -> {
                Judged(ConditionResult.MATCH, "$name: 공고 본문에 명시된 제한 없음 → 충족", null, false)
            }
        }

    // Without a stage, once founded, or by their own answer, the member may run a business somewhere other than where
    // they live.
    private fun ApplicantProfile.mayRunBusiness(): Boolean =
        stage == null || stage in StartupStage.FOUNDED || MemberStatus.BUSINESS_OWNER in statuses

    private fun unreadable(
        name: String,
        evidence: String?,
    ) = Judged(ConditionResult.UNKNOWN, "$name: 조건 값을 읽지 못함 → 확인 필요", evidence, false)

    private fun judged(
        result: ConditionResult,
        base: String,
        evidence: String?,
    ) = Judged(result, "$base → ${WORDS.getValue(result)}", evidence, true)

    private fun range(
        min: Int?,
        max: Int?,
    ): String =
        when {
            min != null && max != null -> "만 $min~${max}세"
            max != null -> "만 ${max}세 이하"
            else -> "만 ${min}세 이상"
        }

    // The text side is the AI analysis of the body, the source side the source's structured fields.
    private fun reason(
        key: ConditionKey,
        judged: Judged,
        provenance: Provenance,
    ) = ConditionReason(key, judged.result, judged.message, judged.evidence, provenance)

    private fun unknown(
        key: ConditionKey,
        message: String,
        evidence: String?,
        provenance: Provenance? = null,
    ) = ConditionReason(key, ConditionResult.UNKNOWN, message, evidence, provenance)

    private val NAMES =
        mapOf(
            ConditionKey.AGE to "나이",
            ConditionKey.REGION to "지역",
            ConditionKey.STAGE to "창업 단계",
            ConditionKey.APPLICANT to "신청 주체",
            ConditionKey.STUDENT to "학생 조건",
        )
    private val WORDS =
        mapOf(ConditionResult.MATCH to "충족", ConditionResult.MISMATCH to "불일치", ConditionResult.UNKNOWN to "확인 필요")
    private val BASES =
        mapOf(RegionBasis.RESIDENCE to "거주", RegionBasis.BUSINESS_LOCATION to "사업장 소재", RegionBasis.UNSPECIFIED to "소재")
}
