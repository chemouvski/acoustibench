package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Result of strict JSON decoding of a [CoachPlan].
 */
sealed interface CoachPlanParseResult {
    data class Success(
        val plan: CoachPlan,
    ) : CoachPlanParseResult

    data class Failure(
        val errors: List<ValidationError>,
    ) : CoachPlanParseResult
}

/**
 * Strict, defensive JSON parser and encoder for [CoachPlan].
 *
 * Rejects malformed syntax, oversized payloads, unknown top-level or action keys, unknown action
 * types, quoted numbers, non-finite numbers (`NaN` / `Infinity`), and empty action lists.
 */
object CoachPlanJsonParser {
    const val MAX_PAYLOAD_BYTES = 65_536
    const val MAX_ACTIONS = 32
    const val MAX_TEXT_LENGTH = 500

    private val prettyJson = Json { prettyPrint = true }
    private val rootKeys = setOf("planId", "summary", "actions")
    private val vec3Keys = setOf("x", "y", "z")

    private val addBaffleKeys =
        setOf("type", "baffleId", "center", "width", "height", "thickness", "orientation", "materialId", "mountedWall", "rationale")
    private val moveBaffleKeys =
        setOf("type", "baffleId", "newCenter", "newOrientation", "newMountedWall", "rationale")
    private val removeBaffleKeys = setOf("type", "baffleId", "rationale")
    private val updateBaffleMaterialKeys = setOf("type", "baffleId", "materialId", "rationale")
    private val setWallMaterialKeys = setOf("type", "wall", "materialId", "rationale")
    private val setSourcePositionKeys = setOf("type", "sourceId", "newPosition", "rationale")
    private val explainIssueKeys = setOf("type", "issueCode", "explanation")

    fun extractAndParse(
        rawModelOutput: String,
        mode: CoachMode = CoachMode.LIVE_FRONTIER,
    ): CoachPlanParseResult {
        val trimmed = rawModelOutput.trim()
        val unwrapped =
            if (trimmed.startsWith("```") && trimmed.endsWith("```") && trimmed.length >= 6) {
                val firstNewline = trimmed.indexOf('\n')
                val lastFence = trimmed.lastIndexOf("```")
                if (firstNewline in 3 until lastFence) {
                    trimmed.substring(firstNewline + 1, lastFence).trim()
                } else {
                    trimmed
                }
            } else {
                trimmed
            }
        return parse(unwrapped, mode)
    }

