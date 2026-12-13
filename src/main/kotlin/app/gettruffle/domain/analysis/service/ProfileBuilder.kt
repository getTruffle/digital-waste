package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.ProfileDraft
import app.gettruffle.domain.announcement.dto.ProfileInput
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Turns an original into its common-format copy. A seam so a copy that fails to build can be exercised in tests.
fun interface ProfileBuilder {
    fun build(input: ProfileInput): ProfileDraft
}

@Component
class RuleProfileBuilder(
    private val json: JsonMapper,
) : ProfileBuilder {
    override fun build(input: ProfileInput): ProfileDraft = SourceProfiles.build(input, json)
}
