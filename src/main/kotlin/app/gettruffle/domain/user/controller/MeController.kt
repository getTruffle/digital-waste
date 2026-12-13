package app.gettruffle.domain.user.controller

import app.gettruffle.domain.user.dto.MeResponse
import app.gettruffle.domain.user.dto.NotificationSettingsResponse
import app.gettruffle.domain.user.dto.ProfileResponse
import app.gettruffle.domain.user.dto.UpdateNotificationSettingsRequest
import app.gettruffle.domain.user.dto.UpdateProfileRequest
import app.gettruffle.domain.user.service.Users
import app.gettruffle.global.security.AuthenticatedUser
import app.gettruffle.global.security.SessionCookies
import jakarta.validation.Valid
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/me")
class MeController(
    private val users: Users,
    private val cookies: SessionCookies,
) {
    @GetMapping
    fun me(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ): MeResponse = users.me(user.id)

    @DeleteMapping
    fun delete(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ): ResponseEntity<Void> {
        users.delete(user.id)
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.expired().toString()).build()
    }

    @GetMapping("/profile")
    fun profile(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ): ProfileResponse = users.profile(user.id)

    @PutMapping("/profile")
    fun updateProfile(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: UpdateProfileRequest,
    ): ProfileResponse = users.updateProfile(user.id, request)

    @GetMapping("/notification-settings")
    fun notificationSettings(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ): NotificationSettingsResponse = users.notificationSettings(user.id)

    @PutMapping("/notification-settings")
    fun updateNotificationSettings(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: UpdateNotificationSettingsRequest,
    ): NotificationSettingsResponse = users.updateNotificationSettings(user.id, request)
}
