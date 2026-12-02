package com.acoustibench.app.spatial

import com.acoustibench.core.acoustics.AcousticBaffle
import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.RoomDimensions
import com.acoustibench.core.acoustics.SoundSource
import com.acoustibench.core.acoustics.Vec3
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.ecs.simulation.CollisionFilter
import com.pico.spatial.core.ecs.simulation.CollisionInfoDetailLevel
import com.pico.spatial.core.ecs.simulation.CollisionResponseMode
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import java.util.UUID

sealed interface SceneEntityTarget {
    data class Baffle(
        val baffleId: String,
    ) : SceneEntityTarget

    data class Source(
        val sourceId: String,
    ) : SceneEntityTarget
}

/**
 * Real PICO Spatial SDK 6.2.8 ECS scene bridge building and updating 3D acoustic room geometry,
 * floor energy heatmap, listener gaze marker, sound sources, baffles, AI ghost baffles, and
 * reflection ray segments inside a [SpatialViewContent].
 *
 * When the Volumetric Stage is closed (`viewContent == null`), snapshots are buffered and entity
 * counts are tracked cleanly without touching native ECS libraries (safe on pure JVM tests too).
 */
class PicoSpatialSceneBridge : SpatialSceneBridge {
    private var viewContent: SpatialViewContent? = null
    private var rootEntity: Entity? = null
    private var rootTransform: TransformComponent? = null

    private var lastSnapshot: SpatialSceneSyncSnapshot? = null
    private var containerSizeMeters: Triple<Float, Float, Float> = Triple(1.0f, 0.85f, 1.0f)
    private var fullSpaceMode: Boolean = false
    private var userScaleMultiplier: Float = 1.0f
    private var showRoomShell: Boolean = true
    private var showMeshOverlay: Boolean = false

    // Shared procedural meshes (unit scale)
    private var unitBoxMesh: MeshResource? = null
    private var roundedBoxMesh: MeshResource? = null
    private var unitSphereMesh: MeshResource? = null
    private var unitCylinderMesh: MeshResource? = null
    private var unitConeMesh: MeshResource? = null
    private var unitBoxShape: ShapeResource? = null
    private var unitSphereShape: ShapeResource? = null
    private var defaultPhysicsMaterial: PhysicsMaterialResource? = null

    // Room shell & listener
    private val wallEntities = ArrayList<ModelEntity>(6)
    private val wallMaterials = ArrayList<UnlitMaterial>(6)
    private val wireframeEntities = ArrayList<ModelEntity>(12)
    private var wireframeMaterial: UnlitMaterial? = null
    private var listenerBody: ModelEntity? = null
    private var listenerNose: ModelEntity? = null

    // Pooled / keyed dynamic entities
    private val heatmapPool = ArrayList<PooledColoredEntity>()
    private val rayPool = ArrayList<PooledColoredEntity>()
    private val ghostPool = ArrayList<PooledColoredEntity>()
    private val baffleEntities = LinkedHashMap<String, KeyedPbrEntity>()
    private val sourceEntities = LinkedHashMap<String, KeyedPbrEntity>()
    private val meshAnchorEntities = LinkedHashMap<UUID, ModelEntity>()

    // Reverse lookup from PICO Entity.id -> domain target for 3D gesture hit-testing
    private val entityTargets = HashMap<Long, SceneEntityTarget>()

    private var onSourceEntitiesUpdated: ((Map<String, Entity>) -> Unit)? = null
    private var lastSyncError: String? = null

    fun setOnSourceEntitiesUpdated(callback: ((Map<String, Entity>) -> Unit)?) {
        onSourceEntitiesUpdated = callback
        callback?.invoke(allSourceEntities())
    }

    fun allSourceEntities(): Map<String, Entity> =
        sourceEntities.mapValues { (_, entry) -> entry.entity }

    fun resolveTarget(entity: Entity?): SceneEntityTarget? {
        val targetId = entity?.id ?: return null
        return entityTargets[targetId]
    }

    fun isAttachedTo(content: SpatialViewContent): Boolean =
        viewContent === content && rootEntity != null

    fun currentSnapshot(): SpatialSceneSyncSnapshot? = lastSnapshot

