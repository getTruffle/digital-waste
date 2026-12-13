package app.gettruffle.domain.analysis.client

// The one contract analysis needs from an LLM provider. Requests carry public announcement data only.
fun interface LanguageModel {
    fun complete(request: ModelRequest): ModelResponse
}

data class ModelRequest(
    val system: String,
    val input: String,
    val outputSchema: String,
    val maxOutputTokens: Int,
)

data class ModelResponse(
    val text: String,
    val model: String,
    val inputTokens: Int,
    val outputTokens: Int,
)

// A provider call that failed (timeout, rate limit, server error); the worker retries it later.
class LanguageModelException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
