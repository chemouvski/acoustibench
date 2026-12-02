package com.acoustibench.core.ai

import java.net.HttpURLConnection
import java.net.URI
import kotlin.math.min
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Supported frontier LLM API wire formats.
 */
enum class FrontierProvider {
    GEMINI,
    OPENAI_COMPATIBLE,
}

/**
 * Endpoint and retry settings for [LiveFrontierCoachAdapter].
 */
data class FrontierModelConfig(
    val provider: FrontierProvider,
    val endpointUrl: String,
    val model: String,
    val apiKey: String,
    val timeoutMs: Int = 15_000,
    val maxRepairAttempts: Int = 1,
    val temperature: Double = 0.2,
) {
    init {
        require(endpointUrl.isNotBlank()) { "endpointUrl must not be blank" }
        require(model.isNotBlank()) { "model must not be blank" }
        require(timeoutMs in 1_000..120_000) { "timeoutMs must be in 1000..120000, got $timeoutMs" }
        require(maxRepairAttempts in 0..3) { "maxRepairAttempts must be in 0..3, got $maxRepairAttempts" }
        require(temperature.isFinite() && temperature in 0.0..2.0) {
            "temperature must be in [0.0, 2.0], got $temperature"
        }
    }

    companion object {
        fun gemini(
            apiKey: String,
            model: String = "gemini-2.5-flash",
            timeoutMs: Int = 15_000,
            maxRepairAttempts: Int = 1,
        ): FrontierModelConfig =
            FrontierModelConfig(
                provider = FrontierProvider.GEMINI,
                endpointUrl = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
                model = model,
                apiKey = apiKey,
                timeoutMs = timeoutMs,
                maxRepairAttempts = maxRepairAttempts,
            )

        fun openAiCompatible(
            apiKey: String,
            model: String,
            endpointUrl: String = "https://api.openai.com/v1/chat/completions",
            timeoutMs: Int = 15_000,
            maxRepairAttempts: Int = 1,
        ): FrontierModelConfig =
            FrontierModelConfig(
                provider = FrontierProvider.OPENAI_COMPATIBLE,
                endpointUrl = endpointUrl,
                model = model,
                apiKey = apiKey,
                timeoutMs = timeoutMs,
                maxRepairAttempts = maxRepairAttempts,
            )
    }
}

data class LlmHttpResponse(
    val statusCode: Int,
    val body: String,
)

/**
 * Minimal pure-JVM / Android-compatible HTTP POST boundary so unit tests can mock LLM responses
 * without hitting the network.
 */
fun interface FrontierLlmTransport {
    fun postJson(
        url: String,
        headers: Map<String, String>,
        jsonBody: String,
        timeoutMs: Int,
    ): LlmHttpResponse
}

/**
 * [FrontierLlmTransport] backed by [HttpURLConnection] (supported on both JVM 17 and Android API 31+).
 */
