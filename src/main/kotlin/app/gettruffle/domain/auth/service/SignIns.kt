package app.gettruffle.domain.auth.service

import app.gettruffle.domain.auth.config.AuthProperties
import app.gettruffle.domain.auth.dto.SessionResponse
import app.gettruffle.domain.auth.dto.SignUpConsents
import app.gettruffle.domain.auth.dto.SignedIn
import app.gettruffle.domain.auth.exception.AuthErrorCode
import app.gettruffle.domain.auth.repository.MagicLinkRepository
import app.gettruffle.domain.user.dto.ConsentGrant
import app.gettruffle.domain.user.dto.ConsentType
import app.gettruffle.domain.user.service.Users
import app.gettruffle.global.error.BusinessException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class SignIns(
    private val links: MagicLinkRepository,
    private val users: Users,
    private val sessions: UserSessions,
    private val properties: AuthProperties,
    private val clock: Clock,
) {
    // A new address without the consents is refused before the link is spent, so the member can tick the boxes and
    // send the same link again.
    @Transactional
    fun signIn(
        rawToken: String,
        consents: SignUpConsents?,
    ): SignedIn {
        val tokenHash = Tokens.hash(rawToken)
        val now = clock.instant()
        val link = links.findByTokenHash(tokenHash)
        if (link == null || !link.isOpen()) throw BusinessException(AuthErrorCode.AUTH_MAGIC_LINK_INVALID)
        if (link.isExpired(now)) throw BusinessException(AuthErrorCode.AUTH_MAGIC_LINK_EXPIRED)
        val existing = users.findByEmail(link.email)
        if (existing == null &&
            consents?.complete != true
        ) {
            throw BusinessException(AuthErrorCode.AUTH_SIGN_UP_CONSENT_REQUIRED)
        }
        if (links.consume(tokenHash, now) == 0) throw BusinessException(AuthErrorCode.AUTH_MAGIC_LINK_INVALID)
        val user = existing ?: users.signUp(link.email, grants(consents?.notificationMailAgreed == true))
        users.touch(user.id)
        val session = sessions.open(user.id)
        return SignedIn(session, SessionResponse(user, session.expiresAt, existing == null))
    }

    private fun grants(notificationMail: Boolean): List<ConsentGrant> {
        val versions = properties.consentVersions
        return listOfNotNull(
            ConsentGrant(ConsentType.AGE_14_PLUS, versions.age14Plus),
            ConsentGrant(ConsentType.TERMS, versions.terms),
            ConsentGrant(ConsentType.PRIVACY, versions.privacy),
            ConsentGrant(ConsentType.NOTIFICATION_MAIL, versions.notificationMail).takeIf { notificationMail },
        )
    }
}
