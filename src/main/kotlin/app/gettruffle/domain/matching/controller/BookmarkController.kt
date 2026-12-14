package app.gettruffle.domain.matching.controller

import app.gettruffle.domain.matching.dto.BookmarkResponse
import app.gettruffle.domain.matching.service.SavedAnnouncements
import app.gettruffle.global.common.response.PageResponse
import app.gettruffle.global.security.AuthenticatedUser
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/me/bookmarks")
class BookmarkController(
    private val saved: SavedAnnouncements,
) {
    @GetMapping
    fun list(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(defaultValue = "0") @Min(0) @Max(PageResponse.MAX_PAGE) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): PageResponse<BookmarkResponse> = saved.page(user.id, page, size)

    @PutMapping("/{announcementId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun save(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable announcementId: UUID,
    ) = saved.save(user.id, announcementId)

    @DeleteMapping("/{announcementId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable announcementId: UUID,
    ) = saved.remove(user.id, announcementId)
}
