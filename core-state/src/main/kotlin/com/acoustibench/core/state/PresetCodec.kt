package com.acoustibench.core.state

import com.acoustibench.core.acoustics.AcousticBaffle
import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.Listener
import com.acoustibench.core.acoustics.RoomDimensions
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.acoustics.SoundSource
import com.acoustibench.core.acoustics.SourceKind
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

const val CURRENT_PRESET_SCHEMA_VERSION = 1

/**
 * Failure reason when importing a serialized room preset JSON document.
 */
enum class PresetErrorCode {
    MALFORMED_JSON,
    MISSING_SCHEMA_VERSION,
    UNSUPPORTED_SCHEMA_VERSION,
    INVALID_SCENE_DATA,
    BAFFLE_OVERLAP,
}

/**
 * Result of importing a versioned AcoustiBench preset JSON string.
 */
sealed interface PresetImportResult {
    data class Success(
        val scene: RoomScene,
        val schemaVersion: Int,
    ) : PresetImportResult

    data class Failure(
        val errorCode: PresetErrorCode,
        val message: String,
    ) : PresetImportResult
}

@Serializable
private data class PresetDocumentV1(
    val schemaVersion: Int,
    val room: RoomDto,
)

@Serializable
private data class RoomDto(
    val id: String,
    val name: String,
    val dimensions: DimensionsDto,
    val wallMaterials: Map<WallFace, String>,
    val sources: List<SoundSourceDto>,
    val listener: ListenerDto,
    val baffles: List<BaffleDto>,
)

@Serializable
private data class DimensionsDto(
    val width: Double,
    val height: Double,
    val length: Double,
)

@Serializable
private data class Vec3Dto(
    val x: Double,
    val y: Double,
    val z: Double,
)

@Serializable
private data class SoundSourceDto(
    val id: String,
    val name: String,
    val position: Vec3Dto,
    val kind: SourceKind,
    val gainDb: Double,
)

@Serializable
private data class ListenerDto(
    val position: Vec3Dto,
    val forward: Vec3Dto,
)

@Serializable
private data class BaffleDto(
    val id: String,
    val center: Vec3Dto,
    val width: Double,
    val height: Double,
    val thickness: Double,
    val orientation: BaffleOrientation,
    val materialId: String,
    val mountedWall: WallFace? = null,
)

/**
 * Versioned JSON exporter/importer for [RoomScene] presets (`schemaVersion = 1`).
 */
object PresetCodec {
    private val prettyJson =
        Json {
            prettyPrint = true
            encodeDefaults = true
        }

    private val compactJson =
        Json {
            prettyPrint = false
            encodeDefaults = true
        }

    private val strictDecodeJson =
        Json {
            ignoreUnknownKeys = false
            isLenient = false
        }

    fun exportJson(
        scene: RoomScene,
        prettyPrint: Boolean = true,
    ): String {
        val sortedWalls = linkedMapOf<WallFace, String>()
        for (face in WallFace.entries) {
            sortedWalls[face] = scene.wallMaterialIds.getValue(face)
        }
        val doc =
            PresetDocumentV1(
                schemaVersion = CURRENT_PRESET_SCHEMA_VERSION,
                room =
                    RoomDto(
                        id = scene.id,
                        name = scene.name,
                        dimensions =
                            DimensionsDto(
                                width = scene.dimensions.width,
                                height = scene.dimensions.height,
                                length = scene.dimensions.length,
                            ),
                        wallMaterials = sortedWalls,
                        sources =
                            scene.sources.map { s ->
                                SoundSourceDto(
                                    id = s.id,
                                    name = s.name,
                                    position = s.position.toDto(),
                                    kind = s.kind,
                                    gainDb = s.gainDb,
                                )
                            },
                        listener =
                            ListenerDto(
                                position = scene.listener.position.toDto(),
                                forward = scene.listener.forward.toDto(),
                            ),
                        baffles =
                            scene.baffles.map { b ->
                                BaffleDto(
                                    id = b.id,
                                    center = b.center.toDto(),
                                    width = b.width,
                                    height = b.height,
                                    thickness = b.thickness,
                                    orientation = b.orientation,
                                    materialId = b.materialId,
                                    mountedWall = b.mountedWall,
                                )
                            },
                    ),
            )
        val formatter = if (prettyPrint) prettyJson else compactJson
        return formatter.encodeToString(PresetDocumentV1.serializer(), doc)
    }