    fun parse(
        rawJson: String,
        mode: CoachMode = CoachMode.LIVE_FRONTIER,
    ): CoachPlanParseResult {
        if (rawJson.isBlank()) {
            return CoachPlanParseResult.Failure(
                listOf(ValidationError(ValidationErrorCode.MALFORMED_JSON, null, "JSON payload is blank")),
            )
        }
        val byteCount = rawJson.toByteArray(Charsets.UTF_8).size
        if (byteCount > MAX_PAYLOAD_BYTES) {
            return CoachPlanParseResult.Failure(
                listOf(
                    ValidationError(
                        ValidationErrorCode.PAYLOAD_TOO_LARGE,
                        null,
                        "Payload size $byteCount bytes exceeds max $MAX_PAYLOAD_BYTES bytes",
                    ),
                ),
            )
        }

        val rootElement =
            try {
                Json.parseToJsonElement(rawJson)
            } catch (ex: SerializationException) {
                return CoachPlanParseResult.Failure(
                    listOf(
                        ValidationError(
                            ValidationErrorCode.MALFORMED_JSON,
                            null,
                            "Malformed JSON: ${ex.message ?: "parse error"}",
                        ),
                    ),
                )
            } catch (ex: IllegalArgumentException) {
                return CoachPlanParseResult.Failure(
                    listOf(
                        ValidationError(
                            ValidationErrorCode.MALFORMED_JSON,
                            null,
                            "Malformed JSON: ${ex.message ?: "illegal argument"}",
                        ),
                    ),
                )
            }

        val rootObj =
            rootElement as? JsonObject
                ?: return CoachPlanParseResult.Failure(
                    listOf(ValidationError(ValidationErrorCode.INVALID_TYPE, null, "Root JSON element must be an object")),
                )

        val errors = mutableListOf<ValidationError>()
        checkAllowedKeys(rootObj, rootKeys, null, errors)

        val planId = readRequiredString(rootObj, "planId", null, errors, maxLength = 128)
        val summary = readRequiredString(rootObj, "summary", null, errors, maxLength = MAX_TEXT_LENGTH)

        val actionsElement = rootObj["actions"]
        val actionsArray =
            when (actionsElement) {
                null -> {
                    errors += ValidationError(ValidationErrorCode.MISSING_FIELD, null, "Missing required field 'actions'")
                    null
                }
                !is JsonArray -> {
                    errors += ValidationError(ValidationErrorCode.INVALID_TYPE, null, "'actions' must be a JSON array")
                    null
                }
                else -> actionsElement
            }

        val parsedActions = mutableListOf<CoachAction>()
        if (actionsArray != null) {
            if (actionsArray.isEmpty()) {
                errors += ValidationError(ValidationErrorCode.EMPTY_PLAN, null, "'actions' must contain at least one action")
            } else if (actionsArray.size > MAX_ACTIONS) {
                errors +=
                    ValidationError(
                        ValidationErrorCode.INVALID_VALUE,
                        null,
                        "'actions' length ${actionsArray.size} exceeds max $MAX_ACTIONS",
                    )
            } else {
                actionsArray.forEachIndexed { index, element ->
                    val action = parseAction(index, element, errors)
                    if (action != null) {
                        parsedActions += action
                    }
                }
            }
        }

        if (errors.isNotEmpty() || planId == null || summary == null) {
            return CoachPlanParseResult.Failure(errors)
        }

        return CoachPlanParseResult.Success(
            CoachPlan(
                planId = planId,
                summary = summary,
                mode = mode,
                actions = parsedActions,
            ),
        )
    }

    fun encode(plan: CoachPlan): String {
        val root =
            buildJsonObject {
                put("planId", plan.planId)
                put("summary", plan.summary)
                put(
                    "actions",
                    buildJsonArray {
                        for (action in plan.actions) {
                            add(encodeAction(action))
                        }
                    },
                )
            }
        return prettyJson.encodeToString(JsonElement.serializer(), root)
    }

    private fun encodeAction(action: CoachAction): JsonObject =
        when (action) {
            is CoachAction.AddBaffle ->
                buildJsonObject {
                    put("type", "addBaffle")
                    put("baffleId", action.baffleId)
                    put("center", encodeVec3(action.center))
                    put("width", action.width)
                    put("height", action.height)
                    put("thickness", action.thickness)
                    put("orientation", action.orientation.name)
                    put("materialId", action.materialId)
                    if (action.mountedWall != null) {
                        put("mountedWall", action.mountedWall.name)
                    } else {
                        put("mountedWall", JsonNull)
                    }
                    put("rationale", action.rationale)
                }
            is CoachAction.MoveBaffle ->
                buildJsonObject {
                    put("type", "moveBaffle")
                    put("baffleId", action.baffleId)
                    put("newCenter", encodeVec3(action.newCenter))
                    if (action.newOrientation != null) {
                        put("newOrientation", action.newOrientation.name)
                    } else {
                        put("newOrientation", JsonNull)
                    }
                    if (action.newMountedWall != null) {
                        put("newMountedWall", action.newMountedWall.name)
                    } else {
                        put("newMountedWall", JsonNull)
                    }
                    put("rationale", action.rationale)
                }
            is CoachAction.RemoveBaffle ->
                buildJsonObject {
                    put("type", "removeBaffle")
                    put("baffleId", action.baffleId)
                    put("rationale", action.rationale)
                }
            is CoachAction.UpdateBaffleMaterial ->
                buildJsonObject {
                    put("type", "updateBaffleMaterial")
                    put("baffleId", action.baffleId)
                    put("materialId", action.materialId)
                    put("rationale", action.rationale)
                }
            is CoachAction.SetWallMaterial ->
                buildJsonObject {
                    put("type", "setWallMaterial")
                    put("wall", action.wall.name)
                    put("materialId", action.materialId)
                    put("rationale", action.rationale)
                }
            is CoachAction.SetSourcePosition ->
                buildJsonObject {
                    put("type", "setSourcePosition")
                    put("sourceId", action.sourceId)
                    put("newPosition", encodeVec3(action.newPosition))
                    put("rationale", action.rationale)
                }
            is CoachAction.ExplainIssue ->
                buildJsonObject {
                    put("type", "explainIssue")
                    put("issueCode", action.issueCode)
                    put("explanation", action.explanation)
                }
        }

