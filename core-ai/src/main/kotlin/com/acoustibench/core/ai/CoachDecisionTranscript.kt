package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.acoustics.MaterialCatalog
import java.util.Locale

enum class CoachAttemptOutcome {
    ACCEPTED,
    TRANSPORT_ERROR,
    HTTP_ERROR,
    UNREADABLE_PAYLOAD,
    PARSE_FAILED,
    VALIDATION_FAILED,
}

/**
 * Single attempt executed by a coach adapter before acceptance, repair, or failure.
 */
data class CoachAttemptRecord(
    val attemptNumber: Int,
    val isRepairRound: Boolean,
    val providerLabel: String,
    val outcome: CoachAttemptOutcome,
    val httpStatusCode: Int? = null,
    val validationErrors: List<ValidationError> = emptyList(),
    val detail: String,
    val proposedActionCount: Int? = null,
)

/**
 * Execution telemetry collected by [LiveFrontierCoachAdapter] or [OfflineDemoCoach].
 */
data class CoachExecutionTrace(
    val mode: CoachMode,
    val providerLabel: String,
    val promptSummary: String,
    val promptCharCount: Int,
    val attempts: List<CoachAttemptRecord>,
    val repairRounds: Int,
    val candidateProbesEvaluated: Int = 0,
    val candidateProbesRejected: Int = 0,
)

enum class TranscriptStepStatus {
    INFO,
    PASS,
    WARN,
    ERROR,
}

/**
 * Single human-readable step in the "How the Coach Decided" decision loop.
 */
data class CoachTranscriptStep(
    val index: Int,
    val stage: String,
    val title: String,
    val detail: String,
    val status: TranscriptStepStatus,
)

/**
 * Concise ordered transcript of how the AI coach produced and validated its plan.
 */
data class CoachDecisionTranscript(
    val requestedMode: CoachMode,
    val actualMode: CoachMode,
    val usedFallback: Boolean,
    val headline: String,
    val steps: List<CoachTranscriptStep>,
)

/**
 * Builds a concise, secret-redacted [CoachDecisionTranscript] from `:core-ai` execution data.
 */
object CoachDecisionTranscriptBuilder {
    fun sanitizeSecret(
        text: String,
        secret: String?,
    ): String {
        if (secret.isNullOrBlank()) {
            return text
        }
        val trimmed = secret.trim()
        var sanitized = text.replace(secret, "[REDACTED]")
        if (trimmed.isNotEmpty() && trimmed != secret) {
            sanitized = sanitized.replace(trimmed, "[REDACTED]")
        }
        return sanitized
    }

    fun build(
        request: CoachRequest,
        result: CoachAdapterResult,
        secretToRedact: String? = null,
    ): CoachDecisionTranscript {
        val mode =
            when (result) {
                is CoachAdapterResult.Success -> result.plan.mode
                is CoachAdapterResult.Failure -> result.trace?.mode ?: CoachMode.OFFLINE_DEMO
            }
        val report =
            CoachExecutionReport(
                requestedMode = mode,
                actualMode = mode,
                usedFallback = false,
                fallbackReason = null,
                result = result,
                liveTrace = result.trace?.takeIf { it.mode == CoachMode.LIVE_FRONTIER },
                fallbackTrace = result.trace?.takeIf { it.mode == CoachMode.OFFLINE_DEMO },
            )
        return build(request = request, report = report, secretToRedact = secretToRedact)
    }

