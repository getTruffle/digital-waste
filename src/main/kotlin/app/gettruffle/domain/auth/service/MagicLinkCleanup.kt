package app.gettruffle.domain.auth.service

import app.gettruffle.domain.auth.repository.MagicLinkRepository
import app.gettruffle.domain.user.service.UserDeleteParticipant
import org.springframework.stereotype.Component
import java.util.UUID

// Links carry the address but no foreign key (they exist before the account), so withdrawal removes them by address.
@Component
class MagicLinkCleanup(
    private val links: MagicLinkRepository,
) : UserDeleteParticipant {
    override fun onUserDelete(
        userId: UUID,
        email: String,
    ) {
        // Waits for a link request to the same address still in flight, so its row cannot outlive the account.
        links.lockAddress(email)
        links.deleteAllOf(email)
    }
}