    private fun encodeVec3(v: Vec3): JsonObject =
        buildJsonObject {
            put("x", v.x)
            put("y", v.y)
            put("z", v.z)
        }

    private fun parseAction(
        index: Int,
        element: JsonElement,
        errors: MutableList<ValidationError>,
    ): CoachAction? {
        val obj =
            element as? JsonObject
                ?: run {
                    errors += ValidationError(ValidationErrorCode.INVALID_TYPE, index, "Action at index $index must be a JSON object")
                    return null
                }

        val type = readRequiredString(obj, "type", index, errors, maxLength = 64) ?: return null

        return when (type) {
            "addBaffle" -> {
                checkAllowedKeys(obj, addBaffleKeys, index, errors)
                val baffleId = readRequiredString(obj, "baffleId", index, errors, maxLength = 128)
                val center = readVec3(obj, "center", index, errors)
                val width = readRequiredFiniteDouble(obj, "width", index, errors)
                val height = readRequiredFiniteDouble(obj, "height", index, errors)
                val thickness = readRequiredFiniteDouble(obj, "thickness", index, errors)
                val orientation = readRequiredEnum<BaffleOrientation>(obj, "orientation", index, errors)
                val materialId = readRequiredString(obj, "materialId", index, errors, maxLength = 128)
                val mountedWall = readOptionalEnum<WallFace>(obj, "mountedWall", index, errors)
                val rationale = readRequiredString(obj, "rationale", index, errors, maxLength = MAX_TEXT_LENGTH)
                if (baffleId != null && center != null && width != null && height != null && thickness != null && orientation != null && materialId != null && rationale != null) {
                    CoachAction.AddBaffle(
                        baffleId = baffleId,
                        center = center,
                        width = width,
                        height = height,
                        thickness = thickness,
                        orientation = orientation,
                        materialId = materialId,
                        mountedWall = mountedWall,
                        rationale = rationale,
                    )
                } else {
                    null
                }
            }
            "moveBaffle" -> {
                checkAllowedKeys(obj, moveBaffleKeys, index, errors)
                val baffleId = readRequiredString(obj, "baffleId", index, errors, maxLength = 128)
                val newCenter = readVec3(obj, "newCenter", index, errors)
                val newOrientation = readOptionalEnum<BaffleOrientation>(obj, "newOrientation", index, errors)
                val newMountedWall = readOptionalEnum<WallFace>(obj, "newMountedWall", index, errors)
                val rationale = readRequiredString(obj, "rationale", index, errors, maxLength = MAX_TEXT_LENGTH)
                if (baffleId != null && newCenter != null && rationale != null) {
                    CoachAction.MoveBaffle(
                        baffleId = baffleId,
                        newCenter = newCenter,
                        newOrientation = newOrientation,
                        newMountedWall = newMountedWall,
                        rationale = rationale,
                    )
                } else {
                    null
                }
            }
            "removeBaffle" -> {
                checkAllowedKeys(obj, removeBaffleKeys, index, errors)
                val baffleId = readRequiredString(obj, "baffleId", index, errors, maxLength = 128)
                val rationale = readRequiredString(obj, "rationale", index, errors, maxLength = MAX_TEXT_LENGTH)
                if (baffleId != null && rationale != null) {
                    CoachAction.RemoveBaffle(baffleId = baffleId, rationale = rationale)
                } else {
                    null
                }
            }
            "updateBaffleMaterial" -> {
                checkAllowedKeys(obj, updateBaffleMaterialKeys, index, errors)
                val baffleId = readRequiredString(obj, "baffleId", index, errors, maxLength = 128)
                val materialId = readRequiredString(obj, "materialId", index, errors, maxLength = 128)
                val rationale = readRequiredString(obj, "rationale", index, errors, maxLength = MAX_TEXT_LENGTH)
                if (baffleId != null && materialId != null && rationale != null) {
                    CoachAction.UpdateBaffleMaterial(baffleId = baffleId, materialId = materialId, rationale = rationale)
                } else {
                    null
                }
            }
            "setWallMaterial" -> {
                checkAllowedKeys(obj, setWallMaterialKeys, index, errors)
                val wall = readRequiredEnum<WallFace>(obj, "wall", index, errors)
                val materialId = readRequiredString(obj, "materialId", index, errors, maxLength = 128)
                val rationale = readRequiredString(obj, "rationale", index, errors, maxLength = MAX_TEXT_LENGTH)
                if (wall != null && materialId != null && rationale != null) {
                    CoachAction.SetWallMaterial(wall = wall, materialId = materialId, rationale = rationale)
                } else {
                    null
                }
            }
            "setSourcePosition" -> {
                checkAllowedKeys(obj, setSourcePositionKeys, index, errors)
                val sourceId = readRequiredString(obj, "sourceId", index, errors, maxLength = 128)
                val newPosition = readVec3(obj, "newPosition", index, errors)
                val rationale = readRequiredString(obj, "rationale", index, errors, maxLength = MAX_TEXT_LENGTH)
                if (sourceId != null && newPosition != null && rationale != null) {
                    CoachAction.SetSourcePosition(sourceId = sourceId, newPosition = newPosition, rationale = rationale)
                } else {
                    null
                }
            }
            "explainIssue" -> {
                checkAllowedKeys(obj, explainIssueKeys, index, errors)
                val issueCode = readRequiredString(obj, "issueCode", index, errors, maxLength = 128)
                val explanation = readRequiredString(obj, "explanation", index, errors, maxLength = MAX_TEXT_LENGTH)
                if (issueCode != null && explanation != null) {
                    CoachAction.ExplainIssue(issueCode = issueCode, explanation = explanation)
                } else {
                    null
                }
            }
            else -> {
                errors += ValidationError(ValidationErrorCode.UNKNOWN_ACTION, index, "Unknown action type: '$type'")
                null
            }
        }
    }

