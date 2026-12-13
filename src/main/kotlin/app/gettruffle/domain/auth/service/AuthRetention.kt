package app.gettruffle.domain.auth.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

@Service
class AuthRetention(
    private val sessions: UserSessions,
    private val links: MagicLinks,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun purge() {
        val closed = sessions.deleteInactive()
        val expired = links.deleteExpired()
        log.info("Auth data purged: sessions={} links={}", closed, expired)
    }
}
