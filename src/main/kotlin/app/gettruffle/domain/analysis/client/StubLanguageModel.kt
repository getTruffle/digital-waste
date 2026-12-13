package app.gettruffle.domain.analysis.client

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

// Marks every condition AMBIGUOUS and leaves the summary empty, so local runs never produce a confident verdict. It
// answers in the schema version the request asks for.
@Component
@ConditionalOnProperty(name = ["app.analysis.model.provider"], havingValue = StubLanguageModel.PROVIDER)
class StubLanguageModel : LanguageModel {
    override fun complete(request: ModelRequest): ModelResponse {
        val version =
            SCHEMA_VERSION
                .find(request.outputSchema)
                ?.groupValues
                ?.get(1)
                ?.toInt() ?: 1
        val attributes = if (version >= 2) ATTRIBUTES else ""
        return ModelResponse(
            """{"schemaVersion":$version,"summary":{"target":null,"benefit":null,"deadline":null,"documents":[]},""" +
                attributes + CONDITIONS,
            MODEL,
            0,
            0,
        )
    }

    companion object {
        const val PROVIDER = "stub"
        const val MODEL = "stub"
        private val SCHEMA_VERSION = Regex(""""schemaVersion"\s*:\s*\{\s*"const"\s*:\s*(\d+)""")
        private const val ATTRIBUTES =
            """"attributes":{"newLoan":null,"newLoanEvidence":null,""" + """"applicantType":"unknown"},"""
        private const val CONDITIONS =
            """"conditions":{"age":{"status":"ambiguous"},"region":{"status":"ambiguous"},""" +
                """"stage":{"status":"ambiguous"},"others":[]}}"""
    }
}
