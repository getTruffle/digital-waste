package app.gettruffle.global.security

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.authority.SimpleGrantedAuthority
import java.util.UUID

data class AuthenticatedUser(
    val id: UUID,
    val sessionId: UUID,
    val admin: Boolean = false,
) {
    fun toAuthentication(): Authentication {
        val roles = listOfNotNull(SecurityConfig.USER_ROLE, SecurityConfig.ADMIN_ROLE.takeIf { admin })
        return UsernamePasswordAuthenticationToken.authenticated(
            this,
            null,
            roles.map { SimpleGrantedAuthority("ROLE_$it") },
        )
    }
}