    fun importJson(rawJson: String): PresetImportResult {
        if (rawJson.isBlank()) {
            return PresetImportResult.Failure(PresetErrorCode.MALFORMED_JSON, "Preset JSON is blank")
        }

        val rootElement =
            try {
                Json.parseToJsonElement(rawJson)
            } catch (ex: SerializationException) {
                return PresetImportResult.Failure(
                    PresetErrorCode.MALFORMED_JSON,
                    "Malformed preset JSON: ${ex.message ?: "parse error"}",
                )
            } catch (ex: IllegalArgumentException) {
                return PresetImportResult.Failure(
                    PresetErrorCode.MALFORMED_JSON,
                    "Malformed preset JSON: ${ex.message ?: "illegal argument"}",
                )
            }

        val rootObj =
            rootElement as? JsonObject
                ?: return PresetImportResult.Failure(
                    PresetErrorCode.MALFORMED_JSON,
                    "Preset JSON root must be an object",
                )

        val versionElement = rootObj["schemaVersion"]
        if (versionElement == null || versionElement is JsonNull) {
            return PresetImportResult.Failure(
                PresetErrorCode.MISSING_SCHEMA_VERSION,
                "Missing required 'schemaVersion' field",
            )
        }
        val versionPrimitive = versionElement as? JsonPrimitive
        val parsedVersion =
            if (versionPrimitive != null && !versionPrimitive.isString) {
                versionPrimitive.content.toIntOrNull()
            } else {
                null
            }
        if (parsedVersion == null) {
            return PresetImportResult.Failure(
                PresetErrorCode.UNSUPPORTED_SCHEMA_VERSION,
                "'schemaVersion' must be an integer",
            )
        }
        if (parsedVersion != CURRENT_PRESET_SCHEMA_VERSION) {
            return PresetImportResult.Failure(
                PresetErrorCode.UNSUPPORTED_SCHEMA_VERSION,
                "Unsupported schemaVersion=$parsedVersion (expected $CURRENT_PRESET_SCHEMA_VERSION)",
            )
        }

        val doc =
            try {
                strictDecodeJson.decodeFromJsonElement(PresetDocumentV1.serializer(), rootObj)
            } catch (ex: SerializationException) {
                return PresetImportResult.Failure(
                    PresetErrorCode.INVALID_SCENE_DATA,
                    "Invalid preset schema: ${ex.message ?: "decode error"}",
                )
            } catch (ex: IllegalArgumentException) {
                return PresetImportResult.Failure(
                    PresetErrorCode.INVALID_SCENE_DATA,
                    "Invalid preset schema: ${ex.message ?: "illegal argument"}",
                )
            }

        val scene =
            try {
                RoomScene(
                    id = doc.room.id,
                    name = doc.room.name,
                    dimensions =
                        RoomDimensions(
                            width = doc.room.dimensions.width,
                            height = doc.room.dimensions.height,
                            length = doc.room.dimensions.length,
                        ),
                    wallMaterialIds = doc.room.wallMaterials,
                    sources =
                        doc.room.sources.map { s ->
                            SoundSource(
                                id = s.id,
                                name = s.name,
                                position = s.position.toVec3(),
                                kind = s.kind,
                                gainDb = s.gainDb,
                            )
                        },
                    listener =
                        Listener(
                            position = doc.room.listener.position.toVec3(),
                            forward = doc.room.listener.forward.toVec3(),
                        ),
                    baffles =
                        doc.room.baffles.map { b ->
                            AcousticBaffle(
                                id = b.id,
                                center = b.center.toVec3(),
                                width = b.width,
                                height = b.height,
                                thickness = b.thickness,
                                orientation = b.orientation,
                                materialId = b.materialId,
                                mountedWall = b.mountedWall,
                            )
                        },
                )
            } catch (ex: IllegalArgumentException) {
                return PresetImportResult.Failure(
                    PresetErrorCode.INVALID_SCENE_DATA,
                    ex.message ?: "Invalid room scene values",
                )
            }

        if (scene.hasOverlappingBaffles()) {
            val pairs = scene.findOverlappingBafflePairs().joinToString(", ") { "${it.first}<->${it.second}" }
            return PresetImportResult.Failure(
                PresetErrorCode.BAFFLE_OVERLAP,
                "Imported preset contains overlapping baffles: $pairs",
            )
        }

        return PresetImportResult.Success(scene = scene, schemaVersion = parsedVersion)
    }

    private fun Vec3.toDto(): Vec3Dto = Vec3Dto(x = x, y = y, z = z)

    private fun Vec3Dto.toVec3(): Vec3 = Vec3(x = x, y = y, z = z)
}
