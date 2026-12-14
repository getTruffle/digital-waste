package app.gettruffle.domain.matching.controller

import app.gettruffle.domain.eligibility.dto.Verdict
import app.gettruffle.domain.matching.dto.FeedItemResponse
import app.gettruffle.domain.matching.dto.VerdictDetailResponse
import app.gettruffle.domain.matching.service.Feeds
import app.gettruffle.global.common.response.PageResponse
import app.gettruffle.global.security.AuthenticatedUser
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/me/feed")
class FeedController(
    private val feeds: Feeds,
) {
    @GetMapping
    fun feed(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(required = false) verdict: Verdict?,
        @RequestParam(defaultValue = "0") @Min(0) @Max(PageResponse.MAX_PAGE) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): PageResponse<FeedItemResponse> = feeds.feed(user.id, verdict, page, size)

    @GetMapping("/{announcementId}")
    fun detail(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable announcementId: UUID,
    ): VerdictDetailResponse = feeds.detail(user.id, announcementId)
}
