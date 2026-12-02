package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.RoomScene

/**
 * Result of requesting an acoustic treatment plan from an [AcousticCoachAdapter].
 */
sealed interface CoachAdapterResult {
    val trace: CoachExecutionTrace?

    data class Success(
        val plan: CoachPlan,
        val validatedScene: RoomScene,
        override val trace: CoachExecutionTrace? = null,
    ) : CoachAdapterResult

    data class Failure(
        val reason: String,
        val errors: List<ValidationError> = emptyList(),
        override val trace: CoachExecutionTrace? = null,
    ) : CoachAdapterResult
}

/**
 * Adapter boundary between AcoustiBench's pure-JVM domain logic and any AI coach implementation.
 *
 * Note: This SDK-free round contains zero network calls and zero API keys. Future live frontier
 * model adapters will implement this interface using [CoachPromptSerializer],
 * [CoachPlanJsonParser], and [CoachPlanValidator].
 */
interface AcousticCoachAdapter {
    val mode: CoachMode

    fun proposePlan(request: CoachRequest): CoachAdapterResult
}
