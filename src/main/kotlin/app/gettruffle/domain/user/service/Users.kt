package app.gettruffle.domain.user.service

import app.gettruffle.domain.eligibility.dto.ApplicantProfile
import app.gettruffle.domain.user.dto.ActivityType
import app.gettruffle.domain.user.dto.ConsentGrant
import app.gettruffle.domain.user.dto.ConsentType
import app.gettruffle.domain.user.dto.EmailAddress
import app.gettruffle.domain.user.dto.MeResponse
import app.gettruffle.domain.user.dto.NotificationSettingsResponse
import app.gettruffle.domain.user.dto.ProfileResponse
import app.gettruffle.domain.user.dto.UpdateNotificationSettingsRequest
import app.gettruffle.domain.user.dto.UpdateProfileRequest
import app.gettruffle.domain.user.entity.ActivityEvent
import app.gettruffle.domain.user.entity.AppUser
import app.gettruffle.domain.user.entity.UserConsent
import app.gettruffle.domain.user.entity.UserInterest
import app.gettruffle.domain.user.entity.WithdrawalLog
import app.gettruffle.domain.user.exception.UserErrorCode
import app.gettruffle.domain.user.repository.ActivityEventRepository
import app.gettruffle.domain.user.repository.AppUserRepository
import app.gettruffle.domain.user.repository.UserConsentRepository
import app.gettruffle.domain.user.repository.UserInterestRepository
import app.gettruffle.domain.user.repository.WithdrawalLogRepository
import app.gettruffle.global.error.BusinessException
import org.slf4j.LoggerFactory
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

@Service
class Users(
    private val users: AppUserRepository,
    private val interests: UserInterestRepository,
    private val consents: UserConsentRepository,
    private val withdrawals: WithdrawalLogRepository,
    private val activities: ActivityEventRepository,
    private val participants: List<UserDeleteParticipant>,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun requireValidEmail(raw: String): String =
        EmailAddress.parse(raw)?.value ?: throw BusinessException(UserErrorCode.USER_EMAIL_INVALID)

    @Transactional(readOnly = true)
    fun findByEmail(email: String): MeResponse? = users.findByEmail(email)?.toMe()

    @Transactional
    fun signUp(
        email: String,
        grants: List<ConsentGrant>,
    ): MeResponse {
        val types = grants.map { it.type }.toSet()
        require(types.containsAll(ConsentType.REQUIRED)) { "Every required consent is needed to sign up" }
        require((types - ConsentType.REQUIRED).all { it in ConsentType.OPTIONAL }) { "Unknown consent" }
        val now = clock.instant()
        // Mail starts on only for a member who agreed to it at sign-up (opt-in, owner decision 2026-12-15).
        val mail = ConsentType.NOTIFICATION_MAIL in types
        val user = users.save(AppUser(email).apply { updateNotifications(digest = mail, reminder = mail) })
        consents.saveAll(grants.map { UserConsent(user.id, it.type, it.documentVersion, now) })
        activities.save(ActivityEvent(ActivityType.SIGN_UP, countedAt(now)))
        return user.toMe()
    }

    @Transactional
    fun touch(userId: UUID) {
        find(userId).touch(clock.instant())
    }

    @Transactional(readOnly = true)
    fun me(userId: UUID): MeResponse = find(userId).toMe()

    @Transactional(readOnly = true)
    fun profile(userId: UUID): ProfileResponse = find(userId).toProfile()

    @Transactional
    fun updateProfile(
        userId: UUID,
        request: UpdateProfileRequest,
    ): ProfileResponse {
        val user = find(userId)
        user.updateProfile(
            request.ageBand,
            request.region,
            request.startupStage,
            request.statuses.toSet(),
            request.schoolLevel,
            request.industry,
        )
        interests.deleteAllOf(userId)
        interests.flush()
        interests.saveAll(request.interests.distinct().map { UserInterest(userId, it) })
        return user.toProfile()
    }

    // The judging engine's view of a member: no email, no id.
    @Transactional(readOnly = true)
    fun applicantProfile(userId: UUID): ApplicantProfile =
        find(userId).let {
            ApplicantProfile(it.ageBand, it.region, it.startupStage, it.memberStatuses(), it.schoolLevel, it.industry)
        }

    @Transactional(readOnly = true)
    fun notificationSettings(userId: UUID): NotificationSettingsResponse = find(userId).toSettings()

    @Transactional
    fun updateNotificationSettings(
        userId: UUID,
        request: UpdateNotificationSettingsRequest,
    ): NotificationSettingsResponse {
        val user = find(userId)
        user.updateNotifications(request.digest, request.reminder)
        return user.toSettings()
    }

    // Immediate hard delete in one transaction: participants first (rows without a foreign key), then the account,
    // whose own rows go by cascade. Only the id is kept, so a restored backup can be cleaned again.
    @Transactional
    fun delete(userId: UUID) {
        val user = find(userId)
        participants.forEach { it.onUserDelete(user.id, user.email) }
        users.delete(user)
        val now = clock.instant()
        withdrawals.save(WithdrawalLog(user.id, now))
        activities.save(ActivityEvent(ActivityType.WITHDRAW, countedAt(now)))
        // A record outside the database too, written only once the deletion is committed: a restore that also rolls
        // back withdrawal_log can still be cleaned, and a rolled-back withdrawal never shows up as one.
        val userId = user.id
        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                override fun afterCommit() = log.info("User withdrawn: userId={}", userId)
            },
        )
    }

    // Counts only need the hour, so the event time is stored no finer (the row id and audit columns stay exact).
    private fun countedAt(now: Instant): Instant = now.truncatedTo(ChronoUnit.HOURS)

    private fun find(userId: UUID): AppUser =
        users.findByIdOrNull(userId) ?: throw BusinessException(UserErrorCode.USER_NOT_FOUND)

    private fun AppUser.toMe() = MeResponse(id, email, checkNotNull(createdAt))

    private fun AppUser.toProfile() =
        ProfileResponse(
            ageBand,
            region,
            startupStage,
            interests.findAllByUserIdOrderByCreatedAtAsc(id).map { it.interest },
            memberStatuses().sortedBy { it.ordinal },
            schoolLevel,
            industry,
        )

    private fun AppUser.toSettings() = NotificationSettingsResponse(digestEnabled, reminderEnabled)
}
