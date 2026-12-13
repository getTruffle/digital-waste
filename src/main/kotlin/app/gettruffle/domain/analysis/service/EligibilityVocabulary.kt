package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.service.ProfileVocabulary
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.Region
import org.springframework.stereotype.Component

@Component
class EligibilityVocabulary : ProfileVocabulary {
    override val interestFields: Set<String> = InterestField.entries.map { it.json() }.toSet()
    override val regions: Set<String> = Region.entries.map { it.json() }.toSet()
}
