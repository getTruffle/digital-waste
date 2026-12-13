package app.gettruffle.domain.announcement.config

import app.gettruffle.domain.announcement.dto.Source
import org.springframework.boot.context.properties.ConfigurationProperties

// Sources whose AI summary is withheld from public responses: the switch for D16 should a legal check find summaries
// of KOGL type 3 (no-derivatives) data not allowed.
@ConfigurationProperties("app.announcement")
data class AnnouncementProperties(
    val summaryHiddenSources: Set<Source> = emptySet(),
)
