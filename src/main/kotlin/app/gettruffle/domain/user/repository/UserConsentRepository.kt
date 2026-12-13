package app.gettruffle.domain.user.repository

import app.gettruffle.domain.user.entity.UserConsent
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface UserConsentRepository : JpaRepository<UserConsent, UUID> {
    fun findAllByUserId(userId: UUID): List<UserConsent>
}
