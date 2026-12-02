package com.acoustibench.core.ai

/**
 * Execution metadata capturing whether a live Frontier model succeeded or fell back to the
 * deterministic offline coach.
 */
data class CoachExecutionReport(
    val requestedMode: CoachMode,
    val actualMode: CoachMode,
    val usedFallback: Boolean,
    val fallbackReason: String?,
    val result: CoachAdapterResult,
    val liveTrace: CoachExecutionTrace? = null,
    val fallbackTrace: CoachExecutionTrace? = null,
)

/**
 * Resilient [AcousticCoachAdapter] that tries [liveAdapter] when configured and falls back
 * transparently to [fallbackAdapter] (default [OfflineDemoCoach]) on network, auth, or schema
 * failures.
 */
class ResilientAcousticCoachAdapter(
    private val liveAdapter: AcousticCoachAdapter? = null,
    private val fallbackAdapter: AcousticCoachAdapter = OfflineDemoCoach(),
) : AcousticCoachAdapter {
    override val mode: CoachMode
        get() = liveAdapter?.mode ?: fallbackAdapter.mode

    override fun proposePlan(request: CoachRequest): CoachAdapterResult =
        proposePlanWithReport(request).result

    fun proposePlanWithReport(request: CoachRequest): CoachExecutionReport {
        val primary = liveAdapter
        if (primary == null) {
            val offlineResult = fallbackAdapter.proposePlan(request)
            return CoachExecutionReport(
                requestedMode = fallbackAdapter.mode,
                actualMode = fallbackAdapter.mode,
                usedFallback = false,
                fallbackReason = null,
                result = offlineResult,
                liveTrace = null,
                fallbackTrace = offlineResult.trace,
            )
        }

        return when (val liveResult = primary.proposePlan(request)) {
            is CoachAdapterResult.Success ->
                CoachExecutionReport(
                    requestedMode = primary.mode,
                    actualMode = primary.mode,
                    usedFallback = false,
                    fallbackReason = null,
                    result = liveResult,
                    liveTrace = liveResult.trace,
                    fallbackTrace = null,
                )
            is CoachAdapterResult.Failure -> {
                val offlineResult = fallbackAdapter.proposePlan(request)
                CoachExecutionReport(
                    requestedMode = primary.mode,
                    actualMode = fallbackAdapter.mode,
                    usedFallback = true,
                    fallbackReason = liveResult.reason,
                    result = offlineResult,
                    liveTrace = liveResult.trace,
                    fallbackTrace = offlineResult.trace,
                )
            }
        }
    }
}