    private fun checkAllowedKeys(
        obj: JsonObject,
        allowed: Set<String>,
        actionIndex: Int?,
        errors: MutableList<ValidationError>,
    ) {
        for (key in obj.keys) {
            if (key !in allowed) {
                errors += ValidationError(ValidationErrorCode.UNKNOWN_FIELD, actionIndex, "Unknown field '$key'")
            }
        }
    }

    private fun readRequiredString(
        obj: JsonObject,
        key: String,
        actionIndex: Int?,
        errors: MutableList<ValidationError>,
        maxLength: Int,
    ): String? {
        val elem = obj[key]
        if (elem == null) {
            errors += ValidationError(ValidationErrorCode.MISSING_FIELD, actionIndex, "Missing required field '$key'")
            return null
        }
        val primitive = elem as? JsonPrimitive
        if (primitive == null || !primitive.isString) {
            errors += ValidationError(ValidationErrorCode.INVALID_TYPE, actionIndex, "Field '$key' must be a JSON string")
            return null
        }
        val value = primitive.content
        if (value.isBlank()) {
            errors += ValidationError(ValidationErrorCode.INVALID_VALUE, actionIndex, "Field '$key' must not be blank")
            return null
        }
        if (value.length > maxLength) {
            errors +=
                ValidationError(
                    ValidationErrorCode.INVALID_VALUE,
                    actionIndex,
                    "Field '$key' length ${value.length} exceeds max $maxLength",
                )
            return null
        }
        return value
    }

