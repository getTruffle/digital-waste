package app.gettruffle.domain.admin.controller

import app.gettruffle.domain.admin.dto.StartIngestionRequest
import app.gettruffle.domain.admin.service.AdminIngestions
import app.gettruffle.domain.ingestion.dto.IngestionRunResponse
import app.gettruffle.global.common.response.PageResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/admin/ingestion-runs")
class AdminIngestionRunController(
    private val ingestions: AdminIngestions,
) {
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") @Min(0) @Max(PageResponse.MAX_PAGE) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): PageResponse<IngestionRunResponse> = ingestions.list(page, size)

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun start(
        @Valid @RequestBody request: StartIngestionRequest,
    ): IngestionRunResponse = ingestions.start(request.source)
}
