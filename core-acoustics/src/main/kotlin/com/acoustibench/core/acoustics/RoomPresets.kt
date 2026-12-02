package com.acoustibench.core.acoustics

/**
 * Deterministic canonical room presets referenced across AcoustiBench.
 */
object RoomPresets {
    fun bedroomDeskStudio(): RoomScene =
        RoomScene(
            id = "bedroom_desk_studio",
            name = "Bedroom Desk Studio",
            dimensions = RoomDimensions(width = 3.6, height = 2.6, length = 4.2),
            wallMaterialIds =
                mapOf(
                    WallFace.WEST to "painted_drywall",
                    WallFace.EAST to "painted_drywall",
                    WallFace.FLOOR to "hardwood_floor",
                    WallFace.CEILING to "painted_drywall",
                    WallFace.NORTH to "painted_drywall",
                    WallFace.SOUTH to "double_glass",
                ),
            sources =
                listOf(
                    SoundSource(
                        id = "monitor_left",
                        name = "Studio Monitor L",
                        position = Vec3(1.25, 1.25, 0.70),
                        kind = SourceKind.STUDIO_MONITOR,
                        gainDb = 0.0,
                    ),
                    SoundSource(
                        id = "monitor_right",
                        name = "Studio Monitor R",
                        position = Vec3(2.35, 1.25, 0.70),
                        kind = SourceKind.STUDIO_MONITOR,
                        gainDb = 0.0,
                    ),
                ),
            listener =
                Listener(
                    position = Vec3(1.80, 1.20, 1.85),
                    forward = Vec3(0.0, 0.0, -1.0),
                ),
            baffles = emptyList(),
        )

    fun podcastBooth(): RoomScene =
        RoomScene(
            id = "podcast_booth",
            name = "Podcast Booth",
            dimensions = RoomDimensions(width = 2.2, height = 2.4, length = 2.6),
            wallMaterialIds =
                mapOf(
                    WallFace.WEST to "painted_drywall",
                    WallFace.EAST to "painted_drywall",
                    WallFace.FLOOR to "carpet_heavy",
                    WallFace.CEILING to "acoustic_ceiling_tile",
                    WallFace.NORTH to "painted_drywall",
                    WallFace.SOUTH to "painted_drywall",
                ),
            sources =
                listOf(
                    SoundSource(
                        id = "host_voice",
                        name = "Voice Mic",
                        position = Vec3(1.10, 1.25, 0.85),
                        kind = SourceKind.VOICE_MIC,
                        gainDb = 0.0,
                    ),
                ),
            listener =
                Listener(
                    position = Vec3(1.10, 1.25, 1.65),
                    forward = Vec3(0.0, 0.0, -1.0),
                ),
            baffles =
                listOf(
                    AcousticBaffle(
                        id = "booth_front_foam",
                        center = Vec3(1.10, 1.30, 0.04),
                        width = 1.0,
                        height = 1.0,
                        thickness = 0.08,
                        orientation = BaffleOrientation.FACING_Z,
                        materialId = "acoustic_foam_50mm",
                        mountedWall = WallFace.NORTH,
                    ),
                ),
        )

    fun concreteLoft(): RoomScene =
        RoomScene(
            id = "concrete_loft",
            name = "Concrete Loft",
            dimensions = RoomDimensions(width = 6.0, height = 3.2, length = 5.0),
            wallMaterialIds =
                mapOf(
                    WallFace.WEST to "bare_concrete",
                    WallFace.EAST to "bare_concrete",
                    WallFace.FLOOR to "bare_concrete",
                    WallFace.CEILING to "bare_concrete",
                    WallFace.NORTH to "bare_concrete",
                    WallFace.SOUTH to "bare_concrete",
                ),
            sources =
                listOf(
                    SoundSource(
                        id = "loft_main",
                        name = "Main Speaker",
                        position = Vec3(1.80, 1.40, 1.20),
                        kind = SourceKind.STUDIO_MONITOR,
                        gainDb = 0.0,
                    ),
                    SoundSource(
                        id = "loft_synth",
                        name = "Ambient Synth",
                        position = Vec3(4.20, 1.20, 3.60),
                        kind = SourceKind.AMBIENT_SYNTH,
                        gainDb = -3.0,
                    ),
                ),
            listener =
                Listener(
                    position = Vec3(3.00, 1.35, 2.80),
                    forward = Vec3(0.0, 0.0, -1.0),
                ),
            baffles = emptyList(),
        )

    fun livingRoomCinema(): RoomScene =
        RoomScene(
            id = "living_room_cinema",
            name = "Living Room Cinema",
            dimensions = RoomDimensions(width = 4.8, height = 2.8, length = 5.6),
            wallMaterialIds =
                mapOf(
                    WallFace.WEST to "painted_drywall",
                    WallFace.EAST to "painted_drywall",
                    WallFace.FLOOR to "hardwood_floor",
                    WallFace.CEILING to "painted_drywall",
                    WallFace.NORTH to "painted_drywall",
                    WallFace.SOUTH to "double_glass",
                ),
            sources =
                listOf(
                    SoundSource(
                        id = "cinema_center",
                        name = "Center Monitor",
                        position = Vec3(2.40, 1.15, 0.65),
                        kind = SourceKind.STUDIO_MONITOR,
                        gainDb = 0.0,
                    ),
                ),
            listener =
                Listener(
                    position = Vec3(2.40, 1.15, 3.40),
                    forward = Vec3(0.0, 0.0, -1.0),
                ),
            baffles = emptyList(),
        )

    val all: List<RoomScene> =
        listOf(
            bedroomDeskStudio(),
            podcastBooth(),
            concreteLoft(),
            livingRoomCinema(),
        )

    fun findById(id: String): RoomScene? = all.firstOrNull { it.id == id }
}