    private fun readRequiredFiniteDouble(
        obj: JsonObject,
        key: String,
        actionIndex: Int?,
        errors: MutableList<ValidationError>,
    ): Double? {
        val elem = obj[key]
        if (elem == null) {
            errors += ValidationError(ValidationErrorCode.MISSING_FIELD, actionIndex, "Missing required field '$key'")
            return null
        }
        val primitive = elem as? JsonPrimitive
        if (primitive == null || primitive.isString || elem is JsonNull) {
            errors += ValidationError(ValidationErrorCode.INVALID_TYPE, actionIndex, "Field '$key' must be a JSON number")
            return null
        }
        val parsed = primitive.content.toDoubleOrNull()
        if (parsed == null || !parsed.isFinite()) {
            errors += ValidationError(ValidationErrorCode.INVALID_VALUE, actionIndex, "Field '$key' must be a finite number")
            return null
        }
        return parsed
    }

    private fun readVec3(
        obj: JsonObject,
        key: String,
        actionIndex: Int?,
        errors: MutableList<ValidationError>,
    ): Vec3? {
        val elem = obj[key]
        if (elem == null) {
            errors += ValidationError(ValidationErrorCode.MISSING_FIELD, actionIndex, "Missing required field '$key'")
            return null
        }
        val vecObj = elem as? JsonObject
        if (vecObj == null) {
            errors += ValidationError(ValidationErrorCode.INVALID_TYPE, actionIndex, "Field '$key' must be an object {x,y,z}")
            return null
        }
        checkAllowedKeys(vecObj, vec3Keys, actionIndex, errors)
        val x = readRequiredFiniteDouble(vecObj, "x", actionIndex, errors)
        val y = readRequiredFiniteDouble(vecObj, "y", actionIndex, errors)
        val z = readRequiredFiniteDouble(vecObj, "z", actionIndex, errors)
        return if (x != null && y != null && z != null) Vec3(x, y, z) else null
    }

    private inline fun <reified E : Enum<E>> readRequiredEnum(
        obj: JsonObject,
        key: String,
        actionIndex: Int?,
        errors: MutableList<ValidationError>,
    ): E? {
        val raw = readRequiredString(obj, key, actionIndex, errors, maxLength = 64) ?: return null
        val matched = enumValues<E>().firstOrNull { it.name == raw }
        if (matched == null) {
            errors += ValidationError(ValidationErrorCode.INVALID_VALUE, actionIndex, "Invalid ${E::class.simpleName} value '$raw' for '$key'")
        }
        return matched
    }

    private inline fun <reified E : Enum<E>> readOptionalEnum(
        obj: JsonObject,
        key: String,
        actionIndex: Int?,
        errors: MutableList<ValidationError>,
    ): E? {
        val elem = obj[key]
        if (elem == null || elem is JsonNull) {
            return null
        }
        val primitive = elem as? JsonPrimitive
        if (primitive == null || !primitive.isString) {
            errors += ValidationError(ValidationErrorCode.INVALID_TYPE, actionIndex, "Field '$key' must be a string or null")
            return null
        }
        val raw = primitive.content
        val matched = enumValues<E>().firstOrNull { it.name == raw }
        if (matched == null) {
            errors += ValidationError(ValidationErrorCode.INVALID_VALUE, actionIndex, "Invalid ${E::class.simpleName} value '$raw' for '$key'")
        }
        return matched
    }
}
