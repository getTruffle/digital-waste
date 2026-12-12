package app.gettruffle.support

import app.gettruffle.global.security.AuthenticatedUser
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import org.springframework.test.web.servlet.request.RequestPostProcessor
import java.util.UUID

fun asUser(id: UUID): RequestPostProcessor = signedIn(AuthenticatedUser(id, UUID.randomUUID()))

fun asAdmin(id: UUID): RequestPostProcessor = signedIn(AuthenticatedUser(id, UUID.randomUUID(), admin = true))

private fun signedIn(user: AuthenticatedUser): RequestPostProcessor {
    val authentication = authentication(user.toAuthentication())
    return RequestPostProcessor { request -> xsrf().postProcessRequest(authentication.postProcessRequest(request)) }
}
