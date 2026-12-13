package app.gettruffle.domain.auth.service

import app.gettruffle.domain.auth.config.AuthProperties
import app.gettruffle.domain.auth.dto.MagicLinkResponse
import app.gettruffle.domain.auth.entity.MagicLink
import app.gettruffle.domain.auth.exception.AuthErrorCode
import app.gettruffle.domain.auth.repository.MagicLinkRepository
import app.gettruffle.domain.user.service.Users
import app.gettruffle.global.config.WebProperties
import app.gettruffle.global.error.BusinessException
import org.slf4j.LoggerFactory
import org.springframework.mail.MailException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

// One-time sign-in links. Nothing here depends on whether the address has an account, so the answer and the limits
// cannot reveal membership.
@Service
class MagicLinks(
    private val links: MagicLinkRepository,
    private val users: Users,
    private val mailer: MagicLinkMailer,
    private val properties: AuthProperties,
    private val web: WebProperties,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // The mail goes out before the answer, so a refused address fails the request and rolls the link back.
    @Transactional
    fun send(rawEmail: String): MagicLinkResponse {
        val address = users.requireValidEmail(rawEmail)
        val policy = properties.magicLink
        links.lockAddress(address)
        val now = clock.instant()
        // No remaining seconds in the answer: anyone could otherwise learn when an address last asked for a link.
        if (isTooSoon(address)) throw BusinessException(AuthErrorCode.AUTH_MAGIC_LINK_TOO_SOON)
        if (links.countByEmailAndCreatedAtAfter(address, now.minus(DAY)) >= policy.dailyLimit) {
            throw BusinessException(AuthErrorCode.AUTH_MAGIC_LINK_DAILY_LIMIT)
        }
        links.closeOpen(address, now)
        val secret = Tokens.random()
        links.save(MagicLink(address, Tokens.hash(secret), now.plus(policy.ttl)))
        // The client page posts the token; a mail preview that follows the link cannot use it up.
        val link = "${web.clientUrl}/auth/callback?token=$secret"
        if (policy.logLinks) log.info("Sign-in link (local only): {}", link)
        try {
            mailer.send(address, link)
        } catch (failure: MailException) {
            log.warn("Could not mail a sign-in link: {}", failure.javaClass.simpleName)
            // Locally the log has the link, so a missing mail server must not block anyone.
            if (!policy.logLinks) throw BusinessException(AuthErrorCode.AUTH_EMAIL_SEND_FAILED)
        }
        return MagicLinkResponse(address, policy.resendAfter.toSeconds(), policy.ttl.toSeconds())
    }

    private fun isTooSoon(address: String): Boolean {
        val last = links.findFirstByEmailOrderByCreatedAtDesc(address) ?: return false
        return checkNotNull(last.createdAt).plus(properties.magicLink.resendAfter).isAfter(clock.instant())
    }

    private companion object {
        val DAY: Duration = Duration.ofDays(1)
    }
}
