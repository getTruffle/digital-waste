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
import app.gettruffle.domain.eligibility.dto.RegionBasis
import app.gettruffle.domain.eligibility.dto.RegionCondition
import app.gettruffle.domain.eligibility.dto.StageCondition
import app.gettruffle.domain.eligibility.dto.Verdict

// Decides eligibility from extracted conditions and a member profile, with a reason line per condition. A wrong
// "ineligible" is the worst error, so MISMATCH needs a verified condition taken from the announcement text and a
// clear conflict; anything short of that is UNKNOWN. Source-provided conditions alone never produce MISMATCH, and
// a source value that disagrees with the text makes the condition UNKNOWN.
object Eligibility {
    // Bump on any rule change; stored with every verdict sent to a member.
    const val VERSION = 1

    private data class Judged(
        val result: ConditionResult,
        val message: String,
        val evidence: String?,
    )

    fun evaluate(
        text: ExtractedConditions?,
        source: ExtractedConditions?,
        profile: ApplicantProfile,
        flags: EvaluationFlags = EvaluationFlags(),
    ): EligibilityResult {
        val reasons =
            mutableListOf(
                combine(
                    ConditionKey.AGE,
                    text?.age?.let { age(it, profile, flags) },
                    source?.age?.let { age(it, profile, flags) },
                ),
                combine(
                    ConditionKey.REGION,
                    text?.region?.let { region(it, profile, flags) },
                    source?.region?.let { region(it, profile, flags) },
                ),
                combine(
                    ConditionKey.STAGE,
                    text?.stage?.let { stage(it, profile, flags) },
                    source?.stage?.let { stage(it, profile, flags) },
                ),
            )
        if (flags.organizationOnly) {
            reasons +=
                ConditionReason(ConditionKey.APPLICANT, ConditionResult.UNKNOWN, "신청 주체: 기업·단체가 신청하는 공고 → 확인 필요", null)
        }
        val verdict =
            when {
                reasons.any { it.result == ConditionResult.MISMATCH } -> Verdict.INELIGIBLE
                reasons.any { it.result == ConditionResult.UNKNOWN } -> Verdict.NEEDS_CHECK
                else -> Verdict.ELIGIBLE
            }
        return EligibilityResult(verdict, reasons, text?.others.orEmpty(), VERSION)
    }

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
                unknown(key, "$name: 출처 정보만으로는 불가로 보지 않음 → 확인 필요", source.evidence)
            }

            text == null -> {
                reason(key, checkNotNull(source))
            }

            source == null || source.result == text.result -> {
                reason(key, text)
            }

            else -> {
                unknown(key, "$name: 출처 정보와 공고 본문이 다름 → 확인 필요", text.evidence)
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
        val wanted = range(condition.minAge, condition.maxAge)
        val band =
            profile.ageBand
                ?: return Judged(
                    ConditionResult.UNKNOWN,
                    "$name: 공고 '$wanted' · 프로필에 나이대 없음 → 확인 필요",
                    condition.evidence,
                )
        val low = condition.minAge ?: 0
        val high = condition.maxAge ?: Int.MAX_VALUE
        val bandHigh = band.maxAge ?: Int.MAX_VALUE
        val result =
            when {
                band.minAge >= low && bandHigh <= high -> ConditionResult.MATCH
                bandHigh < low || band.minAge > high -> ConditionResult.MISMATCH
                else -> ConditionResult.UNKNOWN
            }
        return Judged(result, "$name: 공고 '$wanted' · 회원님 ${band.label} → ${WORDS.getValue(result)}", condition.evidence)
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
        val basis = BASES.getValue(condition.basis)
        val part = if (condition.subRegionOnly) "(시·군·구 일부)" else ""
        val wanted = "${condition.regions.joinToString("·") { it.label }} $basis$part"
        val home =
            profile.region
                ?: return Judged(
                    ConditionResult.UNKNOWN,
                    "$name: 공고 '$wanted' · 프로필에 지역 없음 → 확인 필요",
                    condition.evidence,
                )
        val listed = home in condition.regions
        // Only a residence condition can rule a member out: the profile region is where they live, and a business
        // may sit elsewhere.
        val result =
            when {
                listed && condition.subRegionOnly -> ConditionResult.UNKNOWN
                listed -> ConditionResult.MATCH
                condition.basis == RegionBasis.RESIDENCE -> ConditionResult.MISMATCH
                else -> ConditionResult.UNKNOWN
            }
        val note =
            when {
                result != ConditionResult.UNKNOWN -> ""
                listed -> " (시·군·구까지 맞는지)"
                else -> " (사업장 기준일 수 있음)"
            }
        return Judged(
            result,
            "$name: 공고 '$wanted' · 회원님 거주 ${home.label} → ${WORDS.getValue(result)}$note",
            condition.evidence,
        )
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
        val wanted = condition.allowed.joinToString("·") { it.label }
        val stage =
            profile.stage
                ?: return Judged(
                    ConditionResult.UNKNOWN,
                    "$name: 공고 '$wanted' · 프로필에 창업 단계 없음 → 확인 필요",
                    condition.evidence,
                )
        val result = if (stage in condition.allowed) ConditionResult.MATCH else ConditionResult.MISMATCH
        return Judged(
            result,
            "$name: 공고 '$wanted' · 회원님 ${stage.label} → ${WORDS.getValue(result)}",
            condition.evidence,
        )
    }

    // NOT_MENTIONED is a match only when the whole body was read; AMBIGUOUS is always left to the member.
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
                    "$name: 공고 조건이 분명하지 않음 → 확인 필요",
                    evidence,
                )
            }

            flags.textIncomplete -> {
                Judged(ConditionResult.UNKNOWN, "$name: 공고 본문이 개요뿐이거나 잘려 제한을 알 수 없음 → 확인 필요", null)
            }

            else -> {
                Judged(ConditionResult.MATCH, "$name: 공고에 제한 없음 → 충족", null)
            }
        }

    private fun range(
        min: Int?,
        max: Int?,
    ): String =
        when {
            min != null && max != null -> "만 $min~${max}세"
            max != null -> "만 ${max}세 이하"
            else -> "만 ${min}세 이상"
        }

    private fun reason(
        key: ConditionKey,
        judged: Judged,
    ) = ConditionReason(key, judged.result, judged.message, judged.evidence)

    private fun unknown(
        key: ConditionKey,
        message: String,
        evidence: String?,
    ) = ConditionReason(key, ConditionResult.UNKNOWN, message, evidence)

    private val NAMES =
        mapOf(
            ConditionKey.AGE to "나이",
            ConditionKey.REGION to "지역",
            ConditionKey.STAGE to "창업 단계",
            ConditionKey.APPLICANT to "신청 주체",
        )
    private val WORDS =
        mapOf(ConditionResult.MATCH to "충족", ConditionResult.MISMATCH to "불일치", ConditionResult.UNKNOWN to "확인 필요")
    private val BASES =
        mapOf(RegionBasis.RESIDENCE to "거주", RegionBasis.BUSINESS_LOCATION to "사업장 소재", RegionBasis.UNSPECIFIED to "소재")
}