    fun build(
        request: CoachRequest,
        report: CoachExecutionReport,
        secretToRedact: String? = null,
    ): CoachDecisionTranscript {
        val steps = mutableListOf<CoachTranscriptStep>()
        var nextIndex = 1

        fun addStep(
            stage: String,
            title: String,
            detail: String,
            status: TranscriptStepStatus,
        ) {
            steps +=
                CoachTranscriptStep(
                    index = nextIndex++,
                    stage = stage,
                    title = sanitizeSecret(title, secretToRedact),
                    detail = sanitizeSecret(detail, secretToRedact),
                    status = status,
                )
        }

        val rt1k = request.analysis.bandMetrics.getValue(FrequencyBand.MID_1000).eyringRt60SecondsEstimate
        val untreatedFirstOrder =
            request.analysis.reflectionPaths.count { it.order == 1 && it.interceptedBaffleIds.isEmpty() }
        val liveTrace = report.liveTrace
        val offlineTrace = report.fallbackTrace ?: report.result.trace?.takeIf { it.mode == CoachMode.OFFLINE_DEMO }

        val promptMeta =
            if (liveTrace != null) {
                "${liveTrace.promptCharCount} chars sent to ${liveTrace.providerLabel}"
            } else {
                "Deterministic offline request"
            }
        addStep(
            stage = "Prompt",
            title = "Serialized room geometry & KPIs",
            detail =
                String.format(
                    Locale.US,
                    "%s: RT60 %.2f s, %d flutter risk(s), %d untreated 1st-order hit(s), goal max %d panel(s) (%s).",
                    request.scene.name,
                    rt1k,
                    request.analysis.flutterEchoRisks.size,
                    untreatedFirstOrder,
                    request.maxPanelsToAdd,
                    promptMeta,
                ),
            status = TranscriptStepStatus.INFO,
        )

        if (liveTrace != null) {
            liveTrace.attempts.forEachIndexed { idx, attempt ->
                if (attempt.isRepairRound) {
                    val prevErrors = liveTrace.attempts.getOrNull(idx - 1)?.validationErrors.orEmpty()
                    val errorSummary =
                        if (prevErrors.isEmpty()) {
                            "Previous response rejected; requesting strict JSON repair."
                        } else {
                            "Fed back ${formatErrors(prevErrors)} to ${attempt.providerLabel}."
                        }
                    addStep(
                        stage = "Repair #${attempt.attemptNumber - 1}",
                        title = "Sent validation feedback to ${attempt.providerLabel}",
                        detail = errorSummary,
                        status = TranscriptStepStatus.WARN,
                    )
                }

                when (attempt.outcome) {
                    CoachAttemptOutcome.ACCEPTED -> {
                        val actionCount = attempt.proposedActionCount ?: 0
                        addStep(
                            stage = "Model JSON",
                            title = "Attempt #${attempt.attemptNumber}: parsed $actionCount action(s)",
                            detail = attempt.detail,
                            status = TranscriptStepStatus.PASS,
                        )
                        addStep(
                            stage = "Validator",
                            title = "CoachPlanValidator passed",
                            detail = "Bounds, flush wall mounts, clearances, materials, and panel budget verified.",
                            status = TranscriptStepStatus.PASS,
                        )
                    }

                    CoachAttemptOutcome.PARSE_FAILED -> {
                        val errDetail =
                            if (attempt.validationErrors.isNotEmpty()) {
                                formatErrors(attempt.validationErrors)
                            } else {
                                attempt.detail
                            }
                        addStep(
                            stage = "Model JSON",
                            title = "Attempt #${attempt.attemptNumber}: JSON/schema parse failed",
                            detail = errDetail,
                            status = TranscriptStepStatus.ERROR,
                        )
                    }

                    CoachAttemptOutcome.VALIDATION_FAILED -> {
                        val hasFollowUp = idx < liveTrace.attempts.lastIndex
                        val errDetail =
                            if (attempt.validationErrors.isNotEmpty()) {
                                formatErrors(attempt.validationErrors)
                            } else {
                                attempt.detail
                            }
                        addStep(
                            stage = "Validator",
                            title = "Attempt #${attempt.attemptNumber}: rejected by CoachPlanValidator",
                            detail = errDetail,
                            status = if (hasFollowUp) TranscriptStepStatus.WARN else TranscriptStepStatus.ERROR,
                        )
                    }

                    CoachAttemptOutcome.HTTP_ERROR,
                    CoachAttemptOutcome.TRANSPORT_ERROR,
                    CoachAttemptOutcome.UNREADABLE_PAYLOAD,
                    -> {
                        addStep(
                            stage = "Model JSON",
                            title = "Attempt #${attempt.attemptNumber}: ${attempt.outcome.name}",
                            detail = attempt.detail,
                            status = TranscriptStepStatus.ERROR,
                        )
                    }
                }
            }
        }

        if (report.usedFallback) {
            addStep(
                stage = "Fallback",
                title = "Switched to Offline Demo Coach",
                detail = report.fallbackReason ?: "Live Frontier Coach unavailable; used deterministic offline coach.",
                status = TranscriptStepStatus.WARN,
            )
        }

        if (offlineTrace != null && (report.actualMode == CoachMode.OFFLINE_DEMO || report.usedFallback)) {
            addStep(
                stage = "Offline Rules",
                title = "Deterministic room diagnostics",
                detail =
                    "Evaluated ${offlineTrace.candidateProbesEvaluated} candidate slot(s) against 1st-order reflections & flutter axes" +
                        if (offlineTrace.candidateProbesRejected > 0) {
                            " (${offlineTrace.candidateProbesRejected} skipped for overlap/bounds)."
                        } else {
                            "."
                        },
                status = TranscriptStepStatus.INFO,
            )
            val offlineAttempt = offlineTrace.attempts.lastOrNull()
            val offlinePassed = offlineAttempt?.outcome == CoachAttemptOutcome.ACCEPTED
            addStep(
                stage = "Validator",
                title = "CoachPlanValidator verdict",
                detail =
                    if (offlinePassed) {
                        "Final offline plan passed all physical bounds, clearance, and material checks."
                    } else {
                        offlineAttempt?.detail ?: "Offline plan failed validation."
                    },
                status = if (offlinePassed) TranscriptStepStatus.PASS else TranscriptStepStatus.ERROR,
            )
        }

        var addedPanels = 0
        when (val result = report.result) {
            is CoachAdapterResult.Success -> {
                val actions = result.plan.actions
                val addedActions = actions.filterIsInstance<CoachAction.AddBaffle>()
                addedPanels = addedActions.size
                val movedCount = actions.count { it is CoachAction.MoveBaffle }
                val removedCount = actions.count { it is CoachAction.RemoveBaffle }
                val updatedBaffleMats = actions.filterIsInstance<CoachAction.UpdateBaffleMaterial>()
                val wallChanges = actions.count { it is CoachAction.SetWallMaterial }
                val sourceMoves = actions.count { it is CoachAction.SetSourcePosition }

                val materialIds = addedActions.map { it.materialId } + updatedBaffleMats.map { it.materialId }
                val materialsText = formatMaterialsSummary(materialIds)
                val otherOps =
                    buildList {
                        if (movedCount > 0) add("moved $movedCount")
                        if (removedCount > 0) add("removed $removedCount")
                        if (wallChanges > 0) add("wall updates $wallChanges")
                        if (sourceMoves > 0) add("source moves $sourceMoves")
                    }
                val opsSuffix = if (otherOps.isEmpty()) "" else " • ${otherOps.joinToString(", ")}"

                addStep(
                    stage = "Validated Plan",
                    title = "Accepted: ${result.validatedScene.baffles.size} total panel(s) (+$addedPanels)",
                    detail = "Materials: $materialsText$opsSuffix",
                    status = TranscriptStepStatus.PASS,
                )
            }

            is CoachAdapterResult.Failure -> {
                addStep(
                    stage = "Failed",
                    title = "No plan staged",
                    detail = result.reason,
                    status = TranscriptStepStatus.ERROR,
                )
            }
        }

        val rawHeadline =
            when {
                report.result is CoachAdapterResult.Failure ->
                    "Failed (${report.requestedMode.name})"
                report.usedFallback ->
                    "Fallback -> Offline • +$addedPanels panel(s)"
                report.actualMode == CoachMode.LIVE_FRONTIER -> {
                    val repairs = liveTrace?.repairRounds ?: 0
                    val provider = liveTrace?.providerLabel ?: "Live Frontier"
                    "$provider • $repairs repair(s) • +$addedPanels panel(s)"
                }
                else ->
                    "Offline Demo • +$addedPanels panel(s)"
            }

        return CoachDecisionTranscript(
            requestedMode = report.requestedMode,
            actualMode = report.actualMode,
            usedFallback = report.usedFallback,
            headline = sanitizeSecret(rawHeadline, secretToRedact),
            steps = steps,
        )
    }

    private fun formatErrors(errors: List<ValidationError>): String =
        errors.take(3).joinToString("; ") { err ->
            val target = err.actionIndex?.let { "#$it" } ?: "root"
            "${err.code.name}($target): ${err.message.take(80)}"
        } + if (errors.size > 3) " (+${errors.size - 3} more)" else ""

    private fun formatMaterialsSummary(materialIds: List<String>): String {
        if (materialIds.isEmpty()) {
            return "diagnostic / non-panel changes only"
        }
        val counts = LinkedHashMap<String, Int>()
        for (id in materialIds) {
            val label = MaterialCatalog.findById(id)?.displayName ?: id
            counts[label] = (counts[label] ?: 0) + 1
        }
        return counts.entries.joinToString(", ") { (name, count) ->
            if (count > 1) "$name x$count" else name
        }
    }
}
