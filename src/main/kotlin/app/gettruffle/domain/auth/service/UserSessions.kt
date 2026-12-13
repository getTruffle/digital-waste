package app.gettruffle.domain.auth.service

import app.gettruffle.domain.auth.config.AuthProperties
import app.gettruffle.domain.auth.dto.IssuedSession
import app.gettruffle.domain.auth.entity.UserSession
import app.gettruffle.domain.auth.repository.UserSessionRepository
import app.gettruffle.domain.user.service.Users
import app.gettruffle.global.security.AuthenticatedUser
import app.gettruffle.global.security.SessionAuthenticator
import org.springframework.security.core.Authentication
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.util.UUID

@Service
class UserSessions(
    private val sessions: UserSessionRepository,
    private val users: Users,
    private val properties: AuthProperties,
    private val clock: Clock,
) {
    @Transactional
    fun open(userId: UUID): IssuedSession {
        val now = clock.instant()
        val token = PREFIX + Tokens.random()
        val session =
            sessions.save(
                UserSession(userId, Tokens.hash(token), now.plus(properties.session.absoluteTimeout), now),
            )
        return IssuedSession(token, session.expiresAt)
    }

    // Writes at most every few minutes per session, so reads do not turn into a write per request.
    @Transactional
    fun authenticate(token: String): AuthenticatedUser? {
        if (!token.startsWith(PREFIX)) return null
        val session = sessions.findByTokenHash(Tokens.hash(token)) ?: return null
        val now = clock.instant()
        if (!session.isActive(now, properties.session.idleTimeout)) return null
        if (!session.lastUsedAt.plus(TOUCH_INTERVAL).isAfter(now)) {
            session.touch(now)
            users.touch(session.userId)
        }
        // Admin stays off until admin calls are written to an access log.
        return AuthenticatedUser(session.userId, session.id)
    }

    @Transactional
    fun close(sessionId: UUID) {
        sessions.deleteById(sessionId)
    }

    @Transactional
    fun deleteInactive(): Int {
        val now = clock.instant()
        return sessions.deleteInactive(now, now.minus(properties.session.idleTimeout))
    }

    private companion object {
        const val PREFIX = "ts_"
        val TOUCH_INTERVAL: Duration = Duration.ofMinutes(5)
    }
}

@Component
class UserSessionAuthenticator(
    private val sessions: UserSessions,
) : SessionAuthenticator {
    override fun authenticate(token: String): Authentication? = sessions.authenticate(token)?.toAuthentication()
}
