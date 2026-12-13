package app.gettruffle.domain.analysis.client

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

// Marks every condition AMBIGUOUS and leaves the summary empty, so local runs never produce a confident verdict.
@Component
@ConditionalOnProperty(name = ["app.analysis.model.provider"], havingValue = StubLanguageModel.PROVIDER)
class StubLanguageModel : LanguageModel {
    override fun complete(request: ModelRequest): ModelResponse = ModelResponse(OUTPUT, MODEL, 0, 0)

    companion object {
        const val PROVIDER = "stub"
        const val MODEL = "stub"
        const val OUTPUT =
            """{"schemaVersion":1,"summary":{"target":null,"benefit":null,"deadline":null,"documents":[]},""" +
                """"conditions":{"age":{"status":"ambiguous"},"region":{"status":"ambiguous"},""" +
                """"stage":{"status":"ambiguous"},"others":[]}}"""
    }
}
