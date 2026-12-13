package app.gettruffle.domain.announcement.service

// The interest field and region values the public list filters accept. Analysis implements it from the eligibility
// vocabulary, so this domain validates filters without depending on eligibility.
interface ProfileVocabulary {
    val interestFields: Set<String>
    val regions: Set<String>
}
