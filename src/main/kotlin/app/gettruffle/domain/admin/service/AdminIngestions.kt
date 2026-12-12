package app.gettruffle.domain.admin.service

import app.gettruffle.domain.admin.exception.AdminErrorCode
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.dto.IngestionRunResponse
import app.gettruffle.domain.ingestion.dto.IngestionStart
import app.gettruffle.domain.ingestion.service.AnnouncementIngestion
import app.gettruffle.domain.ingestion.service.IngestionRuns
import app.gettruffle.global.common.response.PageResponse
import app.gettruffle.global.error.BusinessException
import org.springframework.stereotype.Service

@Service
class AdminIngestions(
    private val ingestion: AnnouncementIngestion,
    private val runs: IngestionRuns,
) {
    fun list(
        page: Int,
        size: Int,
    ): PageResponse<IngestionRunResponse> = runs.list(page, size)

    fun start(source: Source): IngestionRunResponse =
        when (val result = ingestion.start(source)) {
            is IngestionStart.Started -> result.run
            IngestionStart.AlreadyRunning -> throw BusinessException(AdminErrorCode.INGESTION_ALREADY_RUNNING)
            IngestionStart.Unavailable -> throw BusinessException(AdminErrorCode.INGESTION_SOURCE_UNAVAILABLE)
        }
}
