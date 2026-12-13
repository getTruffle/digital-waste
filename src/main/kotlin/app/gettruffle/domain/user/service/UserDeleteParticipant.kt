package app.gettruffle.domain.user.service

import java.util.UUID

// Implemented by auth to drop magic links by email before the account row is deleted (they have no foreign key).
fun interface UserDeleteParticipant {
    fun onUserDelete(
        userId: UUID,
        email: String,
    )
}