    fun currentEffectiveScale(): Float {
        val dims = lastSnapshot?.scene?.dimensions ?: return userScaleMultiplier
        if (fullSpaceMode) {
            return SpatialSceneMath.computeFullSpaceStagePlacement(
                dims = dims,
                userScaleMultiplier = userScaleMultiplier,
            ).second
        }
        val fit =
            SpatialSceneMath.computeTabletopFitScale(
                dims = dims,
                containerWidthMeters = containerSizeMeters.first,
                containerHeightMeters = containerSizeMeters.second,
                containerDepthMeters = containerSizeMeters.third,
            )
        return (fit * userScaleMultiplier).coerceIn(0.03f, 2.0f)
    }

    fun updateUserScale(scaleMultiplier: Float) {
        userScaleMultiplier = scaleMultiplier.coerceIn(0.35f, 2.2f)
        applyRootTransform()
    }

    fun attachViewContent(
        content: SpatialViewContent,
        containerWidthMeters: Float = 1.0f,
        containerHeightMeters: Float = 0.85f,
        containerDepthMeters: Float = 1.0f,
        isFullSpace: Boolean = false,
    ) {
        if (viewContent === content && rootEntity != null) {
            updateContainerSize(containerWidthMeters, containerHeightMeters, containerDepthMeters, isFullSpace)
            return
        }
        detachViewContent()
        viewContent = content
        fullSpaceMode = isFullSpace
        containerSizeMeters = Triple(containerWidthMeters, containerHeightMeters, containerDepthMeters)
        try {
            ensureSharedResources()
            val root =
                Entity().apply {
                    setName("AcoustiRoomRoot")
                }
            val tf = TransformComponent(Vector3.ZERO, Quat.identity(), Vector3.ONE)
            root.components.set(tf)
            content.addEntity(root)
            rootEntity = root
            rootTransform = tf
            applyRootTransform()
            buildStaticRoomShell(root)
            buildListenerEntities(root)
            lastSnapshot?.let { applySnapshotToEcs(it) }
            lastSyncError = null
        } catch (t: Throwable) {
            lastSyncError = "ECS init error: ${t.message ?: t::class.simpleName}"
        }
    }

    fun updateContainerSize(
        widthMeters: Float,
        heightMeters: Float,
        depthMeters: Float,
        isFullSpace: Boolean = fullSpaceMode,
    ) {
        fullSpaceMode = isFullSpace
        containerSizeMeters =
            Triple(
                widthMeters.coerceAtLeast(0.3f),
                heightMeters.coerceAtLeast(0.3f),
                depthMeters.coerceAtLeast(0.3f),
            )
        applyRootTransform()
    }

    fun detachViewContent(expectedContent: SpatialViewContent? = null) {
        if (expectedContent != null && viewContent !== expectedContent) {
            return
        }
        val content = viewContent
        val root = rootEntity
        try {
            if (root != null) {
                content?.removeEntity(root)
                root.destroy(true)
            }
        } catch (_: Throwable) {
            // Best-effort native cleanup when container closes
        }
        viewContent = null
        rootEntity = null
        rootTransform = null
        fullSpaceMode = false
        unitBoxMesh = null
        roundedBoxMesh = null
        unitSphereMesh = null
        unitCylinderMesh = null
        unitConeMesh = null
        unitBoxShape = null
        unitSphereShape = null
        defaultPhysicsMaterial = null
        wallEntities.clear()
        wallMaterials.clear()
        wireframeEntities.clear()
        wireframeMaterial = null
        listenerBody = null
        listenerNose = null
        heatmapPool.clear()
        rayPool.clear()
        ghostPool.clear()
        baffleEntities.clear()
        sourceEntities.clear()
        meshAnchorEntities.clear()
        entityTargets.clear()
        onSourceEntitiesUpdated?.invoke(emptyMap())
    }

    fun setEnvironmentPresentation(
        roomShellVisible: Boolean,
        meshOverlayVisible: Boolean,
    ) {
        showRoomShell = roomShellVisible
        showMeshOverlay = meshOverlayVisible
        for (wall in wallEntities) {
            wall.enabled = roomShellVisible
        }
        for (wire in wireframeEntities) {
            wire.enabled = roomShellVisible
        }
        for ((_, entity) in meshAnchorEntities) {
            entity.enabled = meshOverlayVisible
        }
    }