class HttpUrlConnectionFrontierTransport(
    private val maxResponseBytes: Int = 262_144,
) : FrontierLlmTransport {
    init {
        require(maxResponseBytes >= 1024) { "maxResponseBytes must be >= 1024" }
    }

    override fun postJson(
        url: String,
        headers: Map<String, String>,
        jsonBody: String,
        timeoutMs: Int,
    ): LlmHttpResponse {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.doOutput = true
            for ((k, v) in headers) {
                connection.setRequestProperty(k, v)
            }
            val payloadBytes = jsonBody.toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(payloadBytes.size)
            connection.outputStream.use { out ->
                out.write(payloadBytes)
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body =
                if (stream == null) {
                    ""
                } else {
                    stream.use { input ->
                        val buffer = ByteArray(maxResponseBytes)
                        var offset = 0
                        while (offset < buffer.size) {
                            val read = input.read(buffer, offset, buffer.size - offset)
                            if (read <= 0) break
                            offset += read
                        }
                        String(buffer, 0, offset, Charsets.UTF_8)
                    }
                }
            LlmHttpResponse(statusCode = status, body = body)
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * Live Frontier Model adapter calling Gemini or OpenAI-compatible JSON endpoints, parsing via
 * [CoachPlanJsonParser.extractAndParse], validating with [CoachPlanValidator], and executing an
 * automatic structured repair loop on invalid model proposals.
 */
class LiveFrontierCoachAdapter(
    private val config: FrontierModelConfig,
    private val transport: FrontierLlmTransport = HttpUrlConnectionFrontierTransport(),
    private val validationConfig: PlanValidationConfig = PlanValidationConfig(),
) : AcousticCoachAdapter {
    override val mode: CoachMode = CoachMode.LIVE_FRONTIER

    override fun proposePlan(request: CoachRequest): CoachAdapterResult {
        val providerLabel = "${config.provider.name} (${config.model})"
        val attempts = mutableListOf<CoachAttemptRecord>()

        if (config.apiKey.isBlank()) {
            attempts +=
                CoachAttemptRecord(
                    attemptNumber = 1,
                    isRepairRound = false,
                    providerLabel = providerLabel,
                    outcome = CoachAttemptOutcome.TRANSPORT_ERROR,
                    detail = "Frontier model API key is blank.",
                )
            return CoachAdapterResult.Failure(
                reason = "Frontier model API key is blank",
                trace =
                    CoachExecutionTrace(
                        mode = CoachMode.LIVE_FRONTIER,
                        providerLabel = providerLabel,
                        promptSummary = request.userGoal.trim(),
                        promptCharCount = 0,
                        attempts = attempts,
                        repairRounds = 0,
                    ),
            )
        }

        val basePrompt = CoachPromptSerializer.serialize(request)
        var currentPrompt = basePrompt
        val effectiveValidationConfig =
            validationConfig.copy(
                maxTotalPanels = min(request.maxTotalPanels, validationConfig.maxTotalPanels),
                maxNewPanelsPerPlan = min(request.maxPanelsToAdd, validationConfig.maxNewPanelsPerPlan),
            )
        var lastErrors: List<ValidationError> = emptyList()

        fun buildTrace(): CoachExecutionTrace =
            CoachExecutionTrace(
                mode = CoachMode.LIVE_FRONTIER,
                providerLabel = providerLabel,
                promptSummary = request.userGoal.trim(),
                promptCharCount = basePrompt.length,
                attempts = attempts.toList(),
                repairRounds = attempts.count { it.isRepairRound },
            )

        for (attempt in 0..config.maxRepairAttempts) {
            val attemptNumber = attempt + 1
            val isRepair = attempt > 0
            val requestBody = buildProviderRequestBody(currentPrompt)
            val headers = buildHeaders()
            val response =
                try {
                    transport.postJson(
                        url = config.endpointUrl,
                        headers = headers,
                        jsonBody = requestBody,
                        timeoutMs = config.timeoutMs,
                    )
                } catch (ex: Exception) {
                    val safeDetail =
                        CoachDecisionTranscriptBuilder.sanitizeSecret(
                            "Frontier model transport error: ${ex.message ?: ex::class.simpleName}",
                            config.apiKey,
                        )
                    attempts +=
                        CoachAttemptRecord(
                            attemptNumber = attemptNumber,
                            isRepairRound = isRepair,
                            providerLabel = providerLabel,
                            outcome = CoachAttemptOutcome.TRANSPORT_ERROR,
                            detail = safeDetail,
                        )
                    return CoachAdapterResult.Failure(
                        reason = safeDetail,
                        trace = buildTrace(),
                    )
                }

            if (response.statusCode !in 200..299) {
                val safeReason =
                    CoachDecisionTranscriptBuilder.sanitizeSecret(
                        "Frontier model HTTP ${response.statusCode}: ${response.body.take(240)}",
                        config.apiKey,
                    )
                attempts +=
                    CoachAttemptRecord(
                        attemptNumber = attemptNumber,
                        isRepairRound = isRepair,
                        providerLabel = providerLabel,
                        outcome = CoachAttemptOutcome.HTTP_ERROR,
                        httpStatusCode = response.statusCode,
                        detail = safeReason,
                    )
                return CoachAdapterResult.Failure(
                    reason = safeReason,
                    trace = buildTrace(),
                )
            }

            val assistantText = extractAssistantContent(response.body)
            if (assistantText == null) {
                val err =
                    listOf(
                        ValidationError(
                            code = ValidationErrorCode.MALFORMED_JSON,
                            actionIndex = null,
                            message = "Provider response did not contain assistant text",
                        ),
                    )
                lastErrors = err
                attempts +=
                    CoachAttemptRecord(
                        attemptNumber = attemptNumber,
                        isRepairRound = isRepair,
                        providerLabel = providerLabel,
                        outcome = CoachAttemptOutcome.UNREADABLE_PAYLOAD,
                        httpStatusCode = response.statusCode,
                        validationErrors = err,
                        detail = "Provider response did not contain assistant text.",
                    )
                if (attempt < config.maxRepairAttempts) {
                    currentPrompt = CoachPromptSerializer.serializeRepairPrompt(basePrompt, response.body, err)
                    continue
                }
                return CoachAdapterResult.Failure(
                    reason = "Frontier model returned unreadable response payload",
                    errors = err,
                    trace = buildTrace(),
                )
            }

            val parsed = CoachPlanJsonParser.extractAndParse(assistantText, CoachMode.LIVE_FRONTIER)
            if (parsed is CoachPlanParseResult.Failure) {
                lastErrors = parsed.errors
                attempts +=
                    CoachAttemptRecord(
                        attemptNumber = attemptNumber,
                        isRepairRound = isRepair,
                        providerLabel = providerLabel,
                        outcome = CoachAttemptOutcome.PARSE_FAILED,
                        httpStatusCode = response.statusCode,
                        validationErrors = parsed.errors,
                        detail =
                            CoachDecisionTranscriptBuilder.sanitizeSecret(
                                parsed.errors.joinToString("; ") { it.message },
                                config.apiKey,
                            ),
                    )
                if (attempt < config.maxRepairAttempts) {
                    currentPrompt = CoachPromptSerializer.serializeRepairPrompt(basePrompt, assistantText, parsed.errors)
                    continue
                }
                return CoachAdapterResult.Failure(
                    reason = "Frontier model JSON failed schema parsing after ${attempt + 1} attempt(s)",
                    errors = parsed.errors,
                    trace = buildTrace(),
                )
            }

            val plan = (parsed as CoachPlanParseResult.Success).plan
            when (val validated = CoachPlanValidator.validate(request.scene, plan, effectiveValidationConfig)) {
                is PlanValidationResult.Valid -> {
                    attempts +=
                        CoachAttemptRecord(
                            attemptNumber = attemptNumber,
                            isRepairRound = isRepair,
                            providerLabel = providerLabel,
                            outcome = CoachAttemptOutcome.ACCEPTED,
                            httpStatusCode = response.statusCode,
                            detail = "Parsed plan '${validated.plan.planId}' (${validated.plan.actions.size} action(s)).",
                            proposedActionCount = validated.plan.actions.size,
                        )
                    return CoachAdapterResult.Success(
                        plan = validated.plan,
                        validatedScene = validated.resultingScene,
                        trace = buildTrace(),
                    )
                }
                is PlanValidationResult.Invalid -> {
                    lastErrors = validated.errors
                    attempts +=
                        CoachAttemptRecord(
                            attemptNumber = attemptNumber,
                            isRepairRound = isRepair,
                            providerLabel = providerLabel,
                            outcome = CoachAttemptOutcome.VALIDATION_FAILED,
                            httpStatusCode = response.statusCode,
                            validationErrors = validated.errors,
                            detail =
                                CoachDecisionTranscriptBuilder.sanitizeSecret(
                                    validated.errors.joinToString("; ") { "${it.code.name}: ${it.message}" },
                                    config.apiKey,
                                ),
                            proposedActionCount = plan.actions.size,
                        )
                    if (attempt < config.maxRepairAttempts) {
                        currentPrompt =
                            CoachPromptSerializer.serializeRepairPrompt(basePrompt, assistantText, validated.errors)
                        continue
                    }
                    return CoachAdapterResult.Failure(
                        reason = "Frontier model plan failed validation after ${attempt + 1} attempt(s)",
                        errors = validated.errors,
                        trace = buildTrace(),
                    )
                }
            }
        }

        return CoachAdapterResult.Failure(
            reason = "Frontier model plan failed validation",
            errors = lastErrors,
            trace = buildTrace(),
        )
    }

    private fun buildHeaders(): Map<String, String> =
        when (config.provider) {
            FrontierProvider.GEMINI ->
                mapOf(
                    "Content-Type" to "application/json",
                    "x-goog-api-key" to config.apiKey,
                )
            FrontierProvider.OPENAI_COMPATIBLE ->
                mapOf(
                    "Content-Type" to "application/json",
                    "Authorization" to "Bearer ${config.apiKey}",
                )
        }

    private fun buildProviderRequestBody(prompt: String): String {
        val root =
            when (config.provider) {
                FrontierProvider.GEMINI ->
                    buildJsonObject {
                        putJsonObject("systemInstruction") {
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", SYSTEM_INSTRUCTION) })
                            }
                        }
                        putJsonArray("contents") {
                            add(
                                buildJsonObject {
                                    put("role", "user")
                                    putJsonArray("parts") {
                                        add(buildJsonObject { put("text", prompt) })
                                    }
                                },
                            )
                        }
                        putJsonObject("generationConfig") {
                            put("temperature", config.temperature)
                            put("responseMimeType", "application/json")
                        }
                    }
                FrontierProvider.OPENAI_COMPATIBLE ->
                    buildJsonObject {
                        put("model", config.model)
                        put("temperature", config.temperature)
                        putJsonObject("response_format") {
                            put("type", "json_object")
                        }
                        putJsonArray("messages") {
                            add(
                                buildJsonObject {
                                    put("role", "system")
                                    put("content", SYSTEM_INSTRUCTION)
                                },
                            )
                            add(
                                buildJsonObject {
                                    put("role", "user")
                                    put("content", prompt)
                                },
                            )
                        }
                    }
            }
        return Json.encodeToString(JsonElement.serializer(), root)
    }

    private fun extractAssistantContent(responseBody: String): String? {
        val root =
            try {
                Json.parseToJsonElement(responseBody) as? JsonObject ?: return null
            } catch (_: Exception) {
                return null
            }
        return when (config.provider) {
            FrontierProvider.GEMINI -> {
                val candidates = root["candidates"] as? JsonArray ?: return null
                val first = candidates.firstOrNull() as? JsonObject ?: return null
                val content = first["content"] as? JsonObject ?: return null
                val parts = content["parts"] as? JsonArray ?: return null
                val texts =
                    parts.mapNotNull { part ->
                        val obj = part as? JsonObject ?: return@mapNotNull null
                        (obj["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    }
                if (texts.isEmpty()) null else texts.joinToString("\n")
            }
            FrontierProvider.OPENAI_COMPATIBLE -> {
                val choices = root["choices"] as? JsonArray ?: return null
                val first = choices.firstOrNull() as? JsonObject ?: return null
                val message = first["message"] as? JsonObject ?: return null
                val contentElem = message["content"] ?: return null
                when (contentElem) {
                    is JsonPrimitive -> contentElem.takeIf { it.isString }?.content
                    is JsonArray -> {
                        val texts =
                            contentElem.mapNotNull { part ->
                                val obj = part as? JsonObject ?: return@mapNotNull null
                                (obj["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                            }
                        if (texts.isEmpty()) null else texts.joinToString("\n")
                    }
                    else -> null
                }
            }
        }
    }

    companion object {
        const val SYSTEM_INSTRUCTION =
            "You are AcoustiBench AI Acoustic Coach. Reply ONLY with a single valid JSON object matching the requested schema, obeying room bounds, flush wall-mount coordinates, material categories, and panel budgets."
    }
}
