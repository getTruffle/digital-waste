package app.gettruffle.domain.admin.dto

import app.gettruffle.domain.announcement.dto.Source

data class StartIngestionRequest(
    val source: Source,
)
