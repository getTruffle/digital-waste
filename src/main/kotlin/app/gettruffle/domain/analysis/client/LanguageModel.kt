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

// finished is false when the model stopped before the end of its answer (output limit, refusal); the call is billed
// all the same, so the tokens still reach the daily caps.
data class ModelResponse(
    val text: String,
    val model: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val finished: Boolean = true,
    val stopReason: String? = null,
)

// A provider call that failed (timeout, rate limit, server error); the worker retries it later. Busy means the
// provider asked us to slow down (rate limit, overload); unavailable means the account or model cannot be used (key,
// billing, permission, unknown model) until an operator acts. Neither is the announcement's fault. Transient means a
// server error or a lost connection: an outage when every call fails so, the announcement's own trouble otherwise.
class LanguageModelException(
    message: String,
    cause: Throwable? = null,
    val busy: Boolean = false,
    val unavailable: Boolean = false,
    val transient: Boolean = false,
) : RuntimeException(message, cause)
