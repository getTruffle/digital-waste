package app.gettruffle.domain.auth.controller

import app.gettruffle.domain.auth.dto.MagicLinkRequest
import app.gettruffle.domain.auth.dto.MagicLinkResponse
import app.gettruffle.domain.auth.dto.SessionResponse
import app.gettruffle.domain.auth.dto.SignInRequest
import app.gettruffle.domain.auth.service.MagicLinks
import app.gettruffle.domain.auth.service.SignIns
import app.gettruffle.domain.auth.service.UserSessions
import app.gettruffle.global.security.AuthenticatedUser
import app.gettruffle.global.security.SessionCookies
import jakarta.validation.Valid
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/auth")
class AuthController(
    private val magicLinks: MagicLinks,
    private val signIns: SignIns,
    private val sessions: UserSessions,
    private val cookies: SessionCookies,
) {
    // Reading the token makes the CSRF filter write the XSRF-TOKEN cookie on this response.
    @GetMapping("/csrf")
    fun csrf(csrfToken: CsrfToken): ResponseEntity<Void> {
        csrfToken.token
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build()
    }

    @PostMapping("/magic-links")
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun magicLink(
        @Valid @RequestBody request: MagicLinkRequest,
    ): MagicLinkResponse = magicLinks.send(request.email)

    @PostMapping("/sign-in")
    fun signIn(
        @Valid @RequestBody request: SignInRequest,
    ): ResponseEntity<SessionResponse> {
        val signedIn = signIns.signIn(request.token, request.consents)
        return ResponseEntity
            .ok()
            .cacheControl(CacheControl.noStore())
            .header(
                HttpHeaders.SET_COOKIE,
                cookies.issue(signedIn.session.token, signedIn.session.expiresAt).toString(),
            ).body(signedIn.response)
    }

    @PostMapping("/sign-out")
    fun signOut(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ): ResponseEntity<Void> {
        sessions.close(user.sessionId)
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.expired().toString()).build()
    }
}