    fun upsertMeshAnchor(
        anchorUuid: UUID,
        position: Vector3,
        rotation: Quat,
        scale: Vector3,
    ) {
        val root = rootEntity ?: return
        try {
            val existing = meshAnchorEntities[anchorUuid]
            if (existing != null) {
                existing.enabled = showMeshOverlay
                existing.components.set(TransformComponent(position, rotation, scale))
                return
            }
            val mesh = MeshResource.loadFromMeshAnchor(anchorUuid)
            val mat =
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(Color4(0.22f, 0.74f, 0.97f, 0.28f))
                    setOpacity(0.28f)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                }
            val entity =
                ModelEntity(mesh, mat).apply {
                    setName("MeshAnchor_$anchorUuid")
                    enabled = showMeshOverlay
                    components.set(TransformComponent(position, rotation, scale))
                }
            root.addChild(entity)
            meshAnchorEntities[anchorUuid] = entity
        } catch (_: Throwable) {
            // Device/emulator may report unsupported anchor conversion; ignore cleanly.
        }
    }

    fun removeMeshAnchor(anchorUuid: UUID) {
        val entity = meshAnchorEntities.remove(anchorUuid) ?: return
        try {
            entity.removeFromParent()
            entity.destroy(true)
        } catch (_: Throwable) {
        }
    }

    override fun syncScene(snapshot: SpatialSceneSyncSnapshot): SceneBridgeDiagnostics {
        lastSnapshot = snapshot
        val ghostBaffles = SpatialSceneMath.diffGhostBaffles(snapshot.scene.baffles, snapshot.pendingPlan)
        val rays = SpatialSceneMath.buildRaySegmentTransforms(snapshot.analysis, snapshot.scene.dimensions)
        val totalEntities =
            2 + snapshot.scene.sources.size + snapshot.scene.baffles.size + ghostBaffles.size +
                snapshot.analysis.floorHeatmap.cells.size

        if (rootEntity != null) {
            try {
                applySnapshotToEcs(snapshot, ghostBaffles, rays)
                lastSyncError = null
            } catch (t: Throwable) {
                lastSyncError = "ECS sync error: ${t.message ?: t::class.simpleName}"
            }
        }

        val note =
            when {
                lastSyncError != null -> "PicoSpatialSceneBridge ($lastSyncError)"
                viewContent == null ->
                    "PicoSpatialSceneBridge: 3D ECS staged (open Volumetric Stage for SpatialView rendering)"
                else ->
                    "PicoSpatialSceneBridge: live SpatialView (${snapshot.scene.baffles.size} baffles, " +
                        "${ghostBaffles.size} ghosts, ${rays.size} ray segments, scale ${"%.2f".format(currentEffectiveScale())}x)"
            }
        return SceneBridgeDiagnostics(
            syncedEntityCount = totalEntities,
            raySegmentCount = rays.size,
            implementationNote = note,
        )
    }

    override fun clear() {
        lastSnapshot = null
        detachViewContent()
    }

    private fun applySnapshotToEcs(
        snapshot: SpatialSceneSyncSnapshot,
        ghostBaffles: List<AcousticBaffle> =
            SpatialSceneMath.diffGhostBaffles(snapshot.scene.baffles, snapshot.pendingPlan),
        rays: List<RaySegmentTransform> =
            SpatialSceneMath.buildRaySegmentTransforms(snapshot.analysis, snapshot.scene.dimensions),
    ) {
        applyRootTransform()
        val dims = snapshot.scene.dimensions
        syncRoomShellGeometry(dims)
        syncFloorHeatmap(snapshot, dims)
        syncListener(snapshot, dims)
        syncSources(snapshot, dims)
        syncBaffles(snapshot, dims)
        syncGhostBaffles(ghostBaffles, dims)
        syncRays(rays)
        rebuildTargetLookup()
        onSourceEntitiesUpdated?.invoke(allSourceEntities())
    }

    private fun ensureSharedResources() {
        if (unitBoxMesh != null) return
        unitBoxMesh = MeshResource.createBox(Vector3.ONE, 0f)
        roundedBoxMesh = MeshResource.createBox(Vector3.ONE, 0.03f)
        unitSphereMesh = MeshResource.createSphere(0.5f)
        unitCylinderMesh = MeshResource.createCylinder(0.5f, 1.0f)
        unitConeMesh = MeshResource.createCone(0.5f, 1.0f)
        unitBoxShape = ShapeResource.createBox(Vector3.ONE)
        unitSphereShape = ShapeResource.createSphere(0.5f)
        defaultPhysicsMaterial = PhysicsMaterialResource(0.5f, 0.5f, 0.0f)
    }

    private fun applyRootTransform() {
        val root = rootEntity ?: return
        val dims = lastSnapshot?.scene?.dimensions
        val (pos, scale) =
            if (fullSpaceMode) {
                if (dims != null) {
                    val (placement, effectiveScale) =
                        SpatialSceneMath.computeFullSpaceStagePlacement(
                            dims = dims,
                            userScaleMultiplier = userScaleMultiplier,
                        )
                    placement.toPicoVector3() to effectiveScale
                } else {
                    Vector3(1.20f, 1.38f, -2.47f) to currentEffectiveScale()
                }
            } else {
                Vector3.ZERO to currentEffectiveScale()
            }
        val tf = TransformComponent(pos, Quat.identity(), Vector3(scale, scale, scale))
        rootTransform = tf
        root.components.set(tf)
    }

    private fun buildStaticRoomShell(root: Entity) {
        val box = unitBoxMesh ?: return
        repeat(6) { idx ->
            val mat =
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(Color4(0.16f, 0.24f, 0.38f, 0.16f))
                    setOpacity(0.16f)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                }
            val wall =
                ModelEntity(box, mat).apply {
                    setName("RoomWall_$idx")
                    enabled = showRoomShell
                }
            root.addChild(wall)
            wallEntities += wall
            wallMaterials += mat
        }
        val wireMat =
            UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(Color4(0.45f, 0.60f, 0.80f, 0.50f))
                setOpacity(0.50f)
            }
        wireframeMaterial = wireMat
        repeat(12) { idx ->
            val edge =
                ModelEntity(box, wireMat).apply {
                    setName("RoomWire_$idx")
                    enabled = showRoomShell
                }
            root.addChild(edge)
            wireframeEntities += edge
        }
    }

    private fun syncRoomShellGeometry(dims: RoomDimensions) {
        if (wallEntities.size < 6 || wireframeEntities.size < 12) return
        val w = dims.width.toFloat()
        val h = dims.height.toFloat()
        val l = dims.length.toFloat()
        val t = 0.02f
        val hw = w * 0.5f
        val hh = h * 0.5f
        val hl = l * 0.5f

        val wallTransforms =
            listOf(
                Vector3(0f, -hh - t * 0.5f, 0f) to Vector3(w, t, l), // FLOOR
                Vector3(0f, hh + t * 0.5f, 0f) to Vector3(w, t, l),  // CEILING
                Vector3(-hw - t * 0.5f, 0f, 0f) to Vector3(t, h, l), // WEST
                Vector3(hw + t * 0.5f, 0f, 0f) to Vector3(t, h, l),  // EAST
                Vector3(0f, 0f, -hl - t * 0.5f) to Vector3(w, h, t), // NORTH
                Vector3(0f, 0f, hl + t * 0.5f) to Vector3(w, h, t),  // SOUTH
            )
        wallTransforms.forEachIndexed { idx, (pos, scale) ->
            val wall = wallEntities[idx]
            wall.enabled = showRoomShell
            wall.components.set(TransformComponent(pos, Quat.identity(), scale))
            wallMaterials[idx].setOpacity(
                when {
                    !fullSpaceMode && idx == 0 -> 0.22f
                    !fullSpaceMode -> 0.10f
                    idx == 0 -> 0.24f
                    idx == 5 -> 0.06f // Front-facing SOUTH wall kept extra subtle for interior visibility
                    else -> 0.12f
                },
            )
        }
        wireframeMaterial?.setOpacity(if (fullSpaceMode) 0.75f else 0.50f)

        val e = if (fullSpaceMode) 0.024f else 0.015f
        val edgeTransforms =
            listOf(
                // 4 vertical pillars
                Vector3(-hw, 0f, -hl) to Vector3(e, h, e),
                Vector3(hw, 0f, -hl) to Vector3(e, h, e),
                Vector3(-hw, 0f, hl) to Vector3(e, h, e),
                Vector3(hw, 0f, hl) to Vector3(e, h, e),
                // 4 X-beams
                Vector3(0f, -hh, -hl) to Vector3(w, e, e),
                Vector3(0f, hh, -hl) to Vector3(w, e, e),
                Vector3(0f, -hh, hl) to Vector3(w, e, e),
                Vector3(0f, hh, hl) to Vector3(w, e, e),
                // 4 Z-beams
                Vector3(-hw, -hh, 0f) to Vector3(e, e, l),
                Vector3(hw, -hh, 0f) to Vector3(e, e, l),
                Vector3(-hw, hh, 0f) to Vector3(e, e, l),
                Vector3(hw, hh, 0f) to Vector3(e, e, l),
            )
        edgeTransforms.forEachIndexed { idx, (pos, scale) ->
            val edge = wireframeEntities[idx]
            edge.enabled = showRoomShell
            edge.components.set(TransformComponent(pos, Quat.identity(), scale))
        }
    }

    private fun syncFloorHeatmap(
        snapshot: SpatialSceneSyncSnapshot,
        dims: RoomDimensions,
    ) {
        val root = rootEntity ?: return
        val box = unitBoxMesh ?: return
        val grid = snapshot.analysis.floorHeatmap
        val cellW = (dims.width / grid.colsX).toFloat()
        val cellL = (dims.length / grid.rowsZ).toFloat()
        val floorY = (-dims.height * 0.5).toFloat() + 0.008f

        while (heatmapPool.size < grid.cells.size) {
            val mat =
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setDepthWrite(false)
                    setCullingMode(MaterialCullingMode.NONE)
                }
            val entity =
                ModelEntity(box, mat).apply {
                    setName("HeatmapCell_${heatmapPool.size}")
                }
            root.addChild(entity)
            heatmapPool += PooledColoredEntity(entity, mat)
        }

        grid.cells.forEachIndexed { idx, cell ->
            val slot = heatmapPool[idx]
            val cx = ((cell.col + 0.5f) * cellW) - (dims.width.toFloat() * 0.5f)
            val cz = ((cell.row + 0.5f) * cellL) - (dims.length.toFloat() * 0.5f)
            val color = SpatialSceneMath.heatmapCellColorRgba(cell.normalizedHeat.toFloat())
            slot.material.setBaseColor(Color4(color.r, color.g, color.b, color.a))
            slot.material.setOpacity(color.a)
            slot.entity.enabled = true
            slot.entity.components.set(
                TransformComponent(
                    Vector3(cx, floorY, cz),
                    Quat.identity(),
                    Vector3(cellW * 0.96f, 0.01f, cellL * 0.96f),
                ),
            )
        }
        for (idx in grid.cells.size until heatmapPool.size) {
            heatmapPool[idx].entity.enabled = false
        }
    }

    private fun buildListenerEntities(root: Entity) {
        val sphere = unitSphereMesh ?: return
        val cone = unitConeMesh ?: return
        val bodyMat =
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.22f, 0.74f, 0.97f, 1.0f))
                setEmissiveColor(Color4(0.06f, 0.24f, 0.35f, 1.0f))
                setRoughness(0.25f)
                setMetallic(0.2f)
            }
        val noseMat =
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.95f, 0.98f, 1.0f, 1.0f))
            }
        listenerBody =
            ModelEntity(sphere, bodyMat).apply {
                setName("ListenerBody")
            }.also { root.addChild(it) }
        listenerNose =
            ModelEntity(cone, noseMat).apply {
                setName("ListenerGazeCone")
            }.also { root.addChild(it) }
    }

    private fun syncListener(
        snapshot: SpatialSceneSyncSnapshot,
        dims: RoomDimensions,
    ) {
        val body = listenerBody ?: return
        val nose = listenerNose ?: return
        val pos = SpatialSceneMath.roomToCenteredLocal(snapshot.scene.listener.position, dims).toPicoVector3()
        body.components.set(TransformComponent(pos, Quat.identity(), Vector3(0.24f, 0.24f, 0.24f)))

        val fwd = snapshot.scene.listener.unitForward
        val fwdF = Vec3f(fwd.x.toFloat(), fwd.y.toFloat(), fwd.z.toFloat())
        val nosePos =
            Vector3(
                pos.x + fwdF.x * 0.20f,
                pos.y + fwdF.y * 0.20f,
                pos.z + fwdF.z * 0.20f,
            )
        val rot = SpatialSceneMath.alignUpToDirection(fwdF).toPicoQuat()
        nose.components.set(TransformComponent(nosePos, rot, Vector3(0.11f, 0.18f, 0.11f)))
    }

    private fun syncSources(
        snapshot: SpatialSceneSyncSnapshot,
        dims: RoomDimensions,
    ) {
        val root = rootEntity ?: return
        val sphere = unitSphereMesh ?: return
        val sphereShape = unitSphereShape ?: return
        val physMat = defaultPhysicsMaterial ?: return
        val activeIds = snapshot.scene.sources.mapTo(HashSet()) { it.id }

        val iterator = sourceEntities.entries.iterator()
        while (iterator.hasNext()) {
            val (id, entry) = iterator.next()
            if (id !in activeIds) {
                entry.entity.removeFromParent()
                entry.entity.destroy(true)
                iterator.remove()
            }
        }

        for (source in snapshot.scene.sources) {
            val selected = source.id == snapshot.selectedSourceId
            val entry =
                sourceEntities.getOrPut(source.id) {
                    val mat =
                        PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                            setRoughness(0.20f)
                            setMetallic(0.35f)
                        }
                    val entity =
                        ModelEntity(sphere, mat).apply {
                            setName("Source_${source.id}")
                            components.set(InteractableComponent())
                            components.set(HoverEffectComponent())
                            components.set(
                                CollisionComponent(
                                    listOf(sphereShape),
                                    physMat,
                                    CollisionResponseMode.COLLIDER_FULL,
                                    CollisionFilter(),
                                    CollisionInfoDetailLevel.BRIEF,
                                ),
                            )
                        }
                    root.addChild(entity)
                    KeyedPbrEntity(entity, mat)
                }

            val base =
                if (selected) Color4(0.99f, 0.88f, 0.28f, 1.0f) else Color4(0.96f, 0.62f, 0.04f, 1.0f)
            val emissive =
                if (selected) Color4(0.45f, 0.35f, 0.05f, 1.0f) else Color4(0.18f, 0.08f, 0.0f, 1.0f)
            entry.material.setBaseColor(base)
            entry.material.setEmissiveColor(emissive)

            val diameter = if (selected) 0.26f else 0.21f
            val pos = SpatialSceneMath.roomToCenteredLocal(source.position, dims).toPicoVector3()
            entry.entity.components.set(
                TransformComponent(pos, Quat.identity(), Vector3(diameter, diameter, diameter)),
            )
        }
    }

    private fun syncBaffles(
        snapshot: SpatialSceneSyncSnapshot,
        dims: RoomDimensions,
    ) {
        val root = rootEntity ?: return
        val box = roundedBoxMesh ?: return
        val boxShape = unitBoxShape ?: return
        val physMat = defaultPhysicsMaterial ?: return
        val activeIds = snapshot.scene.baffles.mapTo(HashSet()) { it.id }

        val iterator = baffleEntities.entries.iterator()
        while (iterator.hasNext()) {
            val (id, entry) = iterator.next()
            if (id !in activeIds) {
                entry.entity.removeFromParent()
                entry.entity.destroy(true)
                iterator.remove()
            }
        }

        for (baffle in snapshot.scene.baffles) {
            val selected = baffle.id == snapshot.selectedBaffleId
            val entry =
                baffleEntities.getOrPut(baffle.id) {
                    val mat =
                        PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                            setRoughness(0.65f)
                            setMetallic(0.05f)
                        }
                    val entity =
                        ModelEntity(box, mat).apply {
                            setName("Baffle_${baffle.id}")
                            components.set(InteractableComponent())
                            components.set(HoverEffectComponent())
                            components.set(
                                CollisionComponent(
                                    listOf(boxShape),
                                    physMat,
                                    CollisionResponseMode.COLLIDER_FULL,
                                    CollisionFilter(),
                                    CollisionInfoDetailLevel.BRIEF,
                                ),
                            )
                        }
                    root.addChild(entity)
                    KeyedPbrEntity(entity, mat)
                }

            val c = SpatialSceneMath.baffleMaterialColorRgba(baffle.materialId, selected)
            entry.material.setBaseColor(Color4(c.r, c.g, c.b, c.a))
            entry.material.setEmissiveColor(
                if (selected) Color4(0.08f, 0.26f, 0.42f, 1.0f) else Color4(0f, 0f, 0f, 1f),
            )

            val (sx, sy, sz) = baffleScaleVector(baffle)
            val pos = SpatialSceneMath.roomToCenteredLocal(baffle.center, dims).toPicoVector3()
            entry.entity.components.set(TransformComponent(pos, Quat.identity(), Vector3(sx, sy, sz)))
        }
    }

    private fun syncGhostBaffles(
        ghosts: List<AcousticBaffle>,
        dims: RoomDimensions,
    ) {
        val root = rootEntity ?: return
        val box = unitBoxMesh ?: return

        while (ghostPool.size < ghosts.size) {
            val mat =
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(Color4(0.22f, 0.74f, 0.97f, 0.42f))
                    setOpacity(0.42f)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                }
            val entity =
                ModelEntity(box, mat).apply {
                    setName("GhostBaffle_${ghostPool.size}")
                }
            root.addChild(entity)
            ghostPool += PooledColoredEntity(entity, mat)
        }

        ghosts.forEachIndexed { idx, ghost ->
            val slot = ghostPool[idx]
            val (sx, sy, sz) = baffleScaleVector(ghost)
            val pos = SpatialSceneMath.roomToCenteredLocal(ghost.center, dims).toPicoVector3()
            slot.entity.enabled = true
            slot.entity.components.set(TransformComponent(pos, Quat.identity(), Vector3(sx, sy, sz)))
        }
        for (idx in ghosts.size until ghostPool.size) {
            ghostPool[idx].entity.enabled = false
        }
    }

    private fun syncRays(rays: List<RaySegmentTransform>) {
        val root = rootEntity ?: return
        val cyl = unitCylinderMesh ?: return

        while (rayPool.size < rays.size) {
            val mat =
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setDepthWrite(false)
                }
            val entity =
                ModelEntity(cyl, mat).apply {
                    setName("RaySegment_${rayPool.size}")
                }
            root.addChild(entity)
            rayPool += PooledColoredEntity(entity, mat)
        }

        rays.forEachIndexed { idx, ray ->
            val slot = rayPool[idx]
            slot.material.setBaseColor(Color4(ray.color.r, ray.color.g, ray.color.b, ray.color.a))
            slot.material.setOpacity(ray.color.a)
            slot.entity.enabled = true
            slot.entity.components.set(
                TransformComponent(
                    ray.midpoint.toPicoVector3(),
                    ray.rotation.toPicoQuat(),
                    Vector3(ray.diameter, ray.length, ray.diameter),
                ),
            )
        }
        for (idx in rays.size until rayPool.size) {
            rayPool[idx].entity.enabled = false
        }
    }

    private fun rebuildTargetLookup() {
        entityTargets.clear()
        for ((baffleId, entry) in baffleEntities) {
            entityTargets[entry.entity.id] = SceneEntityTarget.Baffle(baffleId)
        }
        for ((sourceId, entry) in sourceEntities) {
            entityTargets[entry.entity.id] = SceneEntityTarget.Source(sourceId)
        }
    }

    private fun baffleScaleVector(baffle: AcousticBaffle): Triple<Float, Float, Float> =
        when (baffle.orientation) {
            BaffleOrientation.FACING_X ->
                Triple(baffle.thickness.toFloat(), baffle.height.toFloat(), baffle.width.toFloat())
            BaffleOrientation.FACING_Y ->
                Triple(baffle.width.toFloat(), baffle.thickness.toFloat(), baffle.height.toFloat())
            BaffleOrientation.FACING_Z ->
                Triple(baffle.width.toFloat(), baffle.height.toFloat(), baffle.thickness.toFloat())
        }

    private data class PooledColoredEntity(
        val entity: ModelEntity,
        val material: UnlitMaterial,
    )

    private data class KeyedPbrEntity(
        val entity: ModelEntity,
        val material: PhysicallyBasedMaterial,
    )
}

private fun Vec3f.toPicoVector3(): Vector3 = Vector3(x, y, z)

private fun Quatf.toPicoQuat(): Quat = Quat(x, y, z, w)
