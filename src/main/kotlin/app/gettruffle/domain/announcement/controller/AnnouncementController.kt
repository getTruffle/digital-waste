package app.gettruffle.domain.announcement.controller

import app.gettruffle.domain.announcement.dto.AnnouncementDetailResponse
import app.gettruffle.domain.announcement.dto.AnnouncementFilter
import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.AnnouncementStatus
import app.gettruffle.domain.announcement.dto.AnnouncementSummaryResponse
import app.gettruffle.domain.announcement.dto.SitemapEntry
import app.gettruffle.domain.announcement.service.Announcements
import app.gettruffle.global.common.response.PageResponse
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Size
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Duration
import java.util.UUID

@RestController
@RequestMapping("/api/v1/announcements")
class AnnouncementController(
    private val announcements: Announcements,
) {
    @GetMapping
    fun list(
        @RequestParam(required = false) status: AnnouncementStatus?,
        @RequestParam(required = false) @Size(max = MAX_VALUES) kind: List<AnnouncementKind>?,
        @RequestParam(required = false) @Size(max = MAX_VALUES) interestField: List<
            @Size(max = 30)
            String,
        >?,
        @RequestParam(required = false) @Size(max = 30) region: String?,
        @RequestParam(defaultValue = "0") @Min(0) @Max(PageResponse.MAX_PAGE) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ResponseEntity<PageResponse<AnnouncementSummaryResponse>> {
        val filter = AnnouncementFilter(kind.orEmpty().toSet(), interestField.orEmpty().toSet(), region)
        return cached(announcements.list(status, filter, page, size))
    }

    @GetMapping("/sitemap")
    fun sitemap(): ResponseEntity<List<SitemapEntry>> = cached(announcements.sitemap())

    @GetMapping("/{id}")
    fun get(
        @PathVariable id: UUID,
    ): ResponseEntity<AnnouncementDetailResponse> = cached(announcements.get(id))

    private fun <T : Any> cached(body: T): ResponseEntity<T> = ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(body)

    private companion object {
        val PUBLIC_CACHE: CacheControl = CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic()
        const val MAX_VALUES = 20
    }
}
