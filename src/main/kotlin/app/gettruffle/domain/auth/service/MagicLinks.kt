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
import org.springframework.transaction.support.TransactionTemplate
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
    private val transactions: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // The link is committed before the mail goes out, so a slow mail server never holds a database connection or the
    // address lock. A failed send removes the new link again, so it neither starts the wait nor uses up the day's
    // links; older links close only once the new one is sent.
    fun send(rawEmail: String): MagicLinkResponse {
        val address = users.requireValidEmail(rawEmail)
        val policy = properties.magicLink
        val secret = Tokens.random()
        val issued = checkNotNull(transactions.execute { issue(address, secret) })
        // The client page posts the token; a mail preview that follows the link cannot use it up.
        val link = "${web.clientUrl}/auth/callback?token=$secret"
        if (policy.logLinks) log.info("Sign-in link (local only): {}", link)
        try {
            mailer.send(address, link)
        } catch (failure: MailException) {
            log.warn("Could not mail a sign-in link: {}", failure.javaClass.simpleName)
            // Locally the log has the link, so a missing mail server must not block anyone.
            if (!policy.logLinks) {
                withdraw(issued)
                throw BusinessException(AuthErrorCode.AUTH_EMAIL_SEND_FAILED)
            }
        } catch (failure: RuntimeException) {
            withdraw(issued)
            throw failure
        }
        // The mail is out, so the answer stays a success; older links would only stay usable until they expire.
        runCatching {
            transactions.executeWithoutResult {
                links.closeOpenBefore(address, issued.id, checkNotNull(issued.createdAt), clock.instant())
            }
        }.onFailure { log.warn("Could not close older sign-in links: {}", it.javaClass.simpleName) }
        return MagicLinkResponse(address, policy.resendAfter.toSeconds(), policy.ttl.toSeconds())
    }

    private fun withdraw(issued: MagicLink) {
        runCatching { transactions.executeWithoutResult { links.deleteById(issued.id) } }
            .onFailure { log.warn("Could not remove an unsent sign-in link: {}", it.javaClass.simpleName) }
    }

    // Under the address lock, so the wait and the daily cap hold when requests race.
    private fun issue(
        address: String,
        secret: String,
    ): MagicLink {
        links.lockAddress(address)
        val now = clock.instant()
        // No remaining seconds in the answer: anyone could otherwise learn when an address last asked for a link.
        if (isTooSoon(address)) throw BusinessException(AuthErrorCode.AUTH_MAGIC_LINK_TOO_SOON)
        if (links.countByEmailAndCreatedAtAfter(address, now.minus(DAY)) >= properties.magicLink.dailyLimit) {
            throw BusinessException(AuthErrorCode.AUTH_MAGIC_LINK_DAILY_LIMIT)
        }
        return links.saveAndFlush(MagicLink(address, Tokens.hash(secret), now.plus(properties.magicLink.ttl)))
    }

    private fun isTooSoon(address: String): Boolean {
        val last = links.findFirstByEmailOrderByCreatedAtDesc(address) ?: return false
        return checkNotNull(last.createdAt).plus(properties.magicLink.resendAfter).isAfter(clock.instant())
    }

    private companion object {
        val DAY: Duration = Duration.ofDays(1)
    }
}
