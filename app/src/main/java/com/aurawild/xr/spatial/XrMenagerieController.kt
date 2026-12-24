@file:OptIn(ExperimentalGltfAnimationApi::class)

package com.aurawild.xr.spatial

import android.content.Context
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.xr.arcore.Anchor
import androidx.xr.arcore.AnchorCreateSuccess
import androidx.xr.arcore.ArDevice
import androidx.xr.arcore.Hand
import androidx.xr.arcore.HandJointType
import androidx.xr.arcore.HitResult
import androidx.xr.arcore.Plane
import androidx.xr.arcore.PlaneLabel
import androidx.xr.arcore.PlaneType
import androidx.xr.arcore.TrackingState
import androidx.xr.arcore.hitTest
import androidx.xr.runtime.Config
import androidx.xr.runtime.DeviceTrackingMode
import androidx.xr.runtime.HandTrackingMode
import androidx.xr.runtime.PlaneTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import androidx.xr.runtime.math.FloatSize3d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.runtime.math.Vector4
import androidx.xr.scenecore.AlphaMode
import androidx.xr.scenecore.AnchorPlacement
import androidx.xr.scenecore.AnchorSpace
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.EntityMoveListener
import androidx.xr.scenecore.ExperimentalGltfAnimationApi
import androidx.xr.scenecore.GltfAnimationStartOptions
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.InputEvent
import androidx.xr.scenecore.InteractableComponent
import androidx.xr.scenecore.KhronosPbrMaterial
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.PlaneOrientation
import androidx.xr.scenecore.PlaneSemanticType
import androidx.xr.scenecore.PointerCaptureComponent
import androidx.xr.scenecore.ScenePose
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.SpatialCapability
import androidx.xr.scenecore.scene
import com.aurawild.xr.model.AnimalBehavior
import com.aurawild.xr.model.AnimalCatalog
import com.aurawild.xr.model.AnimalSpecies
import com.aurawild.xr.model.CoatVariant
import com.aurawild.xr.model.HabitatCategory
import com.aurawild.xr.model.InteractionMode
import com.aurawild.xr.model.PlacedAnimalUiModel
import com.aurawild.xr.model.PreferredSurface
import com.aurawild.xr.model.RoomPerceptionSummary
import com.aurawild.xr.model.SurfaceFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.file.Paths
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import kotlin.math.sin

/**
 * Coordinates ARCore for Jetpack XR surface perception, dual-hand tracking,
 * SceneCore glTF animal entities, spatial audio, and interactive room state.
 */
class XrMenagerieController(context: Context) {
    private val appContext = context.applicationContext
    private val mainExecutor: Executor = ContextCompat.getMainExecutor(appContext)
    private val audioController = SpatialAudioController(appContext)
    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _perceptionSummary = MutableStateFlow(RoomPerceptionSummary())
    val perceptionSummary: StateFlow<RoomPerceptionSummary> = _perceptionSummary.asStateFlow()

    private val _placedAnimals = MutableStateFlow<List<PlacedAnimalUiModel>>(emptyList())
    val placedAnimals: StateFlow<List<PlacedAnimalUiModel>> = _placedAnimals.asStateFlow()

    private val _selectedAnimalId = MutableStateFlow<String?>(null)
    val selectedAnimalId: StateFlow<String?> = _selectedAnimalId.asStateFlow()

    private val _selectedSpecies = MutableStateFlow(AnimalCatalog.allSpecies.first())
    val selectedSpecies: StateFlow<AnimalSpecies> = _selectedSpecies.asStateFlow()

    private val _interactionMode = MutableStateFlow(InteractionMode.AIM_AND_PLACE)
    val interactionMode: StateFlow<InteractionMode> = _interactionMode.asStateFlow()

    private val _surfaceFilter = MutableStateFlow(SurfaceFilter.ALL_SURFACES)
    val surfaceFilter: StateFlow<SurfaceFilter> = _surfaceFilter.asStateFlow()

    private val _selectedHabitat = MutableStateFlow(HabitatCategory.ALL)
    val selectedHabitat: StateFlow<HabitatCategory> = _selectedHabitat.asStateFlow()

    private val _airPinchPlaceEnabled = MutableStateFlow(true)
    val airPinchPlaceEnabled: StateFlow<Boolean> = _airPinchPlaceEnabled.asStateFlow()

    private val _isPlacingAnimal = MutableStateFlow(false)
    val isPlacingAnimal: StateFlow<Boolean> = _isPlacingAnimal.asStateFlow()

    private val _repeatPlaceEnabled = MutableStateFlow(false)
    val repeatPlaceEnabled: StateFlow<Boolean> = _repeatPlaceEnabled.asStateFlow()

    private val _activeZoomStatus = MutableStateFlow<String?>(null)
    val activeZoomStatus: StateFlow<String?> = _activeZoomStatus.asStateFlow()

    private val _activePetStatus = MutableStateFlow<String?>(null)
    val activePetStatus: StateFlow<String?> = _activePetStatus.asStateFlow()
    private var activePetStatusUntilMs: Long = 0L

    private val _activeShelfStatus = MutableStateFlow<String?>(null)
    val activeShelfStatus: StateFlow<String?> = _activeShelfStatus.asStateFlow()

    private val _highlightedShelfSpeciesId = MutableStateFlow<String?>(null)
    val highlightedShelfSpeciesId: StateFlow<String?> = _highlightedShelfSpeciesId.asStateFlow()

    private val _isCompactHud = MutableStateFlow(false)
    val isCompactHud: StateFlow<Boolean> = _isCompactHud.asStateFlow()

    private val _isSpatial3dReady = MutableStateFlow(false)
    val isSpatial3dReady: StateFlow<Boolean> = _isSpatial3dReady.asStateFlow()

    // Active XR session & runtime handles (strong references prevent premature GC reclamation)
    private var activeSession: Session? = null
    private var sessionJob: Job? = null
    private var planesJob: Job? = null
    private var leftHandJob: Job? = null
    private var rightHandJob: Job? = null
    private var shelfInitJob: Job? = null
    private var placementArmJob: Job? = null
    private val modelCache = ConcurrentHashMap<String, GltfModel>()
    private var reticleEntity: GltfModelEntity? = null
    private var previewEntity: GltfModelEntity? = null
    private var previewSpeciesId: String? = null
    private var leftHandOrbEntity: GltfModelEntity? = null
    private var rightHandOrbEntity: GltfModelEntity? = null
    private val petHeartEffects = mutableListOf<PetHeartEffect>()
    private var shelfAnchorEntity: Entity? = null
    private var shelfWidthMeters: Float = 0.56f
    private var shelfHeightMeters: Float = 0.44f
    private var shelfRackEntity: GltfModelEntity? = null
    private var currentRackWidthMeters: Float = 0.65f
    private var currentRackPoseInActivity: Pose = Pose.Identity
    private var hoveredShelfSpeciesIdByPointer: String? = null
    private var hoveredShelfUntilMs: Long = 0L
    private var rackDownSlotIndex: Int? = null
    private var rackDownTimeMs: Long = 0L
    private val shelfAnimalSlots = mutableListOf<ShelfAnimalSlot>()
    private var activeShelfMoveSpeciesId: String? = null
    private var carriedShelfAnimal: CarriedShelfAnimal? = null
    private var activePointerCapture: PointerCaptureComponent? = null
    private val runtimeNodes = linkedMapOf<String, PlacedAnimalRuntimeNode>()

    private data class SurfaceRayHit(
        val hit: HitResult,
        val plane: Plane,
        val surfaceLabel: String,
        val poseInActivity: Pose
    )

    private data class ShelfAnimalSlot(
        val slotIndex: Int,
        val species: AnimalSpecies,
        val entity: GltfModelEntity,
        var isBeingDragged: Boolean = false,
        var dragStartPosInActivity: Vector3 = Vector3.Zero,
        var dragCurrentPosInActivity: Vector3 = Vector3.Zero,
        var maxDragTravelMeters: Float = 0f,
        var lastDragSurfaceHit: SurfaceRayHit? = null,
        var lastDragSurfaceHitMs: Long = 0L,
        val dragSamples: ArrayDeque<SpatialMath.TimedPoseSample<SurfaceRayHit?>> = ArrayDeque(),
        var restockPopStartMs: Long = 0L,
        var lastWorldPosInActivity: Vector3 = Vector3.Zero,
        var lastEntityPoseInActivity: Pose = Pose.Identity,
        var currentShelfScale: Float = 0.1f,
        var pointerPressedUntilMs: Long = 0L,
        var handledByMoveCycle: Boolean = false,
        var lastHandledSelectMs: Long = 0L
    )

    private data class CarriedShelfAnimal(
        val side: HandSide,
        val slotIndex: Int,
        val species: AnimalSpecies,
        val entity: GltfModelEntity,
        val pickupOriginInActivity: Vector3,
        val startCarryScale: Float,
        var currentCarryPosInActivity: Vector3 = pickupOriginInActivity,
        val carrySamples: ArrayDeque<SpatialMath.TimedPoseSample<Unit>> = ArrayDeque(),
        var pinchLostSinceMs: Long = 0L
    )

    private data class PetHeartEffect(
        val entity: GltfModelEntity,
        var active: Boolean = false,
        var startMs: Long = 0L,
        var startPos: Vector3 = Vector3.Zero,
        val durationMs: Long = 1050L
    )

    private var hasScenePermission = false
    private var hasHandPermission = false
    private var hasHeadPermission = false

    // Latest live perception readings
    private var latestHeadPoseInPerception = Pose(Vector3.Zero, Quaternion.Identity)
    private var latestTrackedFloorYInActivity: Float? = null
    private var latestHitResult: HitResult? = null
    private var latestHitPlane: Plane? = null
    private var latestHitSurfaceLabel: String = "Space"
    private var cachedHitResult: HitResult? = null
    private var cachedHitPlane: Plane? = null
    private var cachedHitLabel: String = "Surface"
    private var cachedHitTimeMs: Long = 0L
    private var latestFallbackPoseInActivity = Pose(Vector3(0f, -0.2f, -1.35f), Quaternion.Identity)
    private var latestPreviewBasePosInActivity: Vector3 = Vector3(0f, -0.2f, -1.35f)
    private var latestPreviewRotInActivity: Quaternion = Quaternion.Identity
    private var latestPointerRayInActivity: Ray? = null
    private var latestPointerRayTimeMs: Long = 0L
    private var initialCapturedPointerDir: Vector3? = null
    private var pointerActivelyMovedSinceArm = false
    private var downLockedHitResult: HitResult? = null
    private var downLockedHitPlane: Plane? = null
    private var downLockedHitLabel: String = "Surface"
    private var downLockedFallbackPose: Pose? = null
    private var downLockedPreviewPosInActivity: Vector3? = null
    private var downLockedPreviewRotInActivity: Quaternion? = null
    private var downLockedHasHit: Boolean = false
    private var downLockedAtMs: Long = 0L
    private var placementArmedAtMs: Long = 0L
    private var sawCapturedDownSinceArmed = false
    private var lastPlacementConfirmMs: Long = 0L

    // Hand gesture state in ActivitySpace
    private enum class HandSide { LEFT, RIGHT }

    private class HandTrackerState {
        var tracked = false
        var pinching = false
        var rawPinchPoint = Vector3.Zero
        var pinchPoint = Vector3.Zero
        var palmPoint = Vector3.Zero
        var touchPoints: List<Vector3> = emptyList()
        var lastFrameTimeMs = 0L
        var lastTrackedAtMs = 0L
        var lastPinchingAtMs = 0L
        var hasFilterSeed = false
        var activePettingAnimalId: String? = null
        var lastPetContactPoint: Vector3? = null
        var strokeDistanceAccumMeters: Float = 0f
        var lastTouchTriggerMs: Long = 0L
    }

    private val leftHandState = HandTrackerState()
    private val rightHandState = HandTrackerState()

    // Close-up 1-hand grab state
    private var sculptTargetId: String? = null
    private val sculptHands = mutableSetOf<HandSide>()
    private val sculptSamples = ArrayDeque<SpatialMath.TimedPoseSample<Unit>>()
    private var sculptBaseScaleMultiplier = 1.0f
    private var sculptSmoothedScaleMultiplier = 1.0f
    private var sculptBaseHandDist = 0f
    private var sculptBaseRotation = Quaternion.Identity
    private var sculptBaseHandVec = Vector3.Zero
    private var sculptOffsetInActivity = Vector3.Zero
    private var sculptSmoothedAnchorPos = Vector3.Zero
    private var sculptFirstHandGrabbedAtMs = 0L

    // Always-on remote Two-Hand Pinch / Zoom state
    private var zoomTargetId: String? = null
    private var zoomBaseHandDist = 0f
    private var zoomBaseScaleMultiplier = 1.0f
    private var zoomCurrentSmoothedScale = 1.0f
    private var zoomNeedsRebaselineOnResume = false
    private var zoomLastActiveBothPinchMs = 0L
    private var bothPinchingSinceMs = 0L
    private var lastScaleUiSyncMs = 0L
    private var suppressSingleHandUntilBothOpen = false

    private var spawnCounter = 0

    private data class PlacedAnimalRuntimeNode(
        val instanceId: String,
        val species: AnimalSpecies,
        var anchor: Anchor?,
        var anchorSpace: AnchorSpace?,
        var anchorLastPosInActivity: Vector3? = null,
        val entity: GltfModelEntity,
        val movableComponent: MovableComponent?,
        val interactableComponent: InteractableComponent?,
        var overrideMaterial: KhronosPbrMaterial? = null,
        var localOffset: Vector3 = Vector3.Zero,
        var localRotation: Quaternion = Quaternion.Identity,
        var currentScaleMultiplier: Float = 1.0f,
        var dragStartActivityPos: Vector3 = Vector3.Zero,
        var dragCurrentActivityPos: Vector3 = Vector3.Zero,
        var lastDragSurfaceHit: SurfaceRayHit? = null,
        var lastDragSurfaceHitMs: Long = 0L,
        val dragSamples: ArrayDeque<SpatialMath.TimedPoseSample<SurfaceRayHit?>> = ArrayDeque(),
        var lastMoveEndMs: Long = 0L,
        var roamTarget: Vector3 = SpatialMath.generateRoamWaypoint(1),
        var roamSeed: Int = 1,
        var roamHomeOffset: Vector3 = Vector3.Zero,
        var roamSurfaceLabel: String = "Floor",
        val roamRandom: kotlin.random.Random = kotlin.random.Random(System.nanoTime() xor instanceId.hashCode().toLong()),
        var activeRoamLeg: SpatialMath.RoamLeg? = null,
        var roamLegProgress: Float = 0f,
        var roamLastHeadingRad: Float? = null,
        var roamPauseUntilMs: Long = 0L,
        var isInRoamPause: Boolean = false,
        var isFleeingEncounter: Boolean = false,
        var fleeingFromId: String? = null,
        var fleeCooldownUntilMs: Long = 0L,
        var trickEndTimeMs: Long = 0L,
        var trickStartTimeMs: Long = 0L,
        var previousBehaviorBeforeTrick: AnimalBehavior = AnimalBehavior.IDLE,
        var lastPetTimeMs: Long = 0L,
        var petReactionStartMs: Long = 0L,
        var petReactionEndMs: Long = 0L,
        var lastPetSoundMs: Long = 0L,
        var lastPetChimeMs: Long = 0L,
        var handAttentionTargetInActivity: Vector3? = null,
        var handAttentionUntilMs: Long = 0L,
        var hasPetScaleActive: Boolean = false,
        var needsIdleResumeAfterPet: Boolean = false,
        var hoverPetContactPoint: Vector3? = null,
        var hoverStrokeAccumMeters: Float = 0f,
        var dropStartTimeMs: Long = 0L,
        var dropDurationMs: Long = 280L,
        var dropStartHeightMeters: Float = 0f,
        var isBeingSystemMoved: Boolean = false,
        var isDisposed: Boolean = false
    )

    fun updatePermissions(
        sceneUnderstandingGranted: Boolean,
        handTrackingGranted: Boolean,
        headTrackingGranted: Boolean
    ) {
        val changed = hasScenePermission != sceneUnderstandingGranted ||
            hasHandPermission != handTrackingGranted ||
            hasHeadPermission != headTrackingGranted
        hasScenePermission = sceneUnderstandingGranted
        hasHandPermission = handTrackingGranted
        hasHeadPermission = headTrackingGranted

        _perceptionSummary.update {
            it.copy(
                hasScenePermission = sceneUnderstandingGranted,
                hasHandPermission = handTrackingGranted
            )
        }
        if (changed) {
            activeSession?.let {
                configureSession(it)
                ensurePerceptionCollectorsStarted(it)
            }
        }
    }

    fun attachSession(session: Session?, isSpatial3dEnabled: Boolean) {
        _isSpatial3dReady.value = isSpatial3dEnabled
        if (session == null || !isSpatial3dEnabled) {
            if (activeSession != session) {
                detachSession()
            }
            return
        }
        if (activeSession === session && sessionJob?.isActive == true) {
            ensurePerceptionCollectorsStarted(session)
            return
        }
        detachSession()
        activeSession = session
        configureSession(session)

        sessionJob = controllerScope.launch {
            launch { preloadCoreAssets(session) }
            launch { runPerceptionAndBehaviorLoop(session) }
        }
        ensurePerceptionCollectorsStarted(session)
    }

    private fun ensurePerceptionCollectorsStarted(session: Session) {
        if (hasScenePermission && planesJob?.isActive != true) {
            planesJob = controllerScope.launch { collectPlanes(session) }
        }
        if (hasHandPermission && leftHandJob?.isActive != true) {
            leftHandJob = controllerScope.launch { collectHand(session, HandSide.LEFT) }
        }
        if (hasHandPermission && rightHandJob?.isActive != true) {
            rightHandJob = controllerScope.launch { collectHand(session, HandSide.RIGHT) }
        }
    }

    fun detachSession() {
        sessionJob?.cancel()
        sessionJob = null
        planesJob?.cancel()
        planesJob = null
        leftHandJob?.cancel()
        leftHandJob = null
        rightHandJob?.cancel()
        rightHandJob = null
        clearReticle()
        disposeRuntimeEntitiesOnly()
        activeSession = null
        _perceptionSummary.update {
            it.copy(
                isSessionConfigured = false,
                hasSurfaceHit = false,
                leftHandTracked = false,
                rightHandTracked = false
            )
        }
    }

    private fun configureSession(session: Session) {
        val planeMode = if (hasScenePermission) {
            PlaneTrackingMode.HORIZONTAL_AND_VERTICAL
        } else {
            PlaneTrackingMode.DISABLED
        }
        val handMode = if (hasHandPermission) {
            HandTrackingMode.BOTH
        } else {
            HandTrackingMode.DISABLED
        }
        val deviceMode = if (hasHeadPermission) {
            DeviceTrackingMode.SPATIAL
        } else {
            DeviceTrackingMode.DISABLED
        }

        var configured = false
        var statusMsg = "Scanning room surfaces..."

        val primaryAttempt = runCatching {
            session.configure(
                Config.Builder(session.config)
                    .setPlaneTracking(planeMode)
                    .setHandTracking(handMode)
                    .setDeviceTracking(deviceMode)
                    .build()
            )
        }
        if (primaryAttempt.getOrNull() is SessionConfigureSuccess) {
            configured = true
            statusMsg = buildStatusMessage(planeMode, handMode)
        } else {
            // Fallback without DeviceTrackingMode in case an emulator/device lacks SPATIAL device tracking
            val fallbackAttempt = runCatching {
                session.configure(
                    Config.Builder(session.config)
                        .setPlaneTracking(planeMode)
                        .setHandTracking(handMode)
                        .build()
                )
            }
            if (fallbackAttempt.getOrNull() is SessionConfigureSuccess) {
                configured = true
                statusMsg = buildStatusMessage(planeMode, handMode)
            } else {
                statusMsg = if (!hasScenePermission && !hasHandPermission) {
                    "Grant Scene & Hand permissions to detect tables and pet animals."
                } else {
                    "XR perception limited on this device; Place in Front remains ready."
                }
            }
        }

        _perceptionSummary.update {
            it.copy(
                isSessionConfigured = configured,
                statusBanner = statusMsg
            )
        }
    }

    private fun buildStatusMessage(planeMode: PlaneTrackingMode, handMode: HandTrackingMode): String {
        return when {
            planeMode != PlaneTrackingMode.DISABLED && handMode != HandTrackingMode.DISABLED ->
                "XREAL AURA tracking active: aim at tables/floors/walls or reach with your hands."
            planeMode != PlaneTrackingMode.DISABLED ->
                "Surface tracking active. Enable Hand Tracking for pinch & pet gestures."
            handMode != HandTrackingMode.DISABLED ->
                "Hand tracking active. Grant Scene Understanding for room surface anchoring."
            else ->
                "Grant Scene Understanding & Hand Tracking permissions for full XR immersion."
        }
    }

    private suspend fun preloadCoreAssets(session: Session) {
        if (!session.scene.spatialCapabilities.contains(SpatialCapability.SPATIAL_3D_CONTENT)) return
        ensureModelLoaded(session, AnimalCatalog.RETICLE_ASSET_PATH)?.let { reticleModel ->
            if (reticleEntity == null) {
                runCatching {
                    val entity = GltfModelEntity.create(session, reticleModel).apply {
                        parent = session.scene.activitySpace
                        setEnabled(false)
                    }
                    entity.getAnimations().firstOrNull()?.start(GltfAnimationStartOptions(shouldLoop = true))
                    runCatching {
                        InteractableComponent.create(session, mainExecutor) { event ->
                            if (_isPlacingAnimal.value && event.action == InputEvent.Action.UP) {
                                val elapsed = System.currentTimeMillis() - placementArmedAtMs
                                if (elapsed >= 320L) {
                                    confirmPlacement()
                                }
                            }
                        }.also { entity.addComponent(it) }
                    }
                    reticleEntity = entity
                }.onFailure { err ->
                    Log.w(TAG, "Unable to instantiate reticle entity: ${err.message}")
                }
            }
        }
        // Preload hand touch feedback orbs (left & right)
        ensureModelLoaded(session, AnimalCatalog.HAND_TOUCH_ORB_ASSET_PATH)?.let { orbModel ->
            if (leftHandOrbEntity == null) {
                runCatching {
                    leftHandOrbEntity = GltfModelEntity.create(session, orbModel).apply {
                        parent = session.scene.activitySpace
                        setEnabled(false)
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Unable to instantiate left hand orb: ${err.message}")
                }
            }
            if (rightHandOrbEntity == null) {
                runCatching {
                    rightHandOrbEntity = GltfModelEntity.create(session, orbModel).apply {
                        parent = session.scene.activitySpace
                        setEnabled(false)
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Unable to instantiate right hand orb: ${err.message}")
                }
            }
        }

        // Preload pool of 3 floating 3D heart effects for petting
        ensureModelLoaded(session, AnimalCatalog.PET_HEART_ASSET_PATH)?.let { heartModel ->
            if (petHeartEffects.isEmpty()) {
                repeat(3) {
                    runCatching {
                        val heart = GltfModelEntity.create(session, heartModel).apply {
                            parent = session.scene.activitySpace
                            setEnabled(false)
                        }
                        petHeartEffects.add(PetHeartEffect(entity = heart))
                    }.onFailure { err ->
                        Log.w(TAG, "Unable to instantiate pet heart entity: ${err.message}")
                    }
                }
            }
        }

        // Preload the 3D display shelves and all 6 lined-up animated animal figurines
        initializeShelfEntitiesIfNeeded(session)

        // Preload the currently selected species so first placement feels instant
        ensureModelLoaded(session, _selectedSpecies.value.assetPath)
    }

    private fun selectAndArmShelfSpecies(session: Session, slot: ShelfAnimalSlot) {
        slot.lastHandledSelectMs = System.currentTimeMillis()
        slot.pointerPressedUntilMs = 0L
        slot.handledByMoveCycle = false
        if (hoveredShelfSpeciesIdByPointer == slot.species.id) {
            hoveredShelfSpeciesIdByPointer = null
        }
        _highlightedShelfSpeciesId.value = null
        _activeShelfStatus.value = null
        audioController.playAtEntity(
            session,
            slot.entity,
            AnimalCatalog.PLACE_POP_SOUND_PATH,
            volume = 0.65f,
            rate = 1.2f
        )
        startPlacingSpecies(slot.species)
    }

    private suspend fun initializeShelfEntitiesIfNeeded(session: Session) {
        if (!session.scene.spatialCapabilities.contains(SpatialCapability.SPATIAL_3D_CONTENT)) return

        if (shelfRackEntity == null) {
            ensureModelLoaded(session, AnimalCatalog.SHELF_PLANK_ASSET_PATH)?.let { rackModel ->
                runCatching {
                    val rack = GltfModelEntity.create(session, rackModel).apply {
                        parent = session.scene.activitySpace
                        setEnabled(false)
                    }
                    // Enable rack collider so hovering/clicking an animal's coaster or plank zone also selects it
                    runCatching {
                        InteractableComponent.create(session, mainExecutor) { event ->
                            val hitPos = event.hitInfoList.firstOrNull()?.hitPosition
                            when (event.action) {
                                InputEvent.Action.HOVER_ENTER, InputEvent.Action.HOVER_MOVE -> {
                                    if (activeShelfMoveSpeciesId == null && carriedShelfAnimal == null && !_isPlacingAnimal.value) {
                                        val idx = hitPos?.let {
                                            SpatialMath.resolveShelfSlotFromRackHit(
                                                hitPosInActivity = it,
                                                rackPoseInActivity = currentRackPoseInActivity,
                                                rackWidthMeters = currentRackWidthMeters
                                            )
                                        }
                                        val slot = idx?.let { shelfAnimalSlots.getOrNull(it) }
                                        if (slot != null) {
                                            hoveredShelfSpeciesIdByPointer = slot.species.id
                                            hoveredShelfUntilMs = System.currentTimeMillis() + 180L
                                            _highlightedShelfSpeciesId.value = slot.species.id
                                            _activeShelfStatus.value =
                                                "Click to place ${slot.species.emojiBadge} ${slot.species.name} • Or drag off shelf"
                                        }
                                    }
                                }
                                InputEvent.Action.DOWN -> {
                                    val idx = hitPos?.let {
                                        SpatialMath.resolveShelfSlotFromRackHit(
                                            hitPosInActivity = it,
                                            rackPoseInActivity = currentRackPoseInActivity,
                                            rackWidthMeters = currentRackWidthMeters
                                        )
                                    }
                                    rackDownSlotIndex = idx
                                    rackDownTimeMs = System.currentTimeMillis()
                                    if (idx != null) {
                                        shelfAnimalSlots.getOrNull(idx)?.let { slot ->
                                            _selectedSpecies.value = slot.species
                                        }
                                    }
                                }
                                InputEvent.Action.UP -> {
                                    val upIdx = hitPos?.let {
                                        SpatialMath.resolveShelfSlotFromRackHit(
                                            hitPosInActivity = it,
                                            rackPoseInActivity = currentRackPoseInActivity,
                                            rackWidthMeters = currentRackWidthMeters
                                        )
                                    } ?: rackDownSlotIndex
                                    val pressElapsed = System.currentTimeMillis() - rackDownTimeMs
                                    rackDownSlotIndex = null
                                    if (upIdx != null &&
                                        !_isPlacingAnimal.value &&
                                        activeShelfMoveSpeciesId == null &&
                                        carriedShelfAnimal == null &&
                                        pressElapsed <= 1200L
                                    ) {
                                        val slot = shelfAnimalSlots.getOrNull(upIdx)
                                        if (slot != null && System.currentTimeMillis() - slot.lastHandledSelectMs > 260L) {
                                            selectAndArmShelfSpecies(session, slot)
                                        }
                                    }
                                }
                            }
                        }.also { rack.addComponent(it) }
                    }
                    shelfRackEntity = rack
                }.onFailure { err ->
                    Log.w(TAG, "Unable to instantiate 3D display shelf rack: ${err.message}")
                }
            }
        }

        if (shelfAnimalSlots.isEmpty()) {
            AnimalCatalog.allSpecies.forEachIndexed { idx, species ->
                val model = ensureModelLoaded(session, species.assetPath) ?: return@forEachIndexed
                runCatching {
                    val initScale = species.shelfUnitScale * currentRackWidthMeters
                    val entity = GltfModelEntity.create(session, model).apply {
                        parent = session.scene.activitySpace
                        setScale(initScale)
                        setEnabled(false)
                        contentDescription = "Pick up ${species.name}"
                    }
                    playMatchingAnimation(entity, species.idleAnimationCandidates, loop = true)

                    val slot = ShelfAnimalSlot(
                        slotIndex = idx,
                        species = species,
                        entity = entity,
                        currentShelfScale = initScale
                    )
                    // Attaching InteractableComponent enables the full 3D glTF mesh collider in SceneCore
                    // so clicking or dragging anywhere on the animal body (not just its feet) works.
                    runCatching {
                        InteractableComponent.create(session, mainExecutor) { event ->
                            when (event.action) {
                                InputEvent.Action.HOVER_ENTER, InputEvent.Action.HOVER_MOVE -> {
                                    if (!slot.isBeingDragged && carriedShelfAnimal == null && !_isPlacingAnimal.value) {
                                        hoveredShelfSpeciesIdByPointer = species.id
                                        hoveredShelfUntilMs = System.currentTimeMillis() + 200L
                                        _highlightedShelfSpeciesId.value = species.id
                                        _activeShelfStatus.value =
                                            "Click anywhere on ${species.emojiBadge} ${species.name} to place • Or drag off shelf"
                                    }
                                }
                                InputEvent.Action.HOVER_EXIT -> {
                                    // Keep hoveredShelfUntilMs grace window; expired cleanly in updateAnimalShelfEntities
                                }
                                InputEvent.Action.DOWN -> {
                                    if (carriedShelfAnimal == null && !_isPlacingAnimal.value) {
                                        val nowMs = System.currentTimeMillis()
                                        slot.pointerPressedUntilMs = nowMs + 600L
                                        slot.handledByMoveCycle = false
                                        _selectedSpecies.value = species
                                        _highlightedShelfSpeciesId.value = species.id
                                        hoveredShelfSpeciesIdByPointer = species.id
                                        hoveredShelfUntilMs = nowMs + 600L
                                    }
                                }
                                InputEvent.Action.UP -> {
                                    slot.pointerPressedUntilMs = 0L
                                    controllerScope.launch {
                                        delay(65L)
                                        val now = System.currentTimeMillis()
                                        if (!slot.isBeingDragged &&
                                            !slot.handledByMoveCycle &&
                                            activeShelfMoveSpeciesId == null &&
                                            carriedShelfAnimal == null &&
                                            !_isPlacingAnimal.value &&
                                            now - slot.lastHandledSelectMs > 260L
                                        ) {
                                            selectAndArmShelfSpecies(session, slot)
                                        }
                                    }
                                }
                            }
                        }.also { entity.addComponent(it) }
                    }
                    runCatching {
                        MovableComponent.createCustomMovable(
                            session = session,
                            scaleInZ = false,
                            executor = mainExecutor,
                            entityMoveListener = object : EntityMoveListener {
                                override fun onMoveStart(
                                    entity: Entity,
                                    initialInputRay: Ray,
                                    initialPose: Pose,
                                    initialScale: Float,
                                    initialParent: Entity
                                ) {
                                    if (carriedShelfAnimal != null) return
                                    slot.isBeingDragged = true
                                    slot.handledByMoveCycle = true
                                    slot.pointerPressedUntilMs = 0L
                                    activeShelfMoveSpeciesId = species.id
                                    slot.dragStartPosInActivity = initialPose.translation
                                    slot.dragCurrentPosInActivity = initialPose.translation
                                    slot.maxDragTravelMeters = 0f
                                    slot.lastDragSurfaceHit = null
                                    slot.lastDragSurfaceHitMs = 0L
                                    slot.dragSamples.clear()
                                    _selectedSpecies.value = species
                                    _highlightedShelfSpeciesId.value = species.id
                                    _activeShelfStatus.value = "Dragging ${species.emojiBadge} ${species.name} • Drop onto surface"
                                    audioController.playAtEntity(
                                        session,
                                        entity,
                                        AnimalCatalog.PLACE_POP_SOUND_PATH,
                                        volume = 0.7f,
                                        rate = 1.25f
                                    )
                                }

                                override fun onMoveUpdate(
                                    entity: Entity,
                                    currentInputRay: Ray,
                                    currentPose: Pose,
                                    currentScale: Float
                                ) {
                                    if (!slot.isBeingDragged) return
                                    val nowMs = System.currentTimeMillis()
                                    val rawArcPos = currentPose.translation
                                    val pullDist = Vector3.distance(slot.dragStartPosInActivity, rawArcPos)
                                    if (pullDist > slot.maxDragTravelMeters) {
                                        slot.maxDragTravelMeters = pullDist
                                    }
                                    val headInActivity = session.scene.perceptionSpace.transformPoseTo(
                                        latestHeadPoseInPerception,
                                        session.scene.activitySpace
                                    ).translation

                                    if (slot.maxDragTravelMeters < 0.085f) {
                                        slot.dragCurrentPosInActivity = rawArcPos
                                        entity.setPose(currentPose)
                                        entity.setScale(slot.currentShelfScale)
                                        reticleEntity?.setEnabled(false)
                                        return
                                    }

                                    val allowVert = species.preferredSurface == PreferredSurface.WALL_OR_PERCH ||
                                        _surfaceFilter.value == SurfaceFilter.VERTICAL_ONLY
                                    val surfaceHit = findSurfaceHitAlongRay(session, currentInputRay, allowVertical = allowVert)
                                    val desiredPos: Vector3
                                    if (surfaceHit != null) {
                                        slot.lastDragSurfaceHit = surfaceHit
                                        slot.lastDragSurfaceHitMs = nowMs
                                        desiredPos = surfaceHit.poseInActivity.translation
                                        reticleEntity?.let { reticle ->
                                            reticle.setPose(surfaceHit.poseInActivity)
                                            reticle.setEnabled(true)
                                        }
                                        _activeShelfStatus.value = "Drop ${species.emojiBadge} ${species.name} onto ${surfaceHit.surfaceLabel}"
                                    } else if (currentInputRay.direction.y < -0.09f) {
                                        val floorY = getEstimatedFloorYInActivity(session, headInActivity)
                                        val floorPos = SpatialMath.intersectRayWithHorizontalPlaneY(
                                            rayOrigin = currentInputRay.origin,
                                            rayDirection = currentInputRay.direction,
                                            planeY = floorY
                                        )
                                        if (floorPos != null) {
                                            desiredPos = floorPos
                                            reticleEntity?.let { reticle ->
                                                reticle.setPose(Pose(floorPos, Quaternion.Identity))
                                                reticle.setEnabled(true)
                                            }
                                            _activeShelfStatus.value = "Drop ${species.emojiBadge} ${species.name} onto Floor"
                                        } else {
                                            desiredPos = rawArcPos
                                            val dropBelow = findDropTargetBelow(session, rawArcPos)
                                            if (dropBelow != null) {
                                                val dropPose = session.scene.perceptionSpace.transformPoseTo(
                                                    dropBelow.hit.hitPose,
                                                    session.scene.activitySpace
                                                )
                                                reticleEntity?.let { r -> r.setPose(dropPose); r.setEnabled(true) }
                                                _activeShelfStatus.value = "Drop ${species.emojiBadge} ${species.name} onto ${dropBelow.surfaceLabel}"
                                            } else {
                                                reticleEntity?.setEnabled(false)
                                            }
                                        }
                                    } else {
                                        desiredPos = rawArcPos
                                        val dropBelow = findDropTargetBelow(session, rawArcPos)
                                        if (dropBelow != null) {
                                            val dropPose = session.scene.perceptionSpace.transformPoseTo(
                                                dropBelow.hit.hitPose,
                                                session.scene.activitySpace
                                            )
                                            reticleEntity?.let { r -> r.setPose(dropPose); r.setEnabled(true) }
                                            _activeShelfStatus.value = "Drop ${species.emojiBadge} ${species.name} onto ${dropBelow.surfaceLabel}"
                                        } else {
                                            reticleEntity?.setEnabled(false)
                                        }
                                    }

                                    slot.dragCurrentPosInActivity = Vector3.lerp(
                                        slot.dragCurrentPosInActivity,
                                        desiredPos,
                                        0.52f
                                    )
                                    val distForScale = if (surfaceHit != null || currentInputRay.direction.y < -0.09f) {
                                        maxOf(pullDist, Vector3.distance(slot.dragStartPosInActivity, slot.dragCurrentPosInActivity))
                                    } else {
                                        pullDist
                                    }
                                    val scale = SpatialMath.computeShelfCarryScale(
                                        shelfScale = slot.currentShelfScale,
                                        fullRoomScale = species.defaultScale,
                                        distanceFromShelfMeters = distForScale
                                    )
                                    val uprightRot = SpatialMath.computeUprightYawRotation(
                                        slot.dragCurrentPosInActivity,
                                        headInActivity,
                                        species.modelForwardYawOffsetDeg
                                    )
                                    slot.dragSamples.addLast(
                                        SpatialMath.TimedPoseSample(
                                            timestampMs = nowMs,
                                            position = slot.dragCurrentPosInActivity,
                                            rotation = uprightRot,
                                            payload = surfaceHit
                                        )
                                    )
                                    while (slot.dragSamples.isNotEmpty() && nowMs - slot.dragSamples.first().timestampMs > 600L) {
                                        slot.dragSamples.removeFirst()
                                    }
                                    val groundYOffset = -species.modelBaseCenterRaw.y * scale
                                    entity.setPose(
                                        Pose(
                                            Vector3(
                                                slot.dragCurrentPosInActivity.x,
                                                slot.dragCurrentPosInActivity.y + groundYOffset,
                                                slot.dragCurrentPosInActivity.z
                                            ),
                                            uprightRot
                                        )
                                    )
                                    entity.setScale(scale)
                                }

                                override fun onMoveEnd(
                                    entity: Entity,
                                    finalInputRay: Ray,
                                    finalPose: Pose,
                                    finalScale: Float,
                                    updatedParent: Entity?
                                ) {
                                    val nowMs = System.currentTimeMillis()
                                    val rawEndPos = finalPose.translation
                                    val maxMoved = maxOf(
                                        slot.maxDragTravelMeters,
                                        Vector3.distance(slot.dragStartPosInActivity, rawEndPos)
                                    )
                                    val finalCarryPos = slot.dragCurrentPosInActivity
                                    val settled = SpatialMath.selectPreReleasePoseSample(
                                        samples = slot.dragSamples.toList(),
                                        releaseTimeMs = nowMs,
                                        lookbackMs = 135L
                                    )
                                    slot.dragSamples.clear()

                                    slot.isBeingDragged = false
                                    slot.pointerPressedUntilMs = 0L
                                    slot.lastHandledSelectMs = nowMs
                                    slot.handledByMoveCycle = false
                                    slot.maxDragTravelMeters = 0f
                                    slot.lastDragSurfaceHit = null
                                    if (activeShelfMoveSpeciesId == species.id) {
                                        activeShelfMoveSpeciesId = null
                                        _activeShelfStatus.value = null
                                    }
                                    hoveredShelfSpeciesIdByPointer = null
                                    _highlightedShelfSpeciesId.value = null
                                    reticleEntity?.setEnabled(false)
                                    slot.restockPopStartMs = nowMs
                                    entity.setAlpha(1f)
                                    playMatchingAnimation(slot.entity, species.idleAnimationCandidates, loop = true)

                                    if (maxMoved < 0.085f) {
                                        startPlacingSpecies(species)
                                    } else {
                                        controllerScope.launch {
                                            val settledPos = settled?.position ?: finalCarryPos
                                            val headAct = session.scene.perceptionSpace.transformPoseTo(
                                                latestHeadPoseInPerception,
                                                session.scene.activitySpace
                                            ).translation
                                            val settledRot = settled?.rotation ?: SpatialMath.computeUprightYawRotation(
                                                settledPos,
                                                headAct,
                                                species.modelForwardYawOffsetDeg
                                            )
                                            val settledHit = settled?.payload?.takeIf {
                                                Vector3.distance(it.poseInActivity.translation, settledPos) <= 0.10f
                                            }
                                            if (settledHit != null) {
                                                spawnEntityAtHit(
                                                    session = session,
                                                    species = species,
                                                    hit = settledHit.hit,
                                                    plane = settledHit.plane,
                                                    surfaceLabel = settledHit.surfaceLabel,
                                                    dropStartHeightMeters = 0f,
                                                    exactActivityPos = settledPos,
                                                    exactActivityRot = settledRot
                                                )
                                            } else {
                                                spawnDroppedAnimalFromShelf(
                                                    session = session,
                                                    species = species,
                                                    dropPoseInActivity = Pose(settledPos, settledRot),
                                                    exactActivityRot = settledRot
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        ).apply {
                            size = FloatSize3d(0.16f, 0.16f, 0.16f)
                        }.also { entity.addComponent(it) }
                    }
                    shelfAnimalSlots.add(slot)
                }.onFailure { err ->
                    Log.w(TAG, "Unable to instantiate shelf figurine for ${species.id}: ${err.message}")
                }
            }
        }
    }

    private fun getEstimatedFloorYInActivity(session: Session, headInActivity: Vector3): Float {
        return latestTrackedFloorYInActivity ?: (headInActivity.y - 1.35f)
    }

    private fun findSurfaceHitAlongRay(
        session: Session,
        rayInActivity: Ray,
        allowVertical: Boolean
    ): SurfaceRayHit? {
        if (!hasScenePermission || rayInActivity.direction.lengthSquared < 1e-6f) return null
        val originP = session.scene.activitySpace.transformPositionTo(
            rayInActivity.origin,
            session.scene.perceptionSpace
        )
        val dirP = session.scene.activitySpace.transformDirectionTo(
            rayInActivity.direction,
            session.scene.perceptionSpace
        ).toNormalized()
        val hits = runCatching { hitTest(session, Ray(originP, dirP)) }.getOrDefault(emptyList())

        var bestHorizontal: SurfaceRayHit? = null
        var bestHorizontalDist = Float.POSITIVE_INFINITY
        var bestVertical: SurfaceRayHit? = null
        var bestVerticalDist = Float.POSITIVE_INFINITY

        for (hit in hits) {
            val plane = hit.trackable as? Plane ?: continue
            val pState = plane.state.value
            if (pState.trackingState != TrackingState.TRACKING) continue
            if (plane.type == PlaneType.HORIZONTAL_UPWARD_FACING && hit.distance in 0.25f..4.5f) {
                if (hit.distance < bestHorizontalDist) {
                    bestHorizontalDist = hit.distance
                    val poseAct = session.scene.perceptionSpace.transformPoseTo(
                        hit.hitPose,
                        session.scene.activitySpace
                    )
                    bestHorizontal = SurfaceRayHit(
                        hit = hit,
                        plane = plane,
                        surfaceLabel = formatPlaneLabel(pState.label, plane.type),
                        poseInActivity = poseAct
                    )
                }
            } else if (allowVertical && plane.type == PlaneType.VERTICAL && hit.distance in 0.25f..4.0f) {
                if (hit.distance < bestVerticalDist) {
                    bestVerticalDist = hit.distance
                    val poseAct = session.scene.perceptionSpace.transformPoseTo(
                        hit.hitPose,
                        session.scene.activitySpace
                    )
                    bestVertical = SurfaceRayHit(
                        hit = hit,
                        plane = plane,
                        surfaceLabel = formatPlaneLabel(pState.label, plane.type),
                        poseInActivity = poseAct
                    )
                }
            }
        }
        return bestHorizontal ?: bestVertical
    }

    private suspend fun ensureModelLoaded(session: Session, assetPath: String): GltfModel? {
        modelCache[assetPath]?.let { return it }
        return runCatching {
            GltfModel.create(session, Paths.get(assetPath)).also { loaded ->
                modelCache[assetPath] = loaded
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to load glTF model $assetPath", err)
        }.getOrNull()
    }

    private suspend fun collectPlanes(session: Session) {
        if (!hasScenePermission) return
        runCatching {
            Plane.subscribe(session).collect { planes ->
                var tables = 0
                var floors = 0
                var walls = 0
                var others = 0
                var floorYCandidate: Float? = null
                var lowestHorizontalY: Float? = null
                planes.forEach { plane ->
                    val state = plane.state.value
                    if (state.trackingState == TrackingState.TRACKING && state.subsumedBy == null) {
                        when (state.label) {
                            PlaneLabel.TABLE -> tables++
                            PlaneLabel.FLOOR -> {
                                floors++
                                val fy = session.scene.perceptionSpace.transformPoseTo(
                                    state.centerPose,
                                    session.scene.activitySpace
                                ).translation.y
                                if (floorYCandidate == null || fy < floorYCandidate!!) {
                                    floorYCandidate = fy
                                }
                            }
                            PlaneLabel.WALL -> walls++
                            else -> others++
                        }
                        if (plane.type == PlaneType.HORIZONTAL_UPWARD_FACING) {
                            val hy = session.scene.perceptionSpace.transformPoseTo(
                                state.centerPose,
                                session.scene.activitySpace
                            ).translation.y
                            if (lowestHorizontalY == null || hy < lowestHorizontalY!!) {
                                lowestHorizontalY = hy
                            }
                        }
                    }
                }
                if (floorYCandidate != null) {
                    latestTrackedFloorYInActivity = floorYCandidate
                } else if (lowestHorizontalY != null && latestTrackedFloorYInActivity == null) {
                    latestTrackedFloorYInActivity = lowestHorizontalY
                }
                _perceptionSummary.update {
                    it.copy(
                        tableCount = tables,
                        floorCount = floors,
                        wallCount = walls,
                        otherSurfaceCount = others
                    )
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Plane subscription ended: ${err.message}")
        }
    }

    private suspend fun collectHand(session: Session, side: HandSide) {
        if (!hasHandPermission) return
        var attempt = 0
        while (controllerScope.isActive && attempt < 5) {
            attempt++
            val result = runCatching {
                val hand = if (side == HandSide.LEFT) Hand.left(session) else Hand.right(session)
                hand.state.collect { state ->
                    val nowMs = System.currentTimeMillis()
                    val targetState = if (side == HandSide.LEFT) leftHandState else rightHandState
                    val handOrb = if (side == HandSide.LEFT) leftHandOrbEntity else rightHandOrbEntity
                    val isTracked = state.trackingState == TrackingState.TRACKING
                    val joints = state.handJoints
                    val thumbTip = joints[HandJointType.THUMB_TIP]
                    val indexTip = joints[HandJointType.INDEX_TIP]
                    val palmPose = joints[HandJointType.PALM]
                    val wristPose = joints[HandJointType.WRIST]
                    val indexProxPose = joints[HandJointType.INDEX_PROXIMAL]
                    val indexInterPose = joints[HandJointType.INDEX_INTERMEDIATE]
                    val middleTipPose = joints[HandJointType.MIDDLE_TIP]

                    if (!isTracked || thumbTip == null || indexTip == null) {
                        val activeGestureHolding = carriedShelfAnimal?.side == side ||
                            zoomTargetId != null ||
                            side in sculptHands
                        // Brief tracking-loss grace window so a single dropped optical frame
                        // never drops a carried animal or snaps a two-hand zoom.
                        if (activeGestureHolding && targetState.lastTrackedAtMs > 0L && nowMs - targetState.lastTrackedAtMs <= 220L) {
                            return@collect
                        }
                        if (carriedShelfAnimal?.side == side) {
                            finishShelfHandDrop(session, carriedShelfAnimal?.currentCarryPosInActivity ?: targetState.pinchPoint)
                        }
                        targetState.tracked = false
                        targetState.pinching = false
                        targetState.hasFilterSeed = false
                        targetState.touchPoints = emptyList()
                        targetState.activePettingAnimalId = null
                        targetState.lastPetContactPoint = null
                        targetState.strokeDistanceAccumMeters = 0f
                        handOrb?.setEnabled(false)
                        if (side in sculptHands) {
                            onSculptHandRelease(session, side)
                        }
                        syncHandSummary()
                        return@collect
                    }

                    val activitySpace = session.scene.activitySpace
                    val perceptionSpace = session.scene.perceptionSpace
                    val thumbInActivity = perceptionSpace.transformPoseTo(thumbTip, activitySpace).translation
                    val indexInActivity = perceptionSpace.transformPoseTo(indexTip, activitySpace).translation
                    val wristInActivity = wristPose?.let { perceptionSpace.transformPoseTo(it, activitySpace).translation }
                    val indexProxInActivity = indexProxPose?.let { perceptionSpace.transformPoseTo(it, activitySpace).translation }
                    val indexInterInActivity = indexInterPose?.let { perceptionSpace.transformPoseTo(it, activitySpace).translation }
                    val middleTipInActivity = middleTipPose?.let { perceptionSpace.transformPoseTo(it, activitySpace).translation }
                    val rawPalmInActivity = if (palmPose != null) {
                        perceptionSpace.transformPoseTo(palmPose, activitySpace).translation
                    } else {
                        Vector3.lerp(thumbInActivity, indexInActivity, 0.5f)
                    }

                    // Sample fingertips, palm, and distal joints so touching with any part of the hand pets smoothly
                    val sampledPoints = ArrayList<Vector3>(10)
                    sampledPoints.add(rawPalmInActivity)
                    sampledPoints.add(thumbInActivity)
                    sampledPoints.add(indexInActivity)
                    for (jointType in TOUCH_JOINT_TYPES) {
                        val jPose = joints[jointType] ?: continue
                        sampledPoints.add(perceptionSpace.transformPoseTo(jPose, activitySpace).translation)
                    }

                    val dt = if (targetState.lastFrameTimeMs > 0L) {
                        ((nowMs - targetState.lastFrameTimeMs).coerceIn(4L, 100L)) / 1000f
                    } else {
                        1f / 60f
                    }
                    targetState.lastFrameTimeMs = nowMs
                    targetState.lastTrackedAtMs = nowMs

                    val wasPinching = targetState.pinching
                    val nowPinching = SpatialMath.evaluateThumbForefingerPinch(
                        wasPinching = wasPinching,
                        thumbTip = thumbInActivity,
                        indexTip = indexInActivity,
                        wrist = wristInActivity,
                        indexProximal = indexProxInActivity,
                        indexIntermediate = indexInterInActivity,
                        middleTip = middleTipInActivity
                    )
                    val rawPinchMidpoint = Vector3.lerp(thumbInActivity, indexInActivity, 0.5f)
                    val filteredPinch = if (targetState.hasFilterSeed) {
                        SpatialMath.filterPositionOneEuro(
                            previousFiltered = targetState.pinchPoint,
                            rawPosition = rawPinchMidpoint,
                            deltaSec = dt
                        )
                    } else {
                        rawPinchMidpoint
                    }
                    val filteredPalm = if (targetState.hasFilterSeed) {
                        SpatialMath.filterPositionOneEuro(
                            previousFiltered = targetState.palmPoint,
                            rawPosition = rawPalmInActivity,
                            deltaSec = dt
                        )
                    } else {
                        rawPalmInActivity
                    }

                    targetState.hasFilterSeed = true
                    targetState.tracked = true
                    targetState.pinching = nowPinching
                    if (nowPinching) {
                        targetState.lastPinchingAtMs = nowMs
                    }
                    targetState.rawPinchPoint = rawPinchMidpoint
                    targetState.pinchPoint = filteredPinch
                    targetState.palmPoint = filteredPalm
                    targetState.touchPoints = sampledPoints

                    syncHandSummary()
                    handleHandGestureFrame(session, side, wasPinching, nowPinching, filteredPinch, filteredPalm)
                }
            }
            if (result.isSuccess) return
            val err = result.exceptionOrNull()
            Log.w(TAG, "Hand tracking ($side) attempt $attempt failed: ${err?.message}")
            if (attempt < 5 && controllerScope.isActive) {
                delay(600L)
            }
        }
    }

    private fun syncHandSummary() {
        val current = _perceptionSummary.value
        if (current.leftHandTracked == leftHandState.tracked &&
            current.rightHandTracked == rightHandState.tracked &&
            current.leftPinching == leftHandState.pinching &&
            current.rightPinching == rightHandState.pinching
        ) {
            return
        }
        _perceptionSummary.update {
            it.copy(
                leftHandTracked = leftHandState.tracked,
                rightHandTracked = rightHandState.tracked,
                leftPinching = leftHandState.pinching,
                rightPinching = rightHandState.pinching
            )
        }
    }

    private fun beginShelfHandPickup(
        session: Session,
        side: HandSide,
        slot: ShelfAnimalSlot,
        pinchPoint: Vector3
    ) {
        val model = modelCache[slot.species.assetPath] ?: return
        val headInActivity = session.scene.perceptionSpace.transformPoseTo(
            latestHeadPoseInPerception,
            session.scene.activitySpace
        ).translation
        val rot = SpatialMath.computeUprightYawRotation(
            pinchPoint,
            headInActivity,
            slot.species.modelForwardYawOffsetDeg
        )
        val carryEntity = runCatching {
            GltfModelEntity.create(session, model).apply {
                parent = session.scene.activitySpace
                setPose(Pose(pinchPoint, rot))
                setScale(slot.currentShelfScale)
                contentDescription = slot.species.name
            }
        }.getOrNull() ?: return

        playMatchingAnimation(carryEntity, slot.species.idleAnimationCandidates, loop = true)
        slot.entity.setAlpha(0.22f)
        carriedShelfAnimal = CarriedShelfAnimal(
            side = side,
            slotIndex = slot.slotIndex,
            species = slot.species,
            entity = carryEntity,
            pickupOriginInActivity = slot.lastWorldPosInActivity,
            startCarryScale = slot.currentShelfScale,
            currentCarryPosInActivity = pinchPoint,
            pinchLostSinceMs = 0L
        )
        _selectedSpecies.value = slot.species
        _highlightedShelfSpeciesId.value = slot.species.id
        _activeShelfStatus.value = "Carrying ${slot.species.emojiBadge} ${slot.species.name} • Release to drop on floor"
        audioController.playAtEntity(session, carryEntity, AnimalCatalog.PLACE_POP_SOUND_PATH, volume = 0.7f, rate = 1.25f)
    }

    private fun finishShelfHandDrop(session: Session, releasePosInActivity: Vector3) {
        val carried = carriedShelfAnimal ?: return
        carriedShelfAnimal = null
        val nowMs = System.currentTimeMillis()
        val settled = SpatialMath.selectPreReleasePoseSample(
            samples = carried.carrySamples.toList(),
            releaseTimeMs = nowMs,
            lookbackMs = 115L
        )
        carried.carrySamples.clear()
        val settledPos = settled?.position ?: releasePosInActivity
        val settledRot = settled?.rotation
        runCatching {
            carried.entity.getAnimations().forEach { anim -> runCatching { anim.stop() } }
            carried.entity.setEnabled(false)
            carried.entity.parent = null
        }
        shelfAnimalSlots.firstOrNull { it.slotIndex == carried.slotIndex }?.let { slot ->
            slot.entity.setAlpha(1f)
            slot.restockPopStartMs = nowMs
        }
        _activeShelfStatus.value = null
        _highlightedShelfSpeciesId.value = null
        reticleEntity?.setEnabled(false)

        if (Vector3.distance(settledPos, carried.pickupOriginInActivity) < 0.14f) {
            return
        }
        controllerScope.launch {
            val dropBelow = findDropTargetBelow(session, settledPos)
            if (dropBelow != null && kotlin.math.abs(settledPos.y - dropBelow.hitPosInActivity.y) <= 0.22f) {
                val dropHeight = (settledPos.y - dropBelow.hitPosInActivity.y).coerceIn(0f, 0.22f)
                spawnEntityAtHit(
                    session = session,
                    species = carried.species,
                    hit = dropBelow.hit,
                    plane = dropBelow.plane,
                    surfaceLabel = dropBelow.surfaceLabel,
                    dropStartHeightMeters = dropHeight,
                    exactActivityPos = dropBelow.hitPosInActivity,
                    exactActivityRot = settledRot
                )
            } else {
                val headAct = session.scene.perceptionSpace.transformPoseTo(
                    latestHeadPoseInPerception,
                    session.scene.activitySpace
                ).translation
                val floorY = getEstimatedFloorYInActivity(session, headAct)
                val targetPos = if (settledPos.y > floorY + 0.15f && settledPos.y <= floorY + 0.45f) {
                    Vector3(settledPos.x, floorY, settledPos.z)
                } else {
                    settledPos
                }
                val dropH = (settledPos.y - targetPos.y).coerceIn(0f, 0.45f)
                spawnFloatingOrAnchoredEntity(
                    session = session,
                    species = carried.species,
                    poseInActivity = Pose(targetPos, Quaternion.Identity),
                    surfaceLabel = if (targetPos.y <= floorY + 0.05f) "Room Floor" else "Room Surface",
                    dropStartHeightMeters = dropH,
                    exactActivityPos = targetPos,
                    exactActivityRot = settledRot
                )
            }
        }
    }

    private fun handleHandGestureFrame(
        session: Session,
        side: HandSide,
        wasPinching: Boolean,
        nowPinching: Boolean,
        pinchPoint: Vector3,
        palmPoint: Vector3
    ) {
        if (!leftHandState.pinching && !rightHandState.pinching && zoomTargetId == null) {
            suppressSingleHandUntilBothOpen = false
        }

        // 0. If SceneCore ray-drag from shelf is active, yield hand updates to system move
        if (activeShelfMoveSpeciesId != null) {
            leftHandOrbEntity?.setEnabled(false)
            rightHandOrbEntity?.setEnabled(false)
            return
        }

        // 0b. Carrying a shelf animal is stepped at a synchronized 60 Hz in runPerceptionAndBehaviorLoop
        if (carriedShelfAnimal != null) {
            leftHandOrbEntity?.setEnabled(false)
            rightHandOrbEntity?.setEnabled(false)
            return
        }

        // 1. When armed in Placement mode, pinching fingers with either hand confirms placement anywhere
        if (_isPlacingAnimal.value) {
            leftHandOrbEntity?.setEnabled(false)
            rightHandOrbEntity?.setEnabled(false)
            if (!wasPinching && nowPinching && System.currentTimeMillis() - placementArmedAtMs >= 320L) {
                confirmPlacement()
            }
            return
        }

        // 2. Two-hand pinch-zoom is stepped at a synchronized 60 Hz in stepSynchronizedHandScalingAndCarry
        val otherHandState = if (side == HandSide.LEFT) rightHandState else leftHandState
        val bothPinchingNow = leftHandState.tracked && rightHandState.tracked && leftHandState.pinching && rightHandState.pinching
        if (bothPinchingNow || zoomTargetId != null) {
            leftHandOrbEntity?.setEnabled(false)
            rightHandOrbEntity?.setEnabled(false)
            leftHandState.activePettingAnimalId = null
            rightHandState.activePettingAnimalId = null
            return
        }

        val handState = if (side == HandSide.LEFT) leftHandState else rightHandState
        val handOrb = if (side == HandSide.LEFT) leftHandOrbEntity else rightHandOrbEntity

        // 3. Single-hand interactions (guarded against accidental post-zoom triggers)
        if (suppressSingleHandUntilBothOpen) {
            handOrb?.setEnabled(false)
            return
        }

        // 3a. Direct hand reach & grab off the 3D display shelves (single-hand pinch, full 3D body OBB)
        if (shelfAnchorEntity != null && shelfAnimalSlots.isNotEmpty() && side !in sculptHands) {
            val probePoints = handState.touchPoints.ifEmpty { listOf(pinchPoint, palmPoint) }
            val closestMatch = shelfAnimalSlots
                .filter { !it.isBeingDragged }
                .mapNotNull { slot ->
                    val shelfScaleMult = (slot.currentShelfScale / slot.species.defaultScale).coerceIn(0.2f, 5.0f)
                    val touch = SpatialMath.evaluateHandTouchOnAnimal(
                        handPointsInActivity = probePoints,
                        animalPoseInActivity = slot.lastEntityPoseInActivity,
                        boundsCenterLocal = slot.species.touchBoundsCenterMeters,
                        boundsHalfExtentsLocal = slot.species.touchBoundsHalfExtentsMeters,
                        scaleMultiplier = shelfScaleMult,
                        touchPaddingMeters = 0.055f
                    ) ?: return@mapNotNull null
                    val centerDist = Vector3.distance(pinchPoint, slot.lastWorldPosInActivity)
                    Triple(slot, touch, centerDist)
                }
                .minWithOrNull(
                    compareBy<Triple<ShelfAnimalSlot, SpatialMath.HandTouchResult, Float>> { it.second.minDistanceMeters }
                        .thenBy { it.third }
                )

            if (closestMatch != null) {
                val (slot, touchResult, centerDist) = closestMatch
                if (!wasPinching && nowPinching && !otherHandState.pinching &&
                    (touchResult.minDistanceMeters <= 0.045f || centerDist <= 0.16f)
                ) {
                    handOrb?.setEnabled(false)
                    beginShelfHandPickup(session, side, slot, pinchPoint)
                    return
                }
                if (!nowPinching && (touchResult.minDistanceMeters <= 0.03f || centerDist <= 0.14f)) {
                    _highlightedShelfSpeciesId.value = slot.species.id
                    _activeShelfStatus.value = "Pinch to pick up ${slot.species.emojiBadge} ${slot.species.name}"
                    handOrb?.let { orb ->
                        val headInActivity = session.scene.perceptionSpace.transformPoseTo(
                            latestHeadPoseInPerception,
                            session.scene.activitySpace
                        ).translation
                        orb.setPose(Pose(pinchPoint, SpatialMath.computeUprightYawRotation(pinchPoint, headInActivity)))
                        orb.setScale(0.95f)
                        orb.setAlpha(0.75f)
                        orb.setEnabled(true)
                    }
                    return
                }
            }

            if (_highlightedShelfSpeciesId.value != null &&
                activeShelfMoveSpeciesId == null &&
                carriedShelfAnimal == null &&
                (hoveredShelfSpeciesIdByPointer == null || System.currentTimeMillis() > hoveredShelfUntilMs)
            ) {
                val otherHandNearShelf = otherHandState.let { other ->
                    val otherProbes = other.touchPoints.ifEmpty { listOf(other.pinchPoint, other.palmPoint) }
                    other.tracked && shelfAnimalSlots.any { slot ->
                        if (slot.isBeingDragged) return@any false
                        val shelfScaleMult = (slot.currentShelfScale / slot.species.defaultScale).coerceIn(0.2f, 5.0f)
                        val otherTouch = SpatialMath.evaluateHandTouchOnAnimal(
                            handPointsInActivity = otherProbes,
                            animalPoseInActivity = slot.lastEntityPoseInActivity,
                            boundsCenterLocal = slot.species.touchBoundsCenterMeters,
                            boundsHalfExtentsLocal = slot.species.touchBoundsHalfExtentsMeters,
                            scaleMultiplier = shelfScaleMult,
                            touchPaddingMeters = 0.055f
                        )
                        (otherTouch != null && otherTouch.minDistanceMeters <= 0.03f) ||
                            Vector3.distance(other.pinchPoint, slot.lastWorldPosInActivity) <= 0.14f
                    }
                }
                if (!otherHandNearShelf) {
                    _highlightedShelfSpeciesId.value = null
                    _activeShelfStatus.value = null
                }
            }
        }

        // 3b. Discrete 1-hand grab start (HAND_SCULPT only) & open-hand petting (continuous sculpt stepping runs at 60 Hz)
        when (_interactionMode.value) {
            InteractionMode.HAND_SCULPT -> {
                when {
                    nowPinching && !wasPinching && !otherHandState.pinching -> {
                        handOrb?.setEnabled(false)
                        beginSculptGrab(side, pinchPoint)
                    }
                    nowPinching && side in sculptHands -> {
                        handOrb?.setEnabled(false)
                    }
                    !nowPinching && side !in sculptHands && sculptHands.isEmpty() -> {
                        evaluateHandPetting(session, side, handState)
                    }
                }
            }

            InteractionMode.AIM_AND_PLACE, InteractionMode.INTERACT_AND_PET -> {
                if (!nowPinching && sculptHands.isEmpty()) {
                    evaluateHandPetting(session, side, handState)
                } else {
                    handOrb?.setEnabled(false)
                }
            }
        }
    }

    private fun evaluateHandPetting(session: Session, side: HandSide, handState: HandTrackerState) {
        val handOrb = if (side == HandSide.LEFT) leftHandOrbEntity else rightHandOrbEntity
        val touchPoints = handState.touchPoints
        if (touchPoints.isEmpty()) {
            handOrb?.setEnabled(false)
            handState.activePettingAnimalId = null
            handState.lastPetContactPoint = null
            handState.strokeDistanceAccumMeters = 0f
            return
        }

        val nowMs = System.currentTimeMillis()
        val uiMap = _placedAnimals.value.associateBy { it.instanceId }

        var closestNode: PlacedAnimalRuntimeNode? = null
        var closestResult: SpatialMath.HandTouchResult? = null
        var closestDist = Float.POSITIVE_INFINITY

        for (node in runtimeNodes.values) {
            if (node.isDisposed || node.isBeingSystemMoved) continue
            val uiModel = uiMap[node.instanceId] ?: continue
            val result = SpatialMath.evaluateHandTouchOnAnimal(
                handPointsInActivity = touchPoints,
                animalPoseInActivity = node.entity.poseInActivitySpace,
                boundsCenterLocal = node.species.touchBoundsCenterMeters,
                boundsHalfExtentsLocal = node.species.touchBoundsHalfExtentsMeters,
                scaleMultiplier = uiModel.scaleMultiplier
            ) ?: continue
            if (result.minDistanceMeters < closestDist) {
                closestDist = result.minDistanceMeters
                closestNode = node
                closestResult = result
            }
        }

        if (closestNode == null || closestResult == null) {
            handOrb?.setEnabled(false)
            handState.activePettingAnimalId = null
            handState.lastPetContactPoint = null
            handState.strokeDistanceAccumMeters = 0f
            return
        }

        // Show subtle virtual hand touch orb when approaching/touching an animal
        handOrb?.let { orb ->
            if (closestDist <= 0.38f) {
                val headInActivity = session.scene.perceptionSpace.transformPoseTo(
                    latestHeadPoseInPerception,
                    session.scene.activitySpace
                ).translation
                val orbRot = SpatialMath.computeUprightYawRotation(
                    closestResult.closestHandPoint,
                    headInActivity
                )
                orb.setPose(Pose(closestResult.closestHandPoint, orbRot))
                orb.setScale(if (closestResult.isTouching) 1.35f else 0.85f)
                orb.setAlpha(if (closestResult.isTouching) 0.92f else 0.45f)
                orb.setEnabled(true)
            } else {
                orb.setEnabled(false)
            }
        }

        // Animal turns curiously toward approaching hand
        if (closestDist <= 0.24f) {
            closestNode.handAttentionTargetInActivity = closestResult.closestHandPoint
            closestNode.handAttentionUntilMs = nowMs + 450L
        }

        if (closestResult.isTouching) {
            if (handState.activePettingAnimalId != closestNode.instanceId) {
                if (nowMs - handState.lastTouchTriggerMs >= 350L) {
                    handState.activePettingAnimalId = closestNode.instanceId
                    handState.lastPetContactPoint = closestResult.closestHandPoint
                    handState.strokeDistanceAccumMeters = 0f
                    handState.lastTouchTriggerMs = nowMs
                    onAnimalHandPetted(
                        session = session,
                        node = closestNode,
                        contactPointInActivity = closestResult.closestHandPoint,
                        isHeadRegion = closestResult.isHeadRegion,
                        isStrokeContinuation = false
                    )
                }
            } else {
                val prev = handState.lastPetContactPoint
                if (prev != null) {
                    handState.strokeDistanceAccumMeters += Vector3.distance(prev, closestResult.closestHandPoint)
                }
                handState.lastPetContactPoint = closestResult.closestHandPoint
                if (handState.strokeDistanceAccumMeters >= 0.07f && nowMs - handState.lastTouchTriggerMs >= 380L) {
                    handState.strokeDistanceAccumMeters = 0f
                    handState.lastTouchTriggerMs = nowMs
                    onAnimalHandPetted(
                        session = session,
                        node = closestNode,
                        contactPointInActivity = closestResult.closestHandPoint,
                        isHeadRegion = closestResult.isHeadRegion,
                        isStrokeContinuation = true
                    )
                }
            }
        } else {
            handState.activePettingAnimalId = null
            handState.lastPetContactPoint = null
            handState.strokeDistanceAccumMeters = 0f
        }
    }

    private fun handleDirectHoverPetting(
        session: Session,
        instanceId: String,
        hitPositionInActivity: Vector3
    ) {
        val node = runtimeNodes[instanceId] ?: return
        if (node.isDisposed || node.isBeingSystemMoved) return
        val nowMs = System.currentTimeMillis()
        val prev = node.hoverPetContactPoint
        val delta = if (prev != null) Vector3.distance(prev, hitPositionInActivity) else Float.POSITIVE_INFINITY
        node.hoverPetContactPoint = hitPositionInActivity

        val ui = _placedAnimals.value.firstOrNull { it.instanceId == instanceId } ?: return
        val invRot = node.entity.poseInActivitySpace.rotation.inverse
        val localY = (invRot * (hitPositionInActivity - node.entity.poseInActivitySpace.translation)).y
        val isHeadRegion = localY >= node.species.touchBoundsCenterMeters.y * ui.scaleMultiplier +
            node.species.touchBoundsHalfExtentsMeters.y * ui.scaleMultiplier * 0.15f

        val isContinuation = nowMs - node.lastPetTimeMs < 1400L
        if (!isContinuation && nowMs - node.lastPetTimeMs >= 380L) {
            node.hoverStrokeAccumMeters = 0f
            onAnimalHandPetted(session, node, hitPositionInActivity, isHeadRegion, isStrokeContinuation = false)
        } else if (isContinuation && delta.isFinite()) {
            node.hoverStrokeAccumMeters += delta
            if (node.hoverStrokeAccumMeters >= 0.07f && nowMs - node.lastPetTimeMs >= 380L) {
                node.hoverStrokeAccumMeters = 0f
                onAnimalHandPetted(session, node, hitPositionInActivity, isHeadRegion, isStrokeContinuation = true)
            }
        }
    }

    private fun onAnimalHandPetted(
        session: Session,
        node: PlacedAnimalRuntimeNode,
        contactPointInActivity: Vector3,
        isHeadRegion: Boolean,
        isStrokeContinuation: Boolean
    ) {
        if (node.isDisposed) return
        val nowMs = System.currentTimeMillis()
        val wasReacting = nowMs < node.petReactionEndMs
        _selectedAnimalId.value = node.instanceId

        node.lastPetTimeMs = nowMs
        node.petReactionStartMs = nowMs
        node.petReactionEndMs = nowMs + 950L
        node.handAttentionTargetInActivity = contactPointInActivity
        node.handAttentionUntilMs = nowMs + 1400L

        if (!isStrokeContinuation || !wasReacting) {
            playMatchingAnimation(node.entity, node.species.activeAnimationCandidates, loop = false)
            node.needsIdleResumeAfterPet = true
        }

        if (!isStrokeContinuation && nowMs - node.lastPetSoundMs >= 1350L) {
            node.lastPetSoundMs = nowMs
            audioController.playAtEntity(session, node.entity, node.species.soundAssetPath, volume = 0.95f)
        } else if (nowMs - node.lastPetChimeMs >= 420L) {
            node.lastPetChimeMs = nowMs
            audioController.playAtEntity(session, node.entity, AnimalCatalog.PET_CHIME_SOUND_PATH, volume = 0.65f)
        }

        spawnPetHeartEffect(contactPointInActivity + Vector3(0f, 0.06f, 0f), nowMs)

        val bondDelta = if (isStrokeContinuation) 5 else 10
        val note = if (isHeadRegion) "Loves head pats! ❤️" else "Happy petting! ❤️"
        var hudBadge: String? = null
        _placedAnimals.update { list ->
            list.map {
                if (it.instanceId == node.instanceId) {
                    val newBond = (it.happinessPercent + bondDelta).coerceAtMost(100)
                    hudBadge = "❤️ Petting ${it.species.emojiBadge} ${it.nickname} • Bond $newBond%"
                    it.copy(
                        happinessPercent = newBond,
                        interactionCount = it.interactionCount + 1,
                        lastStatusNote = note
                    )
                } else {
                    it
                }
            }
        }
        if (hudBadge != null) {
            _activePetStatus.value = hudBadge
            activePetStatusUntilMs = nowMs + 1600L
        }
    }

    private fun spawnPetHeartEffect(startPosInActivity: Vector3, nowMs: Long) {
        if (petHeartEffects.isEmpty()) return
        val slot = petHeartEffects.firstOrNull { !it.active }
            ?: petHeartEffects.minByOrNull { it.startMs }
            ?: return
        slot.active = true
        slot.startMs = nowMs
        slot.startPos = startPosInActivity
        slot.entity.setPose(Pose(startPosInActivity, Quaternion.Identity))
        slot.entity.setScale(0.7f)
        slot.entity.setAlpha(0.95f)
        slot.entity.setEnabled(true)
        slot.entity.getAnimations().firstOrNull()?.start(GltfAnimationStartOptions(shouldLoop = true))
    }

    private fun beginSculptGrab(side: HandSide, pinchPoint: Vector3) {
        val currentTarget = sculptTargetId?.let { runtimeNodes[it] }
        if (currentTarget == null || sculptHands.isEmpty()) {
            // Close-up 1-hand grab requires pinching directly on/near an animal's 3D body OBB
            val probe = listOf(pinchPoint)
            val candidate = runtimeNodes.values
                .filter { !it.isDisposed && !it.isBeingSystemMoved }
                .mapNotNull { node ->
                    val touch = SpatialMath.evaluateHandTouchOnAnimal(
                        handPointsInActivity = probe,
                        animalPoseInActivity = node.entity.poseInActivitySpace,
                        boundsCenterLocal = node.species.touchBoundsCenterMeters,
                        boundsHalfExtentsLocal = node.species.touchBoundsHalfExtentsMeters,
                        scaleMultiplier = node.currentScaleMultiplier,
                        touchPaddingMeters = 0.045f
                    ) ?: return@mapNotNull null
                    node to touch.minDistanceMeters
                }
                .minByOrNull { it.second }
                ?: return
            if (candidate.second > 0.035f) return
            val node = candidate.first
            sculptTargetId = node.instanceId
            sculptSamples.clear()
            _selectedAnimalId.value = node.instanceId
            sculptHands.add(side)
            sculptFirstHandGrabbedAtMs = System.currentTimeMillis()
            rebaselineSculpt(node)
        } else {
            val dist = Vector3.distance(pinchPoint, currentTarget.entity.poseInActivitySpace.translation)
            if (dist <= 0.65f) {
                sculptHands.add(side)
                rebaselineSculpt(currentTarget)
            }
        }
    }

    private fun onSculptHandRelease(session: Session, side: HandSide) {
        if (!sculptHands.remove(side)) return
        val node = sculptTargetId?.let { runtimeNodes[it] }
        if (sculptHands.isNotEmpty() && node != null && !node.isDisposed) {
            rebaselineSculpt(node)
            return
        }
        val nowMs = System.currentTimeMillis()
        val finalScale = sculptSmoothedScaleMultiplier
        val targetId = sculptTargetId
        val settled = SpatialMath.selectPreReleasePoseSample(
            samples = sculptSamples.toList(),
            releaseTimeMs = nowMs,
            lookbackMs = 115L
        )
        sculptSamples.clear()
        sculptTargetId = null
        if (node != null && !node.isDisposed && targetId != null) {
            node.currentScaleMultiplier = finalScale
            val parentSpace: ScenePose = node.anchorSpace ?: session.scene.activitySpace
            val releaseBaseInActivity = settled?.position ?: parentSpace.transformPositionTo(
                node.localOffset,
                session.scene.activitySpace
            )
            val releaseRot = settled?.rotation ?: node.localRotation
            val dropBelow = findDropTargetBelow(session, releaseBaseInActivity)
            if (dropBelow != null && kotlin.math.abs(releaseBaseInActivity.y - dropBelow.hitPosInActivity.y) <= 0.22f) {
                val hitPoseAct = session.scene.perceptionSpace.transformPoseTo(
                    dropBelow.hit.hitPose,
                    session.scene.activitySpace
                )
                val surfHit = SurfaceRayHit(dropBelow.hit, dropBelow.plane, dropBelow.surfaceLabel, hitPoseAct)
                val dropH = (releaseBaseInActivity.y - dropBelow.hitPosInActivity.y).coerceIn(0f, 0.22f)
                relocateAnimalNodeToSurfaceOrPose(
                    session = session,
                    node = node,
                    surfaceHit = surfHit,
                    fallbackActivityPos = dropBelow.hitPosInActivity,
                    dropStartHeightMeters = dropH,
                    exactActivityPos = dropBelow.hitPosInActivity,
                    exactActivityRot = releaseRot
                )
            } else {
                relocateAnimalNodeToSurfaceOrPose(
                    session = session,
                    node = node,
                    surfaceHit = null,
                    fallbackActivityPos = releaseBaseInActivity,
                    dropStartHeightMeters = 0f,
                    exactActivityPos = releaseBaseInActivity,
                    exactActivityRot = releaseRot
                )
            }
            syncPlacedAnimalScaleUi(targetId, finalScale, "Moved by hand")
        }
    }

    private fun rebaselineSculpt(node: PlacedAnimalRuntimeNode) {
        sculptBaseScaleMultiplier = node.currentScaleMultiplier
        sculptSmoothedScaleMultiplier = node.currentScaleMultiplier
        sculptBaseHandDist = if (sculptHands.size == 2) {
            Vector3.distance(leftHandState.pinchPoint, rightHandState.pinchPoint)
        } else {
            0f
        }
        sculptBaseRotation = node.localRotation
        sculptBaseHandVec = if (sculptHands.size == 2) {
            rightHandState.pinchPoint - leftHandState.pinchPoint
        } else {
            Vector3.Zero
        }
        val anchorPoint = currentSculptAnchorPoint()
        sculptSmoothedAnchorPos = anchorPoint
        val groundYOffset = -node.species.modelBaseCenterRaw.y * node.species.defaultScale * node.currentScaleMultiplier
        val currentBaseInActivity = node.entity.poseInActivitySpace.translation - Vector3(0f, groundYOffset, 0f)
        sculptOffsetInActivity = currentBaseInActivity - anchorPoint
    }

    private fun currentSculptAnchorPoint(): Vector3 {
        return if (sculptHands.size >= 2) {
            Vector3.lerp(leftHandState.pinchPoint, rightHandState.pinchPoint, 0.5f)
        } else {
            val active = sculptHands.firstOrNull() ?: HandSide.RIGHT
            if (active == HandSide.LEFT) leftHandState.pinchPoint else rightHandState.pinchPoint
        }
    }

    private fun syncPlacedAnimalScaleUi(targetId: String, scaleMult: Float, statusNote: String) {
        _placedAnimals.update { list ->
            list.map {
                if (it.instanceId == targetId) {
                    it.copy(scaleMultiplier = scaleMult, lastStatusNote = statusNote)
                } else {
                    it
                }
            }
        }
    }

    private fun finalizeActiveZoom(nowMs: Long) {
        val finishedId = zoomTargetId ?: return
        val finalScale = zoomCurrentSmoothedScale
        zoomTargetId = null
        zoomNeedsRebaselineOnResume = false
        bothPinchingSinceMs = 0L
        _activeZoomStatus.value = null
        suppressSingleHandUntilBothOpen = true
        runtimeNodes[finishedId]?.let { node ->
            if (!node.isDisposed) {
                node.currentScaleMultiplier = finalScale
                node.entity.setScale(node.species.defaultScale * finalScale)
            }
        }
        syncPlacedAnimalScaleUi(finishedId, finalScale, "Pinch-zoomed to ${"%.2f".format(finalScale)}x")
    }

    private fun stepSynchronizedHandScalingAndCarry(session: Session, nowMs: Long, deltaSec: Float) {
        // A. Direct hand-carry from shelf (release immediately when hand opens; grace only on tracking loss)
        val carried = carriedShelfAnimal
        if (carried != null) {
            val hState = if (carried.side == HandSide.LEFT) leftHandState else rightHandState
            val stillHolding = if (hState.tracked) {
                hState.pinching
            } else {
                (nowMs - hState.lastTrackedAtMs <= 160L) && (nowMs - hState.lastPinchingAtMs <= 160L)
            }
            if (stillHolding) {
                carried.pinchLostSinceMs = 0L
                val lerpAlpha = (deltaSec * 22f).coerceIn(0.25f, 1f)
                carried.currentCarryPosInActivity = Vector3.lerp(
                    carried.currentCarryPosInActivity,
                    hState.pinchPoint,
                    lerpAlpha
                )
                val headInActivity = session.scene.perceptionSpace.transformPoseTo(
                    latestHeadPoseInPerception,
                    session.scene.activitySpace
                ).translation
                val rot = SpatialMath.computeUprightYawRotation(
                    carried.currentCarryPosInActivity,
                    headInActivity,
                    carried.species.modelForwardYawOffsetDeg
                )
                carried.carrySamples.addLast(
                    SpatialMath.TimedPoseSample(
                        timestampMs = nowMs,
                        position = carried.currentCarryPosInActivity,
                        rotation = rot,
                        payload = Unit
                    )
                )
                while (carried.carrySamples.isNotEmpty() && nowMs - carried.carrySamples.first().timestampMs > 600L) {
                    carried.carrySamples.removeFirst()
                }
                val distFromShelf = Vector3.distance(carried.currentCarryPosInActivity, carried.pickupOriginInActivity)
                val scale = SpatialMath.computeShelfCarryScale(
                    shelfScale = carried.startCarryScale,
                    fullRoomScale = carried.species.defaultScale,
                    distanceFromShelfMeters = distFromShelf
                )
                val groundYOffset = -carried.species.modelBaseCenterRaw.y * scale
                carried.entity.setPose(
                    Pose(
                        Vector3(
                            carried.currentCarryPosInActivity.x,
                            carried.currentCarryPosInActivity.y + groundYOffset,
                            carried.currentCarryPosInActivity.z
                        ),
                        rot
                    )
                )
                carried.entity.setScale(scale)
            } else {
                finishShelfHandDrop(session, carried.currentCarryPosInActivity)
            }
            return
        }

        if (_isPlacingAnimal.value || activeShelfMoveSpeciesId != null) {
            bothPinchingSinceMs = 0L
            return
        }

        // B. Strict two-hand thumb+forefinger pinch-zoom (120ms dual hold + forward workspace + immediate release)
        val bothFreshlyTracked = leftHandState.tracked &&
            rightHandState.tracked &&
            (nowMs - leftHandState.lastTrackedAtMs <= 90L) &&
            (nowMs - rightHandState.lastTrackedAtMs <= 90L)
        val eitherTrackedOpen = (leftHandState.tracked && !leftHandState.pinching) ||
            (rightHandState.tracked && !rightHandState.pinching)
        val bothActivelyPinching = bothFreshlyTracked &&
            leftHandState.pinching &&
            rightHandState.pinching

        if (eitherTrackedOpen) {
            bothPinchingSinceMs = 0L
            if (zoomTargetId != null) {
                finalizeActiveZoom(nowMs)
                return
            }
        } else if (bothActivelyPinching) {
            zoomLastActiveBothPinchMs = nowMs
            val currentDist = Vector3.distance(leftHandState.pinchPoint, rightHandState.pinchPoint)
            if (zoomTargetId == null) {
                val headInActivity = session.scene.perceptionSpace.transformPoseTo(
                    latestHeadPoseInPerception,
                    session.scene.activitySpace
                )
                val headForward = (headInActivity.rotation * Vector3(0f, 0f, -1f)).toNormalized()
                val leftInFront = SpatialMath.isHandInForwardWorkspace(
                    handPosInActivity = leftHandState.pinchPoint,
                    headPosInActivity = headInActivity.translation,
                    headForwardInActivity = headForward
                )
                val rightInFront = SpatialMath.isHandInForwardWorkspace(
                    handPosInActivity = rightHandState.pinchPoint,
                    headPosInActivity = headInActivity.translation,
                    headForwardInActivity = headForward
                )
                if (!leftInFront || !rightInFront || currentDist !in 0.05f..1.15f) {
                    bothPinchingSinceMs = 0L
                    return
                }
                if (bothPinchingSinceMs == 0L) {
                    bothPinchingSinceMs = nowMs
                }
                if (nowMs - bothPinchingSinceMs < 120L) {
                    return
                }
                if (sculptTargetId != null && nowMs - sculptFirstHandGrabbedAtMs < 220L) {
                    sculptHands.clear()
                    sculptSamples.clear()
                    sculptTargetId = null
                }
                val candidates = runtimeNodes.values
                    .filter { !it.isDisposed }
                    .map { SpatialMath.AnimalCandidatePose(it.instanceId, it.entity.poseInActivitySpace.translation) }
                if (candidates.isNotEmpty()) {
                    val handsMid = Vector3.lerp(leftHandState.pinchPoint, rightHandState.pinchPoint, 0.5f)
                    val chosenId = SpatialMath.selectTargetForTwoHandZoom(
                        candidates = candidates,
                        handsMidpoint = handsMid,
                        headPos = headInActivity.translation,
                        headForward = headForward,
                        selectedAnimalId = _selectedAnimalId.value
                    )
                    val node = chosenId?.let { runtimeNodes[it] }
                    val ui = chosenId?.let { id -> _placedAnimals.value.firstOrNull { it.instanceId == id } }
                    if (chosenId != null && node != null && !node.isDisposed && ui != null) {
                        zoomTargetId = chosenId
                        _selectedAnimalId.value = chosenId
                        zoomBaseHandDist = currentDist.coerceAtLeast(0.05f)
                        zoomBaseScaleMultiplier = node.currentScaleMultiplier
                        zoomCurrentSmoothedScale = node.currentScaleMultiplier
                        zoomNeedsRebaselineOnResume = false
                        suppressSingleHandUntilBothOpen = true
                        _activeZoomStatus.value = "Pinch-Zoom: ${ui.species.emojiBadge} ${ui.nickname} • ${"%.2f".format(node.currentScaleMultiplier)}x"
                        lastScaleUiSyncMs = nowMs
                    }
                }
            } else {
                val targetId = zoomTargetId!!
                val node = runtimeNodes[targetId]
                if (node == null || node.isDisposed) {
                    zoomTargetId = null
                    zoomNeedsRebaselineOnResume = false
                    bothPinchingSinceMs = 0L
                    _activeZoomStatus.value = null
                } else if (zoomNeedsRebaselineOnResume) {
                    zoomBaseHandDist = currentDist.coerceAtLeast(0.05f)
                    zoomBaseScaleMultiplier = zoomCurrentSmoothedScale
                    zoomNeedsRebaselineOnResume = false
                } else {
                    val rawTargetScale = SpatialMath.computeTwoHandScale(
                        baseScale = zoomBaseScaleMultiplier,
                        baseHandDistance = zoomBaseHandDist,
                        currentHandDistance = currentDist,
                        minScale = node.species.minScaleMultiplier,
                        maxScale = node.species.maxScaleMultiplier,
                        spanPaddingMeters = 0.08f
                    )
                    val smoothed = SpatialMath.filterScaleAdaptive(
                        currentSmoothedScale = zoomCurrentSmoothedScale,
                        targetScale = rawTargetScale,
                        deltaSec = deltaSec,
                        deadbandRatio = 0.007f,
                        minCutoffHz = 1.4f,
                        beta = 3.2f
                    )
                    zoomCurrentSmoothedScale = smoothed
                    node.currentScaleMultiplier = smoothed
                    node.entity.setScale(node.species.defaultScale * smoothed)
                    if (nowMs - lastScaleUiSyncMs >= 90L) {
                        lastScaleUiSyncMs = nowMs
                        var updatedLabel: String? = null
                        _placedAnimals.update { list ->
                            list.map {
                                if (it.instanceId == targetId) {
                                    updatedLabel = "Pinch-Zoom: ${it.species.emojiBadge} ${it.nickname} • ${"%.2f".format(smoothed)}x"
                                    it.copy(
                                        scaleMultiplier = smoothed,
                                        lastStatusNote = "Pinch-zoomed to ${"%.2f".format(smoothed)}x"
                                    )
                                } else {
                                    it
                                }
                            }
                        }
                        if (updatedLabel != null) {
                            _activeZoomStatus.value = updatedLabel
                        }
                    }
                }
            }
            return
        } else if (zoomTargetId != null &&
            (nowMs - zoomLastActiveBothPinchMs <= 90L) &&
            (!leftHandState.tracked || !rightHandState.tracked)
        ) {
            zoomNeedsRebaselineOnResume = true
            return
        } else if (zoomTargetId != null) {
            finalizeActiveZoom(nowMs)
            return
        } else {
            bothPinchingSinceMs = 0L
        }

        // C. Synchronized 60 Hz 1-hand / 2-hand sculpt grab (HAND_SCULPT mode only)
        val sId = sculptTargetId ?: return
        val releasedHands = sculptHands.filter { hSide ->
            val h = if (hSide == HandSide.LEFT) leftHandState else rightHandState
            if (h.tracked) !h.pinching else (nowMs - h.lastTrackedAtMs > 160L)
        }
        for (hSide in releasedHands) {
            onSculptHandRelease(session, hSide)
        }
        if (sculptHands.isEmpty() || sculptTargetId == null) return

        val node = runtimeNodes[sId]
        if (node == null || node.isDisposed) {
            sculptHands.clear()
            sculptSamples.clear()
            sculptTargetId = null
            return
        }

        val canTwoHandScale = sculptHands.size == 2 && bothActivelyPinching && sculptBaseHandDist > 0.03f
        if (canTwoHandScale) {
            val currentDist = Vector3.distance(leftHandState.pinchPoint, rightHandState.pinchPoint)
            val targetScaleMult = SpatialMath.computeTwoHandScale(
                baseScale = sculptBaseScaleMultiplier,
                baseHandDistance = sculptBaseHandDist,
                currentHandDistance = currentDist,
                minScale = node.species.minScaleMultiplier,
                maxScale = node.species.maxScaleMultiplier,
                spanPaddingMeters = 0.08f
            )
            sculptSmoothedScaleMultiplier = SpatialMath.filterScaleAdaptive(
                currentSmoothedScale = sculptSmoothedScaleMultiplier,
                targetScale = targetScaleMult,
                deltaSec = deltaSec,
                deadbandRatio = 0.007f,
                minCutoffHz = 1.4f,
                beta = 3.2f
            )
            val currentVec = rightHandState.pinchPoint - leftHandState.pinchPoint
            val yawDelta = SpatialMath.computeTwoHandYawDeltaDegrees(sculptBaseHandVec, currentVec)
            val desiredRot = Quaternion.fromAxisAngle(Vector3.Up, yawDelta) * sculptBaseRotation
            node.localRotation = Quaternion.slerp(node.localRotation, desiredRot, (deltaSec * 14f).coerceIn(0.15f, 1f))
        }

        val scaleMult = if (canTwoHandScale) sculptSmoothedScaleMultiplier else node.currentScaleMultiplier
        val scaleFactor = if (sculptBaseScaleMultiplier > 0f) scaleMult / sculptBaseScaleMultiplier else 1f
        sculptSmoothedAnchorPos = SpatialMath.filterPositionOneEuro(
            previousFiltered = sculptSmoothedAnchorPos,
            rawPosition = currentSculptAnchorPoint(),
            deltaSec = deltaSec
        )
        val targetBaseActivityPos = sculptSmoothedAnchorPos + (sculptOffsetInActivity * scaleFactor)
        sculptSamples.addLast(
            SpatialMath.TimedPoseSample(
                timestampMs = nowMs,
                position = targetBaseActivityPos,
                rotation = node.localRotation,
                payload = Unit
            )
        )
        while (sculptSamples.isNotEmpty() && nowMs - sculptSamples.first().timestampMs > 600L) {
            sculptSamples.removeFirst()
        }

        val parentPose: ScenePose = node.anchorSpace ?: session.scene.activitySpace
        val targetLocalBasePos = session.scene.activitySpace
            .transformPoseTo(Pose(targetBaseActivityPos, Quaternion.Identity), parentPose)
            .translation

        node.localOffset = targetLocalBasePos
        val groundYOffset = -node.species.modelBaseCenterRaw.y * node.species.defaultScale * scaleMult
        node.entity.setPose(
            Pose(
                Vector3(targetLocalBasePos.x, targetLocalBasePos.y + groundYOffset, targetLocalBasePos.z),
                node.localRotation
            )
        )
        if (canTwoHandScale) {
            node.currentScaleMultiplier = scaleMult
            node.entity.setScale(node.species.defaultScale * scaleMult)
        }

        if (nowMs - lastScaleUiSyncMs >= 90L) {
            lastScaleUiSyncMs = nowMs
            syncPlacedAnimalScaleUi(
                sId,
                scaleMult,
                if (canTwoHandScale) "2-hand scaling & rotating" else "Moved by hand"
            )
        }
    }

    private suspend fun runPerceptionAndBehaviorLoop(session: Session) {
        var lastTickMs = System.currentTimeMillis()
        while (controllerScope.isActive) {
            val nowMs = System.currentTimeMillis()
            val deltaSec = ((nowMs - lastTickMs).coerceIn(1L, 100L)) / 1000f
            lastTickMs = nowMs

            // 1. Update live head pose & surface raycast reticle (or floor drop reticle during shelf carry)
            updateHeadPoseAndReticle(session)

            // 2. Sync 3D display shelf rack & lined-up animated animal figurines
            updateAnimalShelfEntities(session, nowMs, deltaSec)

            // 3. Synchronized 60 Hz hand carry, two-hand pinch-zoom, and sculpt grab
            stepSynchronizedHandScalingAndCarry(session, nowMs, deltaSec)

            // 4. Step per-animal animations (roaming, look-at-user, petting, drop bounce, trick hop)
            stepAnimalBehaviors(session, nowMs, deltaSec)

            delay(16L)
        }
    }

    private fun findAncestorPanelEntity(anchor: Entity): PanelEntity? {
        var cur: Entity? = anchor
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur is PanelEntity) return cur
            cur = cur.parent
            depth++
        }
        return null
    }

    private fun updateAnimalShelfEntities(session: Session, nowMs: Long, deltaSec: Float) {
        val anchor = shelfAnchorEntity
        val showShelf = anchor != null && !_isPlacingAnimal.value && _isSpatial3dReady.value && !_isCompactHud.value
        if (!showShelf) {
            shelfRackEntity?.setEnabled(false)
            shelfAnimalSlots.forEach { slot ->
                if (!slot.isBeingDragged) {
                    slot.entity.setEnabled(false)
                }
            }
            return
        }

        val panelEntity = runCatching { findAncestorPanelEntity(anchor!!) }.getOrNull()
        val refEntity: Entity = panelEntity ?: anchor!!
        val panelPose = runCatching { refEntity.poseInActivitySpace }.getOrNull() ?: return
        val panelScale = runCatching { refEntity.getScale(Space.ACTIVITY) }.getOrDefault(1f).coerceIn(0.25f, 4.0f)
        val panelW = (runCatching { panelEntity?.size?.width }.getOrNull() ?: shelfWidthMeters) * panelScale
        val panelH = (runCatching { panelEntity?.size?.height }.getOrNull() ?: shelfHeightMeters) * panelScale

        val (rackPose, rackWidth) = SpatialMath.computeShelfRackPoseBesidePanel(
            panelPoseInActivity = panelPose,
            panelWidthWorldMeters = panelW,
            panelHeightWorldMeters = panelH,
            panelActivityScale = panelScale
        )
        currentRackWidthMeters = rackWidth
        currentRackPoseInActivity = rackPose

        shelfRackEntity?.let { rack ->
            rack.setPose(rackPose)
            rack.setScale(rackWidth)
            rack.setEnabled(true)
        }

        val pointerHoveredId = hoveredShelfSpeciesIdByPointer
        if (pointerHoveredId != null && nowMs > hoveredShelfUntilMs && activeShelfMoveSpeciesId == null && carriedShelfAnimal == null) {
            hoveredShelfSpeciesIdByPointer = null
            if (_highlightedShelfSpeciesId.value == pointerHoveredId) {
                _highlightedShelfSpeciesId.value = null
                _activeShelfStatus.value = null
            }
        }

        val highlightedId = _highlightedShelfSpeciesId.value
        for (slot in shelfAnimalSlots) {
            // Skip overwriting pose while dragging or during the brief press window before onMoveStart
            if (slot.isBeingDragged || nowMs < slot.pointerPressedUntilMs) continue
            val isHighlighted = highlightedId == slot.species.id

            val popElapsedMs = nowMs - slot.restockPopStartMs
            val popScale = if (slot.restockPopStartMs > 0L && popElapsedMs in 0L..280L) {
                val t = popElapsedMs.toFloat() / 280f
                val smooth = t * t * (3f - 2f * t)
                0.15f + 0.85f * smooth
            } else {
                1f
            }
            // Scale outward from the grounded coaster instead of lifting vertically to prevent hover oscillation
            val hoverScale = if (isHighlighted) 1.08f else 1f
            val localSlot = SpatialMath.computeShelfSlotLocalPose(
                slotIndex = slot.slotIndex,
                rackWidthMeters = rackWidth,
                shelfUnitScale = slot.species.shelfUnitScale,
                modelForwardYawOffsetDeg = slot.species.modelForwardYawOffsetDeg,
                shelfDisplayYawOffsetDeg = slot.species.shelfDisplayYawOffsetDeg,
                modelBaseCenterRaw = slot.species.modelBaseCenterRaw,
                extraScaleMultiplier = popScale * hoverScale,
                hoverLiftMeters = 0f
            )

            val worldPos = rackPose.translation + (rackPose.rotation * localSlot.entityPosition)
            val worldRot = rackPose.rotation * localSlot.rotation

            slot.entity.setPose(Pose(worldPos, worldRot))
            slot.entity.setScale(localSlot.baseEntityScale)
            slot.entity.setEnabled(true)
            slot.currentShelfScale = slot.species.shelfUnitScale * rackWidth
            slot.lastEntityPoseInActivity = Pose(worldPos, worldRot)
            val shelfScaleRatio = (slot.currentShelfScale / slot.species.defaultScale).coerceIn(0.1f, 3.0f)
            slot.lastWorldPosInActivity = worldPos +
                (worldRot * (slot.species.touchBoundsCenterMeters * shelfScaleRatio))
        }
    }

    private fun updateHeadPoseAndReticle(session: Session) {
        val deviceState = runCatching { ArDevice.getInstance(session).state.value }.getOrNull()
        val headPose = if (deviceState != null && deviceState.trackingState == TrackingState.TRACKING) {
            deviceState.devicePose
        } else {
            Pose(Vector3.Zero, Quaternion.Identity)
        }
        latestHeadPoseInPerception = headPose

        if (!_isPlacingAnimal.value) {
            latestHitResult = null
            latestHitPlane = null
            previewEntity?.setEnabled(false)

            // Let active SceneCore ray-drags own reticleEntity directly without clobbering it
            if (activeShelfMoveSpeciesId != null || runtimeNodes.values.any { it.isBeingSystemMoved }) {
                return
            }

            // Show live floor/table drop reticle underneath an animal being carried by hand from the shelf
            val activeCarry = carriedShelfAnimal
            if (activeCarry != null) {
                val dragPos = activeCarry.currentCarryPosInActivity
                val dropHit = findDropTargetBelow(session, dragPos)
                if (dropHit != null &&
                    kotlin.math.abs(dragPos.y - dropHit.hitPosInActivity.y) <= 0.22f
                ) {
                    val dropPoseInActivity = session.scene.perceptionSpace.transformPoseTo(
                        dropHit.hit.hitPose,
                        session.scene.activitySpace
                    )
                    reticleEntity?.let { reticle ->
                        reticle.setPose(dropPoseInActivity)
                        reticle.setEnabled(true)
                    }
                    _activeShelfStatus.value = "Drop ${activeCarry.species.emojiBadge} ${activeCarry.species.name} onto ${dropHit.surfaceLabel}"
                } else {
                    val headAct = session.scene.perceptionSpace.transformPoseTo(
                        headPose,
                        session.scene.activitySpace
                    ).translation
                    val floorY = getEstimatedFloorYInActivity(session, headAct)
                    if (dragPos.y > floorY + 0.15f && dragPos.y <= floorY + 0.45f) {
                        reticleEntity?.let { reticle ->
                            reticle.setPose(Pose(Vector3(dragPos.x, floorY, dragPos.z), Quaternion.Identity))
                            reticle.setEnabled(true)
                        }
                        _activeShelfStatus.value = "Drop ${activeCarry.species.emojiBadge} ${activeCarry.species.name} onto Floor"
                    } else {
                        reticleEntity?.setEnabled(false)
                        _activeShelfStatus.value = "Release to place ${activeCarry.species.emojiBadge} ${activeCarry.species.name} here"
                    }
                }
            } else {
                reticleEntity?.setEnabled(false)
            }
            return
        }

        val nowMs = System.currentTimeMillis()
        // Keep the preview visually frozen while the user pinches/unpinches after DOWN lock
        if (downLockedAtMs > 0L && nowMs - downLockedAtMs <= 1200L) {
            return
        }

        // Armed placement aims strictly with head gaze so raising/opening hands never flicks the target.
        val gazeDir = (headPose.rotation * Vector3(0f, -0.08f, -1f)).toNormalized()
        val rayInPerception = Ray(headPose.translation, gazeDir)

        val hits = if (hasScenePermission) {
            runCatching { hitTest(session, rayInPerception) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val filter = _surfaceFilter.value
        val matchingHit = hits.firstOrNull { hit ->
            val trackable = hit.trackable
            if (trackable !is Plane) return@firstOrNull false
            val pState = trackable.state.value
            if (pState.trackingState != TrackingState.TRACKING) return@firstOrNull false
            when (filter) {
                SurfaceFilter.ALL_SURFACES ->
                    trackable.type == PlaneType.HORIZONTAL_UPWARD_FACING || trackable.type == PlaneType.VERTICAL
                SurfaceFilter.HORIZONTAL_ONLY ->
                    trackable.type == PlaneType.HORIZONTAL_UPWARD_FACING
                SurfaceFilter.VERTICAL_ONLY ->
                    trackable.type == PlaneType.VERTICAL
            }
        }

        val headInActivity = session.scene.perceptionSpace.transformPoseTo(
            headPose,
            session.scene.activitySpace
        ).translation
        val species = _selectedSpecies.value
        val ghostGroundYOffset = -species.modelBaseCenterRaw.y * species.defaultScale

        if (matchingHit != null) {
            val plane = matchingHit.trackable as Plane
            val surfaceLabel = formatPlaneLabel(plane.state.value.label, plane.type)
            latestHitResult = matchingHit
            latestHitPlane = plane
            latestHitSurfaceLabel = surfaceLabel
            cachedHitResult = matchingHit
            cachedHitPlane = plane
            cachedHitLabel = surfaceLabel
            cachedHitTimeMs = nowMs

            val hitPoseInActivity = session.scene.perceptionSpace.transformPoseTo(
                matchingHit.hitPose,
                session.scene.activitySpace
            )
            val ghostRot = SpatialMath.computeUprightYawRotation(
                hitPoseInActivity.translation,
                headInActivity,
                species.modelForwardYawOffsetDeg
            )
            latestPreviewBasePosInActivity = hitPoseInActivity.translation
            latestPreviewRotInActivity = ghostRot
            reticleEntity?.let { reticle ->
                reticle.setPose(hitPoseInActivity)
                reticle.setEnabled(true)
            }
            previewEntity?.let { ghost ->
                val ghostPos = Vector3(
                    hitPoseInActivity.translation.x,
                    hitPoseInActivity.translation.y + ghostGroundYOffset,
                    hitPoseInActivity.translation.z
                )
                ghost.setPose(Pose(ghostPos, ghostRot))
                ghost.setEnabled(true)
            }
            _perceptionSummary.update {
                it.copy(
                    hasSurfaceHit = true,
                    targetedSurfaceLabel = surfaceLabel,
                    targetedDistanceMeters = matchingHit.distance
                )
            }
        } else if (cachedHitResult != null && nowMs - cachedHitTimeMs <= 450L) {
            // Brief SLAM dropout protection while pinching fingers
            val heldHit = cachedHitResult!!
            val heldPoseInActivity = session.scene.perceptionSpace.transformPoseTo(
                heldHit.hitPose,
                session.scene.activitySpace
            )
            val ghostRot = SpatialMath.computeUprightYawRotation(
                heldPoseInActivity.translation,
                headInActivity,
                species.modelForwardYawOffsetDeg
            )
            latestPreviewBasePosInActivity = heldPoseInActivity.translation
            latestPreviewRotInActivity = ghostRot
            reticleEntity?.let { reticle ->
                reticle.setPose(heldPoseInActivity)
                reticle.setEnabled(true)
            }
            previewEntity?.let { ghost ->
                val ghostPos = Vector3(
                    heldPoseInActivity.translation.x,
                    heldPoseInActivity.translation.y + ghostGroundYOffset,
                    heldPoseInActivity.translation.z
                )
                ghost.setPose(Pose(ghostPos, ghostRot))
                ghost.setEnabled(true)
            }
        } else {
            latestHitResult = null
            latestHitPlane = null
            cachedHitResult = null
            cachedHitPlane = null

            val rayOriginAct = session.scene.perceptionSpace.transformPositionTo(
                rayInPerception.origin,
                session.scene.activitySpace
            )
            val rayDirAct = session.scene.perceptionSpace.transformDirectionTo(
                rayInPerception.direction,
                session.scene.activitySpace
            ).toNormalized()
            val floorProjected = if (rayDirAct.y < -0.09f) {
                SpatialMath.intersectRayWithHorizontalPlaneY(
                    rayOrigin = rayOriginAct,
                    rayDirection = rayDirAct,
                    planeY = getEstimatedFloorYInActivity(session, headInActivity)
                )
            } else {
                null
            }
            val fallbackPoseInActivity = if (floorProjected != null) {
                Pose(floorProjected, Quaternion.Identity)
            } else {
                val fallbackPosInPerception = SpatialMath.computeFallbackRayPlacementPosition(
                    rayOrigin = rayInPerception.origin,
                    rayDirection = rayInPerception.direction,
                    defaultDistanceMeters = 1.35f
                )
                session.scene.perceptionSpace.transformPoseTo(
                    Pose(fallbackPosInPerception, Quaternion.Identity),
                    session.scene.activitySpace
                )
            }
            latestFallbackPoseInActivity = fallbackPoseInActivity
            val ghostRot = SpatialMath.computeUprightYawRotation(
                fallbackPoseInActivity.translation,
                headInActivity,
                species.modelForwardYawOffsetDeg
            )
            latestPreviewBasePosInActivity = fallbackPoseInActivity.translation
            latestPreviewRotInActivity = ghostRot

            reticleEntity?.let { reticle ->
                reticle.setPose(fallbackPoseInActivity)
                reticle.setEnabled(true)
            }
            previewEntity?.let { ghost ->
                val ghostPos = Vector3(
                    fallbackPoseInActivity.translation.x,
                    fallbackPoseInActivity.translation.y + ghostGroundYOffset,
                    fallbackPoseInActivity.translation.z
                )
                ghost.setPose(Pose(ghostPos, ghostRot))
                ghost.setEnabled(true)
            }
            val fallbackDist = Vector3.distance(rayOriginAct, fallbackPoseInActivity.translation)
            _perceptionSummary.update {
                it.copy(
                    hasSurfaceHit = false,
                    targetedSurfaceLabel = if (floorProjected != null) "Floor (Est.)" else "Ready in Space",
                    targetedDistanceMeters = fallbackDist
                )
            }
        }
    }

    private fun stepAnimalBehaviors(session: Session, nowMs: Long, deltaSec: Float) {
        if (activePetStatusUntilMs > 0L && nowMs >= activePetStatusUntilMs) {
            _activePetStatus.value = null
            activePetStatusUntilMs = 0L
        }

        val currentUiModels = _placedAnimals.value.associateBy { it.instanceId }
        val headInActivity = session.scene.perceptionSpace.transformPoseTo(
            latestHeadPoseInPerception,
            session.scene.activitySpace
        ).translation

        data class SteppedAnimalFrame(
            val node: PlacedAnimalRuntimeNode,
            val ui: PlacedAnimalUiModel,
            val heightOffset: Float,
            val extraSpinRot: Quaternion
        )

        val steppedFrames = ArrayList<SteppedAnimalFrame>(runtimeNodes.size)
        for (node in runtimeNodes.values) {
            if (node.isDisposed || node.isBeingSystemMoved || node.instanceId == sculptTargetId) {
                continue
            }
            val aState = node.anchor?.state?.value
            if (aState != null && aState.trackingState == TrackingState.TRACKING) {
                val curAnchorAct = session.scene.perceptionSpace.transformPositionTo(
                    aState.pose.translation,
                    session.scene.activitySpace
                )
                val prevAnchorAct = node.anchorLastPosInActivity
                if (prevAnchorAct != null) {
                    val delta = curAnchorAct - prevAnchorAct
                    if (delta.lengthSquared <= 0.08f * 0.08f && delta.lengthSquared > 1e-8f) {
                        node.roamHomeOffset += delta
                        node.localOffset += delta
                    }
                }
                node.anchorLastPosInActivity = curAnchorAct
            }
            val ui = currentUiModels[node.instanceId] ?: continue

            var heightOffset = 0f
            var extraSpinRot = Quaternion.Identity
            val isTricking = nowMs < node.trickEndTimeMs
            val isPetting = nowMs < node.petReactionEndMs

            if (isTricking) {
                val elapsed = (nowMs - node.trickStartTimeMs) / 1000f
                val duration = ((node.trickEndTimeMs - node.trickStartTimeMs).coerceAtLeast(1L)) / 1000f
                heightOffset = SpatialMath.computeTrickBounceHeight(elapsed, duration, 0.14f)
                val spinDeg = ((elapsed / duration).coerceIn(0f, 1f)) * 360f
                extraSpinRot = Quaternion.fromAxisAngle(Vector3.Up, spinDeg)
            } else if (ui.behavior == AnimalBehavior.TRICK) {
                // Trick finished -> return smoothly to prior resting behavior
                setAnimalBehavior(node.instanceId, node.previousBehaviorBeforeTrick)
            } else if (isPetting) {
                val elapsed = (nowMs - node.petReactionStartMs) / 1000f
                val duration = ((node.petReactionEndMs - node.petReactionStartMs).coerceAtLeast(1L)) / 1000f
                heightOffset = SpatialMath.computeTrickBounceHeight(elapsed, duration, 0.025f)
                extraSpinRot = SpatialMath.computePetWiggleRotation(elapsed, duration)
            } else {
                if (node.needsIdleResumeAfterPet) {
                    node.needsIdleResumeAfterPet = false
                    val resumeCandidates = if (ui.behavior == AnimalBehavior.ROAMING || node.isFleeingEncounter) {
                        node.species.roamAnimationCandidates
                    } else {
                        node.species.idleAnimationCandidates
                    }
                    playMatchingAnimation(node.entity, resumeCandidates, loop = true)
                }
            }

            // Curious head-turn toward approaching or petting hand (unless fleeing an encounter)
            val attentionTarget = node.handAttentionTargetInActivity
            if (attentionTarget != null && nowMs < node.handAttentionUntilMs && !isTricking && !node.isFleeingEncounter) {
                val parentSpace: ScenePose = node.anchorSpace ?: session.scene.activitySpace
                val handInParent = session.scene.activitySpace.transformPoseTo(
                    Pose(attentionTarget, Quaternion.Identity),
                    parentSpace
                ).translation
                val targetRot = SpatialMath.computeUprightYawRotation(
                    node.localOffset,
                    handInParent,
                    node.species.modelForwardYawOffsetDeg
                )
                node.localRotation = Quaternion.slerp(node.localRotation, targetRot, (deltaSec * 6.5f).coerceIn(0f, 1f))
            } else if (ui.behavior == AnimalBehavior.ROAMING || node.isFleeingEncounter) {
                if (nowMs < node.roamPauseUntilMs && !node.isFleeingEncounter) {
                    // Hold current pose briefly while resting between roam legs
                } else {
                    if (node.isInRoamPause) {
                        node.isInRoamPause = false
                        playMatchingAnimation(node.entity, node.species.roamAnimationCandidates, loop = true)
                    }
                    val maxRadius = SpatialMath.recommendedRoamRadiusForSurface(node.roamSurfaceLabel)
                    val leg = node.activeRoamLeg ?: sampleNextRoamLegForNode(session, node).also {
                        node.activeRoamLeg = it
                        node.roamLegProgress = 0f
                    }
                    val stepFrac = (node.species.roamSpeedMetersPerSec * leg.speedMultiplier * deltaSec) /
                        leg.approxArcLengthMeters
                    node.roamLegProgress += stepFrac.coerceAtLeast(0f)

                    val (relPos, tangent) = SpatialMath.evaluateRoamBezier(
                        leg = leg,
                        progress = node.roamLegProgress,
                        maxRadiusMeters = maxRadius
                    )
                    node.localOffset = Vector3(
                        node.roamHomeOffset.x + relPos.x,
                        node.roamHomeOffset.y,
                        node.roamHomeOffset.z + relPos.z
                    )
                    if (tangent.lengthSquared > 1e-6f) {
                        val desiredYaw = SpatialMath.computeUprightYawRotation(
                            relPos,
                            relPos + tangent,
                            node.species.modelForwardYawOffsetDeg
                        )
                        val turnRate = if (node.isFleeingEncounter) 15.0f else 6.5f
                        node.localRotation = Quaternion.slerp(
                            node.localRotation,
                            desiredYaw,
                            (deltaSec * turnRate).coerceIn(0f, 1f)
                        )
                    }

                    if (node.roamLegProgress >= 1f) {
                        if (tangent.lengthSquared > 1e-6f) {
                            node.roamLastHeadingRad = kotlin.math.atan2(
                                tangent.x.toDouble(),
                                tangent.z.toDouble()
                            ).toFloat()
                        }
                        if (node.isFleeingEncounter) {
                            node.isFleeingEncounter = false
                            node.fleeingFromId = null
                            if (ui.behavior == AnimalBehavior.ROAMING) {
                                playMatchingAnimation(node.entity, node.species.roamAnimationCandidates, loop = true, speed = 1.0f)
                                node.activeRoamLeg = sampleNextRoamLegForNode(session, node)
                            } else {
                                node.activeRoamLeg = null
                                node.roamHomeOffset = node.localOffset
                                playMatchingAnimation(node.entity, node.species.idleAnimationCandidates, loop = true, speed = 1.0f)
                            }
                            node.roamLegProgress = 0f
                        } else {
                            if (leg.pauseAfterSec > 0f && !isPetting) {
                                node.roamPauseUntilMs = nowMs + (leg.pauseAfterSec * 1000f).toLong()
                                node.isInRoamPause = true
                                playMatchingAnimation(node.entity, node.species.idleAnimationCandidates, loop = true)
                            }
                            node.activeRoamLeg = sampleNextRoamLegForNode(session, node)
                            node.roamLegProgress = 0f
                        }
                    }
                }
            } else if (ui.behavior == AnimalBehavior.LOOK_AT_USER) {
                val parentSpace: ScenePose = node.anchorSpace ?: session.scene.activitySpace
                val headInParent = session.scene.activitySpace.transformPoseTo(
                    Pose(headInActivity, Quaternion.Identity),
                    parentSpace
                ).translation
                val targetRot = SpatialMath.computeUprightYawRotation(
                    node.localOffset,
                    headInParent,
                    node.species.modelForwardYawOffsetDeg
                )
                node.localRotation = Quaternion.slerp(node.localRotation, targetRot, (deltaSec * 5f).coerceIn(0f, 1f))
            } else if (node.entity.getAnimations().isEmpty() && !isTricking && !isPetting) {
                // Subtle alive breathing bob for models without embedded animations (like Duck)
                heightOffset = (sin(nowMs / 420.0) * 0.008).toFloat()
            }

            if (node.dropStartHeightMeters > 0.01f && nowMs < node.dropStartTimeMs + node.dropDurationMs) {
                val dropElapsed = (nowMs - node.dropStartTimeMs) / 1000f
                val dropDur = (node.dropDurationMs.coerceAtLeast(1L)) / 1000f
                heightOffset += SpatialMath.computeDropLandingOffsetY(
                    elapsedSec = dropElapsed,
                    startHeightAboveSurfaceMeters = node.dropStartHeightMeters,
                    durationSec = dropDur
                )
            }

            steppedFrames.add(SteppedAnimalFrame(node, ui, heightOffset, extraSpinRot))
        }

        // Pairwise collision separation & flee-on-encounter pass before applying final poses
        for (i in 0 until steppedFrames.size) {
            val frameA = steppedFrames[i]
            val nodeA = frameA.node
            for (j in i + 1 until steppedFrames.size) {
                val frameB = steppedFrames[j]
                val nodeB = frameB.node
                val partA = SpatialMath.EncounterParticipant(
                    id = nodeA.instanceId,
                    positionInSpace = nodeA.localOffset,
                    bodyRadiusMeters = SpatialMath.computeAnimalBodyRadiusMeters(
                        nodeA.species.touchBoundsHalfExtentsMeters,
                        nodeA.currentScaleMultiplier
                    ),
                    halfHeightMeters = nodeA.species.touchBoundsHalfExtentsMeters.y * nodeA.currentScaleMultiplier,
                    visualSizeScore = SpatialMath.computeAnimalVisualSizeScore(
                        nodeA.species.touchBoundsHalfExtentsMeters,
                        nodeA.currentScaleMultiplier
                    ),
                    isRoamingOrFleeing = frameA.ui.behavior == AnimalBehavior.ROAMING || nodeA.isFleeingEncounter
                )
                val partB = SpatialMath.EncounterParticipant(
                    id = nodeB.instanceId,
                    positionInSpace = nodeB.localOffset,
                    bodyRadiusMeters = SpatialMath.computeAnimalBodyRadiusMeters(
                        nodeB.species.touchBoundsHalfExtentsMeters,
                        nodeB.currentScaleMultiplier
                    ),
                    halfHeightMeters = nodeB.species.touchBoundsHalfExtentsMeters.y * nodeB.currentScaleMultiplier,
                    visualSizeScore = SpatialMath.computeAnimalVisualSizeScore(
                        nodeB.species.touchBoundsHalfExtentsMeters,
                        nodeB.currentScaleMultiplier
                    ),
                    isRoamingOrFleeing = frameB.ui.behavior == AnimalBehavior.ROAMING || nodeB.isFleeingEncounter
                )
                val res = SpatialMath.evaluateAnimalEncounter(partA, partB) ?: continue
                val smallerNode = if (res.smallerId == nodeA.instanceId) nodeA else nodeB

                if (res.pushOffsetForSmaller.lengthSquared > 1e-8f) {
                    smallerNode.localOffset += res.pushOffsetForSmaller
                }

                val alreadyFleeingThis = smallerNode.isFleeingEncounter &&
                    smallerNode.fleeingFromId == res.largerId &&
                    nowMs < smallerNode.fleeCooldownUntilMs
                if (!alreadyFleeingThis && res.shouldTriggerFlee && nowMs >= smallerNode.trickEndTimeMs) {
                    // Recenter home offset so the fleeing animal has a full unobstructed radius to sprint away
                    smallerNode.roamHomeOffset = smallerNode.localOffset
                    smallerNode.roamPauseUntilMs = 0L
                    smallerNode.isInRoamPause = false
                    smallerNode.isFleeingEncounter = true
                    smallerNode.fleeingFromId = res.largerId
                    smallerNode.fleeCooldownUntilMs = nowMs + 1100L
                    smallerNode.roamLastHeadingRad = res.awayHeadingRad
                    smallerNode.roamLegProgress = 0f
                    val maxRadius = SpatialMath.recommendedRoamRadiusForSurface(smallerNode.roamSurfaceLabel)
                    smallerNode.activeRoamLeg = SpatialMath.createFleeRoamLeg(
                        currentOffset = Vector3.Zero,
                        awayHeadingRad = res.awayHeadingRad,
                        maxRadiusMeters = maxRadius,
                        random = smallerNode.roamRandom
                    )
                    playMatchingAnimation(
                        smallerNode.entity,
                        listOf("Run") + smallerNode.species.roamAnimationCandidates,
                        loop = true,
                        speed = 1.65f
                    )
                }
            }
        }

        // Apply final collision-separated poses on the exact same frame
        for (frame in steppedFrames) {
            val node = frame.node
            val scaleMult = node.currentScaleMultiplier
            val groundYOffset = -node.species.modelBaseCenterRaw.y * node.species.defaultScale * scaleMult
            val finalPos = Vector3(
                node.localOffset.x,
                node.localOffset.y + groundYOffset + frame.heightOffset,
                node.localOffset.z
            )
            val finalRot = node.localRotation * frame.extraSpinRot
            node.entity.setPose(Pose(finalPos, finalRot))
        }

        // Step rising & fading 3D heart effects
        for (effect in petHeartEffects) {
            if (!effect.active) continue
            val elapsedMs = nowMs - effect.startMs
            if (elapsedMs >= effect.durationMs) {
                effect.active = false
                effect.entity.getAnimations().forEach { anim -> runCatching { anim.stop() } }
                effect.entity.setEnabled(false)
                continue
            }
            val t = (elapsedMs.toFloat() / effect.durationMs.toFloat()).coerceIn(0f, 1f)
            val swayX = sin(t * 2.0 * kotlin.math.PI).toFloat() * 0.02f
            val pos = Vector3(effect.startPos.x + swayX, effect.startPos.y + t * 0.18f, effect.startPos.z)
            val rot = SpatialMath.computeUprightYawRotation(pos, headInActivity)
            val scale = when {
                t < 0.2f -> 0.7f + (t / 0.2f) * 0.55f
                else -> 1.25f - ((t - 0.2f) / 0.8f) * 0.45f
            }
            val alpha = when {
                t < 0.15f -> t / 0.15f
                t > 0.65f -> (1f - t) / 0.35f
                else -> 1f
            }.coerceIn(0f, 1f)
            effect.entity.setPose(Pose(pos, rot))
            effect.entity.setScale(scale)
            effect.entity.setAlpha(alpha)
        }
    }

    private fun sampleNextRoamLegForNode(
        session: Session?,
        node: PlacedAnimalRuntimeNode
    ): SpatialMath.RoamLeg {
        val relCurrent = Vector3(
            node.localOffset.x - node.roamHomeOffset.x,
            0f,
            node.localOffset.z - node.roamHomeOffset.z
        )
        val maxRadius = SpatialMath.recommendedRoamRadiusForSurface(node.roamSurfaceLabel)
        val avoidOffsets = if (session != null) {
            val parentSpace: ScenePose = node.anchorSpace ?: session.scene.activitySpace
            val maxNeighborRange = maxRadius + 0.35f
            val maxNeighborRangeSq = maxNeighborRange * maxNeighborRange
            runtimeNodes.values.mapNotNull { other ->
                if (other.instanceId == node.instanceId || other.isDisposed) return@mapNotNull null
                val otherActPos = runCatching { other.entity.poseInActivitySpace.translation }.getOrNull()
                    ?: return@mapNotNull null
                val otherInParent = runCatching {
                    session.scene.activitySpace.transformPositionTo(otherActPos, parentSpace)
                }.getOrNull() ?: return@mapNotNull null
                val dy = kotlin.math.abs(otherInParent.y - node.roamHomeOffset.y)
                if (dy > 0.20f) return@mapNotNull null
                val dx = otherInParent.x - node.roamHomeOffset.x
                val dz = otherInParent.z - node.roamHomeOffset.z
                if (dx * dx + dz * dz > maxNeighborRangeSq) return@mapNotNull null
                Vector3(dx, 0f, dz)
            }
        } else {
            emptyList()
        }
        return SpatialMath.generateRandomRoamLeg(
            currentOffset = relCurrent,
            currentHeadingRad = node.roamLastHeadingRad,
            maxRadiusMeters = maxRadius,
            random = node.roamRandom,
            avoidOffsets = avoidOffsets
        )
    }

    // -----------------------------------------------------------------------
    // User Actions (Called from Spatial Panel, Orbiters, or 2D Companion)
    // -----------------------------------------------------------------------
    fun bindShelfAnchorEntity(anchor: Entity) {
        shelfAnchorEntity = anchor
        val session = activeSession
        if (session != null && _isSpatial3dReady.value) {
            if (shelfRackEntity == null || shelfAnimalSlots.isEmpty()) {
                if (shelfInitJob?.isActive != true) {
                    shelfInitJob = controllerScope.launch { initializeShelfEntitiesIfNeeded(session) }
                }
            }
        }
    }

    fun unbindShelfAnchorEntity() {
        shelfAnchorEntity = null
        if (activeShelfMoveSpeciesId == null && carriedShelfAnimal == null) {
            _highlightedShelfSpeciesId.value = null
        }
        shelfRackEntity?.setEnabled(false)
        shelfAnimalSlots.forEach { slot ->
            if (!slot.isBeingDragged) {
                slot.entity.setEnabled(false)
            }
        }
    }

    fun updateShelfDimensionsMeters(widthMeters: Float, heightMeters: Float) {
        shelfWidthMeters = widthMeters.coerceIn(0.32f, 0.95f)
        shelfHeightMeters = heightMeters.coerceIn(0.28f, 0.75f)
    }

    fun selectSpecies(species: AnimalSpecies) {
        _selectedSpecies.value = species
        val session = activeSession
        if (session != null && _isSpatial3dReady.value) {
            controllerScope.launch { ensureModelLoaded(session, species.assetPath) }
        }
    }

    fun selectHabitat(category: HabitatCategory) {
        _selectedHabitat.value = category
    }

    fun setInteractionMode(mode: InteractionMode) {
        _interactionMode.value = mode
        if (mode != InteractionMode.HAND_SCULPT) {
            sculptHands.clear()
            sculptSamples.clear()
            sculptTargetId = null
        }
    }

    fun setSurfaceFilter(filter: SurfaceFilter) {
        _surfaceFilter.value = filter
    }

    fun toggleAirPinchPlace() {
        _airPinchPlaceEnabled.update { !it }
    }

    fun toggleRepeatPlace() {
        _repeatPlaceEnabled.update { !it }
    }

    fun toggleCompactHud() {
        _isCompactHud.update { !it }
    }

    fun selectPlacedAnimal(instanceId: String) {
        _selectedAnimalId.value = instanceId
    }

    /**
     * Arms interactive "Aim & Pinch / Click Anywhere" placement for [species].
     * Shows a live 3D ghost animal at the aimed room surface (or 1.35m along gaze/pointer ray)
     * and captures clicks/pinches anywhere in the room so the user doesn't have to look back
     * at a button while aiming.
     */
    fun startPlacingSpecies(species: AnimalSpecies = _selectedSpecies.value) {
        selectSpecies(species)
        val session = activeSession
        if (session == null || !_isSpatial3dReady.value) {
            spawnSandboxAnimal(species, surfaceLabel = "Coffee Table")
            return
        }

        placementArmJob?.cancel()
        placementArmedAtMs = System.currentTimeMillis()
        sawCapturedDownSinceArmed = false
        initialCapturedPointerDir = null
        pointerActivelyMovedSinceArm = false
        latestPointerRayInActivity = null
        downLockedAtMs = 0L
        downLockedHitResult = null
        downLockedHitPlane = null
        downLockedFallbackPose = null
        downLockedPreviewPosInActivity = null
        downLockedPreviewRotInActivity = null
        downLockedHasHit = false
        _isPlacingAnimal.value = true

        placementArmJob = controllerScope.launch {
            ensureReticleAndPreviewReady(session, species)
            updateHeadPoseAndReticle(session)
            // Brief grace window so the UI tap that armed placement finishes before capturing clicks
            delay(260L)
            if (_isPlacingAnimal.value && activeSession === session) {
                attachPlacementPointerCapture(session)
            }
        }
    }

    fun cancelPlacement() {
        stopPlacementCaptureAndPreview()
    }

    /**
     * Confirms placement of the currently armed species at the active surface hit or
     * live fallback space target, with debounce so simultaneous pointer/hand paths never double-spawn.
     */
    fun confirmPlacement() {
        if (!_isPlacingAnimal.value) {
            placeSelectedAnimalOnSurface()
            return
        }
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastPlacementConfirmMs < 450L) return
        lastPlacementConfirmMs = nowMs
        sawCapturedDownSinceArmed = false

        val session = activeSession
        val species = _selectedSpecies.value
        if (session == null || !_isSpatial3dReady.value) {
            spawnSandboxAnimal(species, surfaceLabel = "Coffee Table")
            if (!_repeatPlaceEnabled.value) stopPlacementCaptureAndPreview()
            return
        }

        val useDownLock = downLockedAtMs > 0L && nowMs - downLockedAtMs <= 1200L
        val hit: HitResult?
        val plane: Plane?
        val isHitFresh: Boolean
        val label: String
        val fallbackPose: Pose
        val exactPos: Vector3
        val exactRot: Quaternion
        if (useDownLock) {
            hit = downLockedHitResult
            plane = downLockedHitPlane
            isHitFresh = downLockedHasHit
            label = downLockedHitLabel
            fallbackPose = downLockedFallbackPose ?: latestFallbackPoseInActivity
            exactPos = downLockedPreviewPosInActivity ?: latestPreviewBasePosInActivity
            exactRot = downLockedPreviewRotInActivity ?: latestPreviewRotInActivity
            downLockedAtMs = 0L
        } else {
            hit = cachedHitResult
            plane = cachedHitPlane
            isHitFresh = (nowMs - cachedHitTimeMs <= 500L)
            label = cachedHitLabel
            fallbackPose = latestFallbackPoseInActivity
            exactPos = latestPreviewBasePosInActivity
            exactRot = latestPreviewRotInActivity
        }

        if (!_repeatPlaceEnabled.value) {
            stopPlacementCaptureAndPreview()
        }

        controllerScope.launch {
            if (isHitFresh && hit != null && plane != null) {
                spawnEntityAtHit(
                    session = session,
                    species = species,
                    hit = hit,
                    plane = plane,
                    surfaceLabel = label,
                    exactActivityPos = exactPos,
                    exactActivityRot = exactRot
                )
            } else {
                val labelFallback = if (_perceptionSummary.value.targetedSurfaceLabel.startsWith("Floor")) {
                    "Room Floor"
                } else {
                    "Room Space"
                }
                spawnFloatingOrAnchoredEntity(
                    session = session,
                    species = species,
                    poseInActivity = fallbackPose,
                    surfaceLabel = labelFallback,
                    exactActivityPos = exactPos,
                    exactActivityRot = exactRot
                )
            }
        }
    }

    fun placeSelectedAnimalOnSurface() {
        val species = _selectedSpecies.value
        val session = activeSession
        if (session == null || !_isSpatial3dReady.value) {
            spawnSandboxAnimal(species, surfaceLabel = "Simulated Table")
            return
        }

        val hit = latestHitResult
        val plane = latestHitPlane
        if (hit == null || plane == null) {
            placeSelectedAnimalInFront()
            return
        }

        controllerScope.launch {
            spawnEntityAtHit(session, species, hit, plane, latestHitSurfaceLabel)
        }
    }

    private suspend fun ensureReticleAndPreviewReady(session: Session, species: AnimalSpecies) {
        if (!session.scene.spatialCapabilities.contains(SpatialCapability.SPATIAL_3D_CONTENT)) return

        if (reticleEntity == null) {
            ensureModelLoaded(session, AnimalCatalog.RETICLE_ASSET_PATH)?.let { reticleModel ->
                runCatching {
                    val entity = GltfModelEntity.create(session, reticleModel).apply {
                        parent = session.scene.activitySpace
                        setEnabled(false)
                    }
                    entity.getAnimations().firstOrNull()?.start(GltfAnimationStartOptions(shouldLoop = true))
                    runCatching {
                        InteractableComponent.create(session, mainExecutor) { event ->
                            if (_isPlacingAnimal.value && event.action == InputEvent.Action.UP) {
                                val elapsed = System.currentTimeMillis() - placementArmedAtMs
                                if (elapsed >= 320L) {
                                    confirmPlacement()
                                }
                            }
                        }.also { entity.addComponent(it) }
                    }
                    reticleEntity = entity
                }.onFailure { err ->
                    Log.w(TAG, "Unable to instantiate reticle entity: ${err.message}")
                }
            }
        }

        if (previewEntity == null || previewSpeciesId != species.id) {
            previewEntity?.let { oldPreview ->
                runCatching {
                    oldPreview.getAnimations().forEach { anim -> runCatching { anim.stop() } }
                    oldPreview.setEnabled(false)
                    oldPreview.parent = null
                }
            }
            previewEntity = null
            previewSpeciesId = null

            ensureModelLoaded(session, species.assetPath)?.let { animalModel ->
                runCatching {
                    val ghost = GltfModelEntity.create(session, animalModel).apply {
                        parent = session.scene.activitySpace
                        setScale(species.defaultScale)
                        setAlpha(0.65f)
                        setEnabled(false)
                        contentDescription = "Preview ${species.name}"
                    }
                    runCatching {
                        InteractableComponent.create(session, mainExecutor) { event ->
                            if (_isPlacingAnimal.value && event.action == InputEvent.Action.UP) {
                                val elapsed = System.currentTimeMillis() - placementArmedAtMs
                                if (elapsed >= 320L) {
                                    confirmPlacement()
                                }
                            }
                        }.also { ghost.addComponent(it) }
                    }
                    playMatchingAnimation(ghost, species.idleAnimationCandidates, loop = true)
                    previewEntity = ghost
                    previewSpeciesId = species.id
                }.onFailure { err ->
                    Log.w(TAG, "Unable to create ghost preview entity: ${err.message}")
                }
            }
        }

        reticleEntity?.setEnabled(true)
        previewEntity?.setEnabled(true)
    }

    private fun lockCurrentPlacementTarget(nowMs: Long) {
        downLockedHasHit = cachedHitResult != null &&
            cachedHitPlane != null &&
            (nowMs - cachedHitTimeMs <= 500L)
        downLockedHitResult = cachedHitResult
        downLockedHitPlane = cachedHitPlane
        downLockedHitLabel = cachedHitLabel
        downLockedFallbackPose = latestFallbackPoseInActivity
        downLockedPreviewPosInActivity = latestPreviewBasePosInActivity
        downLockedPreviewRotInActivity = latestPreviewRotInActivity
        downLockedAtMs = nowMs
    }

    private fun attachPlacementPointerCapture(session: Session) {
        val targetEntity = reticleEntity ?: return
        if (activePointerCapture != null) return
        targetEntity.setEnabled(true)

        val capture = runCatching {
            PointerCaptureComponent.create(
                session = session,
                executor = mainExecutor,
                stateListener = { state ->
                    if (state == PointerCaptureComponent.PointerCaptureState.STOPPED) {
                        activePointerCapture = null
                    }
                },
                inputListener = { event ->
                    if (_isPlacingAnimal.value) {
                        val nowMs = System.currentTimeMillis()
                        // Keep aiming strictly locked to head gaze during armed placement so
                        // raising or opening a hand to pinch/unpinch never hijacks the target pose.
                        when (event.action) {
                            InputEvent.Action.DOWN -> {
                                if (nowMs - placementArmedAtMs >= 220L) {
                                    sawCapturedDownSinceArmed = true
                                    lockCurrentPlacementTarget(nowMs)
                                }
                            }
                            InputEvent.Action.UP -> {
                                if (sawCapturedDownSinceArmed || nowMs - placementArmedAtMs >= 380L) {
                                    confirmPlacement()
                                }
                            }
                        }
                    }
                }
            )
        }.getOrNull() ?: return

        val attached = runCatching { targetEntity.addComponent(capture) }.getOrDefault(false)
        if (attached) {
            activePointerCapture = capture
        }
    }

    private fun stopPlacementCaptureAndPreview() {
        placementArmJob?.cancel()
        placementArmJob = null
        sawCapturedDownSinceArmed = false
        initialCapturedPointerDir = null
        pointerActivelyMovedSinceArm = false
        downLockedAtMs = 0L
        downLockedHitResult = null
        downLockedHitPlane = null
        downLockedFallbackPose = null
        downLockedPreviewPosInActivity = null
        downLockedPreviewRotInActivity = null
        downLockedHasHit = false
        _isPlacingAnimal.value = false
        activePointerCapture?.let { cap ->
            reticleEntity?.let { r -> runCatching { r.removeComponent(cap) } }
        }
        activePointerCapture = null
        reticleEntity?.setEnabled(false)
        previewEntity?.setEnabled(false)
        latestPointerRayInActivity = null
        cachedHitResult = null
        cachedHitPlane = null
        latestHitResult = null
        latestHitPlane = null
    }

    fun placeSelectedAnimalInFront() {
        val species = _selectedSpecies.value
        val session = activeSession
        if (session == null || !_isSpatial3dReady.value) {
            spawnSandboxAnimal(species, surfaceLabel = "Room Preview")
            return
        }

        controllerScope.launch {
            val targetPoseInActivity = if (rightHandState.tracked) {
                Pose(rightHandState.palmPoint + Vector3(0f, 0.04f, 0f), Quaternion.Identity)
            } else if (leftHandState.tracked) {
                Pose(leftHandState.palmPoint + Vector3(0f, 0.04f, 0f), Quaternion.Identity)
            } else {
                val headPose = latestHeadPoseInPerception
                val forward = (headPose.rotation * Vector3(0f, 0f, -1f)).toNormalized()
                val inFrontPerception = Pose(
                    headPose.translation + (forward * 1.25f) + Vector3(0f, -0.25f, 0f),
                    Quaternion.Identity
                )
                session.scene.perceptionSpace.transformPoseTo(inFrontPerception, session.scene.activitySpace)
            }
            spawnFloatingOrAnchoredEntity(session, species, targetPoseInActivity, "Room Space")
        }
    }

    fun spawnSandboxAnimal(species: AnimalSpecies = _selectedSpecies.value, surfaceLabel: String = "Coffee Table") {
        spawnCounter++
        val id = "${species.id}_$spawnCounter"
        val model = PlacedAnimalUiModel(
            instanceId = id,
            nickname = "${species.name} #$spawnCounter",
            species = species,
            surfaceLabel = surfaceLabel,
            isAnchoredToSurface = false,
            lastStatusNote = "Placed on $surfaceLabel (Preview)"
        )
        _placedAnimals.update { it + model }
        _selectedAnimalId.value = id
        audioController.playAtEntity(null, null, AnimalCatalog.PLACE_POP_SOUND_PATH, volume = 0.8f)
        controllerScope.launch {
            delay(180L)
            audioController.playAtEntity(null, null, species.soundAssetPath, volume = 0.9f)
        }
    }

    private data class DropSurfaceHit(
        val hit: HitResult,
        val plane: Plane,
        val surfaceLabel: String,
        val hitPosInActivity: Vector3
    )

    private fun findDropTargetBelow(session: Session, releasePosInActivity: Vector3): DropSurfaceHit? {
        if (!hasScenePermission) return null
        val originInActivity = releasePosInActivity + Vector3(0f, 0.35f, 0f)
        val originP = session.scene.activitySpace.transformPositionTo(
            originInActivity,
            session.scene.perceptionSpace
        )
        val dirP = session.scene.activitySpace.transformDirectionTo(
            Vector3(0f, -1f, 0f),
            session.scene.perceptionSpace
        ).toNormalized()
        val hits = runCatching { hitTest(session, Ray(originP, dirP)) }.getOrDefault(emptyList())

        val candidates = hits.mapNotNull { hit ->
            val plane = hit.trackable as? Plane ?: return@mapNotNull null
            val pState = plane.state.value
            if (pState.trackingState != TrackingState.TRACKING) return@mapNotNull null
            if (plane.type != PlaneType.HORIZONTAL_UPWARD_FACING) return@mapNotNull null
            if (hit.distance > 3.5f) return@mapNotNull null
            val hitPosAct = session.scene.perceptionSpace.transformPoseTo(
                hit.hitPose,
                session.scene.activitySpace
            ).translation
            val isBelow = hitPosAct.y <= releasePosInActivity.y + 0.25f
            if (!isBelow) return@mapNotNull null
            val label = formatPlaneLabel(pState.label, plane.type)
            Triple(DropSurfaceHit(hit, plane, label, hitPosAct), pState.label == PlaneLabel.FLOOR, hit.distance)
        }
        if (candidates.isEmpty()) return null
        // Pick closest valid horizontal surface below, tiebreak preference toward Floor
        return candidates.minWithOrNull(
            compareBy<Triple<DropSurfaceHit, Boolean, Float>> { it.third }
                .thenByDescending { it.second }
        )?.first
    }

    private suspend fun spawnDroppedAnimalFromShelf(
        session: Session,
        species: AnimalSpecies,
        dropPoseInActivity: Pose,
        fallbackAnchorSpace: AnchorSpace? = null,
        exactActivityRot: Quaternion? = null
    ) {
        val dropHit = findDropTargetBelow(session, dropPoseInActivity.translation)
        if (dropHit != null &&
            kotlin.math.abs(dropPoseInActivity.translation.y - dropHit.hitPosInActivity.y) <= 0.22f
        ) {
            val dropHeight = (dropPoseInActivity.translation.y - dropHit.hitPosInActivity.y).coerceIn(0f, 0.22f)
            spawnEntityAtHit(
                session = session,
                species = species,
                hit = dropHit.hit,
                plane = dropHit.plane,
                surfaceLabel = dropHit.surfaceLabel,
                dropStartHeightMeters = dropHeight,
                exactActivityPos = dropHit.hitPosInActivity,
                exactActivityRot = exactActivityRot
            )
            return
        }
        spawnFloatingOrAnchoredEntity(
            session = session,
            species = species,
            poseInActivity = dropPoseInActivity,
            surfaceLabel = "Room Surface",
            exactActivityPos = dropPoseInActivity.translation,
            exactActivityRot = exactActivityRot
        )
    }

    private suspend fun spawnEntityAtHit(
        session: Session,
        species: AnimalSpecies,
        hit: HitResult,
        plane: Plane,
        surfaceLabel: String,
        dropStartHeightMeters: Float = 0f,
        exactActivityPos: Vector3? = null,
        exactActivityRot: Quaternion? = null
    ) {
        if (!session.scene.spatialCapabilities.contains(SpatialCapability.SPATIAL_3D_CONTENT)) return
        val gltfModel = ensureModelLoaded(session, species.assetPath) ?: return

        val hitInPerception = hit.hitPose
        val headInPerception = latestHeadPoseInPerception.translation
        val uprightWorldRot = SpatialMath.computeUprightYawRotation(
            hitInPerception.translation,
            headInPerception,
            extraYawOffsetDeg = 0f
        )
        val anchorPose = if (plane.type == PlaneType.VERTICAL) {
            Pose(hitInPerception.translation, uprightWorldRot)
        } else {
            hitInPerception
        }

        // Track anchor pose deltas smoothly in activitySpace without reparenting into AnchorSpace
        // (avoids async platformReferenceSpaceTransform jumps on unpinch).
        val anchorResult = runCatching { plane.createAnchor(anchorPose) }.getOrNull()
        val anchor = (anchorResult as? AnchorCreateSuccess)?.anchor

        val activityPose = session.scene.perceptionSpace.transformPoseTo(anchorPose, session.scene.activitySpace)
        val headActivity = session.scene.perceptionSpace.transformPoseTo(latestHeadPoseInPerception, session.scene.activitySpace).translation
        val finalPos = exactActivityPos ?: activityPose.translation
        val finalRot = exactActivityRot ?: SpatialMath.computeUprightYawRotation(
            finalPos,
            headActivity,
            species.modelForwardYawOffsetDeg
        )

        createAndRegisterAnimalNode(
            session = session,
            species = species,
            gltfModel = gltfModel,
            anchor = anchor,
            anchorSpace = null,
            parentEntity = session.scene.activitySpace,
            initialPose = Pose(finalPos, finalRot),
            surfaceLabel = surfaceLabel,
            dropStartHeightMeters = dropStartHeightMeters
        )
    }

    private suspend fun spawnFloatingOrAnchoredEntity(
        session: Session,
        species: AnimalSpecies,
        poseInActivity: Pose,
        surfaceLabel: String,
        dropStartHeightMeters: Float = 0f,
        exactActivityPos: Vector3? = null,
        exactActivityRot: Quaternion? = null
    ) {
        if (!session.scene.spatialCapabilities.contains(SpatialCapability.SPATIAL_3D_CONTENT)) return
        val gltfModel = ensureModelLoaded(session, species.assetPath) ?: return

        val finalPos = exactActivityPos ?: poseInActivity.translation
        val headInActivity = session.scene.perceptionSpace.transformPoseTo(
            latestHeadPoseInPerception,
            session.scene.activitySpace
        ).translation
        val finalRot = exactActivityRot ?: SpatialMath.computeUprightYawRotation(
            finalPos,
            headInActivity,
            species.modelForwardYawOffsetDeg
        )

        val poseInPerception = session.scene.activitySpace.transformPoseTo(
            Pose(finalPos, Quaternion.Identity),
            session.scene.perceptionSpace
        )
        val anchor = if (hasScenePermission) {
            (runCatching { Anchor.create(session, poseInPerception) }.getOrNull() as? AnchorCreateSuccess)?.anchor
        } else {
            null
        }

        createAndRegisterAnimalNode(
            session = session,
            species = species,
            gltfModel = gltfModel,
            anchor = anchor,
            anchorSpace = null,
            parentEntity = session.scene.activitySpace,
            initialPose = Pose(finalPos, finalRot),
            surfaceLabel = if (anchor != null) "$surfaceLabel (Anchored)" else surfaceLabel,
            dropStartHeightMeters = dropStartHeightMeters
        )
    }

    private fun relocateAnimalNodeToSurfaceOrPose(
        session: Session,
        node: PlacedAnimalRuntimeNode,
        surfaceHit: SurfaceRayHit?,
        fallbackActivityPos: Vector3,
        dropStartHeightMeters: Float = 0f,
        exactActivityPos: Vector3? = null,
        exactActivityRot: Quaternion? = null
    ) {
        if (node.isDisposed) return
        val oldAnchor = node.anchor
        val newAnchor: Anchor?
        val newSurfaceLabel: String
        val anchorPoseInPerception: Pose

        if (surfaceHit != null) {
            val hitInPerception = surfaceHit.hit.hitPose
            val uprightWorldRot = SpatialMath.computeUprightYawRotation(
                hitInPerception.translation,
                latestHeadPoseInPerception.translation,
                extraYawOffsetDeg = 0f
            )
            anchorPoseInPerception = if (surfaceHit.plane.type == PlaneType.VERTICAL) {
                Pose(hitInPerception.translation, uprightWorldRot)
            } else {
                hitInPerception
            }
            newAnchor = (runCatching { surfaceHit.plane.createAnchor(anchorPoseInPerception) }.getOrNull() as? AnchorCreateSuccess)?.anchor
            newSurfaceLabel = surfaceHit.surfaceLabel
        } else {
            anchorPoseInPerception = session.scene.activitySpace.transformPoseTo(
                Pose(exactActivityPos ?: fallbackActivityPos, Quaternion.Identity),
                session.scene.perceptionSpace
            )
            newAnchor = if (hasScenePermission) {
                (runCatching { Anchor.create(session, anchorPoseInPerception) }.getOrNull() as? AnchorCreateSuccess)?.anchor
            } else {
                null
            }
            newSurfaceLabel = if (newAnchor != null) "Room Surface" else "Room Space"
        }

        val activityPose = session.scene.perceptionSpace.transformPoseTo(anchorPoseInPerception, session.scene.activitySpace)
        val headActivity = session.scene.perceptionSpace.transformPoseTo(latestHeadPoseInPerception, session.scene.activitySpace).translation
        val localBasePos = exactActivityPos ?: activityPose.translation
        val localRot = exactActivityRot ?: SpatialMath.computeUprightYawRotation(
            localBasePos,
            headActivity,
            node.species.modelForwardYawOffsetDeg
        )

        node.entity.parent = session.scene.activitySpace
        node.anchor = newAnchor
        node.anchorSpace = null
        node.anchorLastPosInActivity = newAnchor?.state?.value?.takeIf { it.trackingState == TrackingState.TRACKING }?.let { st ->
            runCatching {
                session.scene.perceptionSpace.transformPositionTo(st.pose.translation, session.scene.activitySpace)
            }.getOrNull()
        }
        node.localOffset = localBasePos
        node.localRotation = localRot
        node.roamHomeOffset = localBasePos
        node.roamSurfaceLabel = newSurfaceLabel
        node.activeRoamLeg = null
        node.roamLegProgress = 0f
        node.roamPauseUntilMs = 0L
        node.isInRoamPause = false
        if (dropStartHeightMeters > 0.01f) {
            node.dropStartTimeMs = System.currentTimeMillis()
            node.dropDurationMs = 240L
            node.dropStartHeightMeters = dropStartHeightMeters
        } else {
            node.dropStartHeightMeters = 0f
        }
        val groundYOffset = -node.species.modelBaseCenterRaw.y * node.species.defaultScale * node.currentScaleMultiplier
        val startPos = Vector3(
            localBasePos.x,
            localBasePos.y + groundYOffset + dropStartHeightMeters.coerceAtLeast(0f),
            localBasePos.z
        )
        node.entity.setPose(Pose(startPos, localRot))

        if (oldAnchor !== newAnchor) {
            runCatching { oldAnchor?.detach() }
        }

        _placedAnimals.update { list ->
            list.map {
                if (it.instanceId == node.instanceId) {
                    it.copy(
                        surfaceLabel = newSurfaceLabel,
                        isAnchoredToSurface = newAnchor != null,
                        lastStatusNote = "Relocated to $newSurfaceLabel"
                    )
                } else {
                    it
                }
            }
        }
    }

    private fun createAndRegisterAnimalNode(
        session: Session,
        species: AnimalSpecies,
        gltfModel: GltfModel,
        anchor: Anchor?,
        anchorSpace: AnchorSpace?,
        parentEntity: Entity,
        initialPose: Pose,
        surfaceLabel: String,
        dropStartHeightMeters: Float = 0f
    ) {
        spawnCounter++
        val instanceId = "${species.id}_$spawnCounter"
        val groundYOffset = -species.modelBaseCenterRaw.y * species.defaultScale
        val startPos = Vector3(
            initialPose.translation.x,
            initialPose.translation.y + groundYOffset + if (dropStartHeightMeters > 0.01f) dropStartHeightMeters else 0f,
            initialPose.translation.z
        )

        val entity = GltfModelEntity.create(session, gltfModel).apply {
            parent = parentEntity
            setPose(Pose(startPos, initialPose.rotation))
            setScale(species.defaultScale)
            contentDescription = species.name
        }

        // Attach custom movable component so dragging projects cleanly onto room surfaces/floor
        // without fixed-sphere hovering or stale parent-frame jumps.
        val movable = runCatching {
            MovableComponent.createCustomMovable(
                session = session,
                scaleInZ = false,
                executor = mainExecutor,
                entityMoveListener = object : EntityMoveListener {
                    override fun onMoveStart(
                        entity: Entity,
                        initialInputRay: Ray,
                        initialPose: Pose,
                        initialScale: Float,
                        initialParent: Entity
                    ) {
                        val node = runtimeNodes[instanceId] ?: return
                        node.isBeingSystemMoved = true
                        val startAct = entity.poseInActivitySpace.translation
                        node.dragStartActivityPos = startAct
                        node.dragCurrentActivityPos = startAct
                        node.lastDragSurfaceHit = null
                        node.lastDragSurfaceHitMs = 0L
                        node.dragSamples.clear()
                        _selectedAnimalId.value = instanceId
                    }

                    override fun onMoveUpdate(
                        entity: Entity,
                        currentInputRay: Ray,
                        currentPose: Pose,
                        currentScale: Float
                    ) {
                        val node = runtimeNodes[instanceId] ?: return
                        if (!node.isBeingSystemMoved || node.isDisposed) return
                        val nowMs = System.currentTimeMillis()
                        val parentSpace: ScenePose = (entity.parent as? ScenePose) ?: session.scene.activitySpace
                        val rayOriginAct = parentSpace.transformPositionTo(
                            currentInputRay.origin,
                            session.scene.activitySpace
                        )
                        val rayDirAct = parentSpace.transformDirectionTo(
                            currentInputRay.direction,
                            session.scene.activitySpace
                        ).toNormalized()
                        val rayInActivity = Ray(rayOriginAct, rayDirAct)
                        val arcPosAct = parentSpace.transformPositionTo(
                            currentPose.translation,
                            session.scene.activitySpace
                        )
                        val headInActivity = session.scene.perceptionSpace.transformPoseTo(
                            latestHeadPoseInPerception,
                            session.scene.activitySpace
                        ).translation
                        val allowVert = species.preferredSurface == PreferredSurface.WALL_OR_PERCH ||
                            _surfaceFilter.value == SurfaceFilter.VERTICAL_ONLY
                        val surfaceHit = findSurfaceHitAlongRay(session, rayInActivity, allowVertical = allowVert)
                        val desiredActPos: Vector3
                        if (surfaceHit != null) {
                            node.lastDragSurfaceHit = surfaceHit
                            node.lastDragSurfaceHitMs = nowMs
                            desiredActPos = surfaceHit.poseInActivity.translation
                            reticleEntity?.let { r -> r.setPose(surfaceHit.poseInActivity); r.setEnabled(true) }
                        } else if (rayDirAct.y < -0.09f) {
                            val floorY = getEstimatedFloorYInActivity(session, headInActivity)
                            val floorPos = SpatialMath.intersectRayWithHorizontalPlaneY(rayOriginAct, rayDirAct, floorY)
                            if (floorPos != null) {
                                desiredActPos = floorPos
                                reticleEntity?.let { r -> r.setPose(Pose(floorPos, Quaternion.Identity)); r.setEnabled(true) }
                            } else {
                                desiredActPos = arcPosAct
                                reticleEntity?.setEnabled(false)
                            }
                        } else {
                            desiredActPos = arcPosAct
                            reticleEntity?.setEnabled(false)
                        }

                        node.dragCurrentActivityPos = Vector3.lerp(node.dragCurrentActivityPos, desiredActPos, 0.55f)
                        val uprightYawAct = SpatialMath.computeUprightYawRotation(
                            node.dragCurrentActivityPos,
                            headInActivity,
                            species.modelForwardYawOffsetDeg
                        )
                        node.dragSamples.addLast(
                            SpatialMath.TimedPoseSample(
                                timestampMs = nowMs,
                                position = node.dragCurrentActivityPos,
                                rotation = uprightYawAct,
                                payload = surfaceHit
                            )
                        )
                        while (node.dragSamples.isNotEmpty() && nowMs - node.dragSamples.first().timestampMs > 600L) {
                            node.dragSamples.removeFirst()
                        }
                        val groundOffset = -species.modelBaseCenterRaw.y * species.defaultScale * node.currentScaleMultiplier
                        val targetActPose = Pose(
                            Vector3(
                                node.dragCurrentActivityPos.x,
                                node.dragCurrentActivityPos.y + groundOffset,
                                node.dragCurrentActivityPos.z
                            ),
                            uprightYawAct
                        )
                        val localPose = session.scene.activitySpace.transformPoseTo(targetActPose, parentSpace)
                        entity.setPose(localPose)
                    }

                    override fun onMoveEnd(
                        entity: Entity,
                        finalInputRay: Ray,
                        finalPose: Pose,
                        finalScale: Float,
                        updatedParent: Entity?
                    ) {
                        reticleEntity?.setEnabled(false)
                        val node = runtimeNodes[instanceId] ?: return
                        val nowMs = System.currentTimeMillis()
                        node.isBeingSystemMoved = false
                        node.lastMoveEndMs = nowMs
                        if (node.isDisposed) {
                            node.dragSamples.clear()
                            return
                        }

                        val settled = SpatialMath.selectPreReleasePoseSample(
                            samples = node.dragSamples.toList(),
                            releaseTimeMs = nowMs,
                            lookbackMs = 135L
                        )
                        node.dragSamples.clear()
                        node.lastDragSurfaceHit = null

                        val settledPos = settled?.position ?: node.dragCurrentActivityPos
                        val movedDist = Vector3.distance(node.dragStartActivityPos, settledPos)
                        if (movedDist < 0.04f) {
                            val gOff = -species.modelBaseCenterRaw.y * species.defaultScale * node.currentScaleMultiplier
                            entity.setPose(
                                Pose(
                                    Vector3(node.localOffset.x, node.localOffset.y + gOff, node.localOffset.z),
                                    node.localRotation
                                )
                            )
                            return
                        }

                        val headInActivity = session.scene.perceptionSpace.transformPoseTo(
                            latestHeadPoseInPerception,
                            session.scene.activitySpace
                        ).translation
                        val settledRot = settled?.rotation ?: SpatialMath.computeUprightYawRotation(
                            settledPos,
                            headInActivity,
                            species.modelForwardYawOffsetDeg
                        )
                        val settledHit = settled?.payload?.takeIf {
                            Vector3.distance(it.poseInActivity.translation, settledPos) <= 0.10f
                        }
                        relocateAnimalNodeToSurfaceOrPose(
                            session = session,
                            node = node,
                            surfaceHit = settledHit,
                            fallbackActivityPos = settledPos,
                            dropStartHeightMeters = 0f,
                            exactActivityPos = settledPos,
                            exactActivityRot = settledRot
                        )
                        audioController.playAtEntity(session, entity, AnimalCatalog.PLACE_POP_SOUND_PATH)
                    }
                }
            ).apply {
                // Workaround for SceneCore non-panel affordance visibility (b/490983469)
                size = FloatSize3d(0.35f, 0.35f, 0.35f)
            }.also { entity.addComponent(it) }
        }.getOrNull()

        // Attach InteractableComponent for gaze/controller/hand pinch taps + close-range direct hand hover petting
        val interactable = runCatching {
            InteractableComponent.create(session, mainExecutor) { event ->
                when (event.action) {
                    InputEvent.Action.UP -> {
                        val node = runtimeNodes[instanceId]
                        if (node != null && !node.isBeingSystemMoved && System.currentTimeMillis() - node.lastMoveEndMs > 250L) {
                            triggerAnimalInteraction(instanceId, sourceLabel = "Tapped in 3D space")
                        }
                    }
                    InputEvent.Action.HOVER_ENTER, InputEvent.Action.HOVER_MOVE -> {
                        if (!_isPlacingAnimal.value && event.source == InputEvent.Source.HANDS) {
                            val hitPos = event.hitInfoList.firstOrNull()?.hitPosition
                            if (hitPos != null && Vector3.distance(event.origin, hitPos) <= 0.40f) {
                                handleDirectHoverPetting(session, instanceId, hitPos)
                            }
                        }
                    }
                }
            }.also { entity.addComponent(it) }
        }.getOrNull()

        val initialAnchorActPos = anchor?.state?.value?.takeIf { it.trackingState == TrackingState.TRACKING }?.let { st ->
            runCatching {
                session.scene.perceptionSpace.transformPositionTo(st.pose.translation, session.scene.activitySpace)
            }.getOrNull()
        }

        val node = PlacedAnimalRuntimeNode(
            instanceId = instanceId,
            species = species,
            anchor = anchor,
            anchorSpace = anchorSpace,
            anchorLastPosInActivity = initialAnchorActPos,
            entity = entity,
            movableComponent = movable,
            interactableComponent = interactable,
            localOffset = initialPose.translation,
            localRotation = initialPose.rotation,
            roamHomeOffset = initialPose.translation,
            roamSurfaceLabel = surfaceLabel,
            roamRandom = kotlin.random.Random(
                System.nanoTime() xor (spawnCounter.toLong() * 0x9E3779B97F4A7C15UL.toLong()) xor species.id.hashCode().toLong()
            ),
            dropStartTimeMs = if (dropStartHeightMeters > 0.01f) System.currentTimeMillis() else 0L,
            dropDurationMs = 280L,
            dropStartHeightMeters = dropStartHeightMeters
        )
        runtimeNodes[instanceId] = node

        playMatchingAnimation(entity, species.idleAnimationCandidates, loop = true)

        val uiModel = PlacedAnimalUiModel(
            instanceId = instanceId,
            nickname = "${species.name} #$spawnCounter",
            species = species,
            surfaceLabel = surfaceLabel,
            isAnchoredToSurface = anchor != null,
            lastStatusNote = if (dropStartHeightMeters > 0.01f) "Dropped onto $surfaceLabel" else "Anchored on $surfaceLabel"
        )
        _placedAnimals.update { it + uiModel }
        _selectedAnimalId.value = instanceId

        audioController.playAtEntity(session, entity, AnimalCatalog.PLACE_POP_SOUND_PATH, volume = 0.85f)
        controllerScope.launch {
            delay(180L)
            audioController.playAtEntity(session, entity, species.soundAssetPath, volume = 0.95f)
        }
    }

    fun triggerAnimalInteraction(instanceId: String, sourceLabel: String = "Petted & called!") {
        val ui = _placedAnimals.value.firstOrNull { it.instanceId == instanceId } ?: return
        _selectedAnimalId.value = instanceId

        val node = runtimeNodes[instanceId]
        val nowMs = System.currentTimeMillis()
        if (node != null && !node.isDisposed) {
            if (ui.behavior != AnimalBehavior.TRICK) {
                node.previousBehaviorBeforeTrick = ui.behavior
            }
            node.trickStartTimeMs = nowMs
            node.trickEndTimeMs = nowMs + 1000L
            playMatchingAnimation(node.entity, ui.species.activeAnimationCandidates, loop = false)
            audioController.playAtEntity(activeSession, node.entity, ui.species.soundAssetPath, volume = 1.0f)
        } else {
            audioController.playAtEntity(null, null, ui.species.soundAssetPath, volume = 1.0f)
        }

        _placedAnimals.update { list ->
            list.map {
                if (it.instanceId == instanceId) {
                    it.copy(
                        behavior = AnimalBehavior.TRICK,
                        happinessPercent = (it.happinessPercent + 12).coerceAtMost(100),
                        interactionCount = it.interactionCount + 1,
                        lastStatusNote = sourceLabel
                    )
                } else {
                    it
                }
            }
        }
    }

    fun feedSelectedAnimal(instanceId: String) {
        val ui = _placedAnimals.value.firstOrNull { it.instanceId == instanceId } ?: return
        triggerAnimalInteraction(instanceId, sourceLabel = "Fed tasty treat (+18% bond)")
        _placedAnimals.update { list ->
            list.map {
                if (it.instanceId == instanceId) {
                    it.copy(happinessPercent = (it.happinessPercent + 18).coerceAtMost(100))
                } else {
                    it
                }
            }
        }
    }

    fun setAnimalBehavior(instanceId: String, behavior: AnimalBehavior) {
        val node = runtimeNodes[instanceId]
        val ui = _placedAnimals.value.firstOrNull { it.instanceId == instanceId } ?: return

        if (behavior == AnimalBehavior.TRICK) {
            triggerAnimalInteraction(instanceId, sourceLabel = "Performing joyful trick!")
            return
        }

        if (node != null && !node.isDisposed) {
            if (behavior == AnimalBehavior.ROAMING) {
                node.roamPauseUntilMs = 0L
                node.isInRoamPause = false
                node.roamLegProgress = 0f
                node.activeRoamLeg = sampleNextRoamLegForNode(activeSession, node)
            }
            val candidates = when (behavior) {
                AnimalBehavior.ROAMING -> ui.species.roamAnimationCandidates
                AnimalBehavior.LOOK_AT_USER, AnimalBehavior.IDLE -> ui.species.idleAnimationCandidates
                AnimalBehavior.TRICK -> ui.species.activeAnimationCandidates
            }
            playMatchingAnimation(node.entity, candidates, loop = true)
        }

        _placedAnimals.update { list ->
            list.map {
                if (it.instanceId == instanceId) {
                    it.copy(
                        behavior = behavior,
                        lastStatusNote = "Behavior: ${behavior.label}"
                    )
                } else {
                    it
                }
            }
        }
    }

    fun toggleAnimalRoam(instanceId: String) {
        val current = _placedAnimals.value.firstOrNull { it.instanceId == instanceId }?.behavior ?: return
        val next = if (current == AnimalBehavior.ROAMING) AnimalBehavior.IDLE else AnimalBehavior.ROAMING
        setAnimalBehavior(instanceId, next)
    }

    fun setAnimalScale(instanceId: String, scaleMultiplier: Float) {
        val ui = _placedAnimals.value.firstOrNull { it.instanceId == instanceId } ?: return
        val clamped = scaleMultiplier.coerceIn(ui.species.minScaleMultiplier, ui.species.maxScaleMultiplier)
        runtimeNodes[instanceId]?.let { node ->
            if (!node.isDisposed) {
                node.currentScaleMultiplier = clamped
                node.entity.setScale(ui.species.defaultScale * clamped)
            }
        }
        if (zoomTargetId == instanceId) {
            zoomCurrentSmoothedScale = clamped
            zoomBaseScaleMultiplier = clamped
            zoomNeedsRebaselineOnResume = true
        }
        _placedAnimals.update { list ->
            list.map {
                if (it.instanceId == instanceId) {
                    it.copy(
                        scaleMultiplier = clamped,
                        lastStatusNote = "Scaled to ${"%.1f".format(clamped)}x"
                    )
                } else {
                    it
                }
            }
        }
    }

    fun setCoatVariant(instanceId: String, variant: CoatVariant) {
        val node = runtimeNodes[instanceId]
        val session = activeSession
        _placedAnimals.update { list ->
            list.map {
                if (it.instanceId == instanceId) {
                    it.copy(coatVariant = variant, lastStatusNote = "Coat: ${variant.label}")
                } else {
                    it
                }
            }
        }
        if (node == null || session == null || node.isDisposed) return

        controllerScope.launch {
            node.overrideMaterial?.let { prev ->
                runCatching { prev.close() }
                node.overrideMaterial = null
            }
            if (variant == CoatVariant.NATURAL) {
                node.entity.nodes.forEach { gltfNode ->
                    runCatching { gltfNode.clearMaterialOverride() }
                }
                return@launch
            }

            val material = runCatching {
                KhronosPbrMaterial.create(session, AlphaMode.OPAQUE).apply {
                    when (variant) {
                        CoatVariant.ARCTIC_SNOW -> {
                            setBaseColorFactor(Vector4(0.92f, 0.96f, 1.0f, 1.0f))
                            setMetallicFactor(0.05f)
                            setRoughnessFactor(0.35f)
                        }
                        CoatVariant.SOLAR_GOLD -> {
                            setBaseColorFactor(Vector4(1.0f, 0.80f, 0.24f, 1.0f))
                            setMetallicFactor(0.75f)
                            setRoughnessFactor(0.22f)
                        }
                        CoatVariant.AURA_BIOLUMINESCENT -> {
                            setBaseColorFactor(Vector4(0.18f, 0.90f, 0.96f, 1.0f))
                            setMetallicFactor(0.15f)
                            setRoughnessFactor(0.28f)
                            setEmissiveFactor(Vector3(0.12f, 0.72f, 0.92f))
                        }
                        CoatVariant.NATURAL -> Unit
                    }
                }
            }.getOrNull() ?: return@launch

            node.overrideMaterial = material
            // Some nodes (armatures/root joints) have no mesh and throw if overridden; wrap per-node
            node.entity.nodes.forEach { gltfNode ->
                runCatching { gltfNode.setMaterialOverride(material) }
            }
        }
    }

    fun moveAnimalToReticle(instanceId: String) {
        val node = runtimeNodes[instanceId] ?: return
        val session = activeSession ?: return
        val hit = latestHitResult ?: return
        val plane = latestHitPlane ?: return
        if (node.isDisposed) return

        val label = formatPlaneLabel(plane.state.value.label, plane.type)
        val hitPoseInActivity = session.scene.perceptionSpace.transformPoseTo(
            hit.hitPose,
            session.scene.activitySpace
        )
        relocateAnimalNodeToSurfaceOrPose(
            session = session,
            node = node,
            surfaceHit = SurfaceRayHit(hit, plane, label, hitPoseInActivity),
            fallbackActivityPos = hitPoseInActivity.translation,
            dropStartHeightMeters = 0f
        )
        audioController.playAtEntity(session, node.entity, AnimalCatalog.PLACE_POP_SOUND_PATH)
    }

    fun applyBehaviorToAll(behavior: AnimalBehavior) {
        _placedAnimals.value.forEach { setAnimalBehavior(it.instanceId, behavior) }
    }

    fun removeAnimal(instanceId: String) {
        val node = runtimeNodes.remove(instanceId)
        node?.let { disposeSingleRuntimeNode(it) }
        _placedAnimals.update { list -> list.filterNot { it.instanceId == instanceId } }
        if (_selectedAnimalId.value == instanceId) {
            _selectedAnimalId.value = _placedAnimals.value.lastOrNull()?.instanceId
        }
    }

    fun clearRoom() {
        disposeRuntimeEntitiesOnly()
        _placedAnimals.value = emptyList()
        _selectedAnimalId.value = null
    }

    private fun playMatchingAnimation(
        entity: GltfModelEntity,
        candidates: List<String>,
        loop: Boolean,
        speed: Float = 1.0f
    ) {
        val anims = entity.getAnimations()
        if (anims.isEmpty()) return
        val match = candidates.firstNotNullOfOrNull { desired ->
            anims.firstOrNull { it.name.equals(desired, ignoreCase = true) }
        } ?: anims.first()
        runCatching {
            anims.forEach { anim -> runCatching { anim.stop() } }
            match.start(GltfAnimationStartOptions(shouldLoop = loop, speed = speed))
        }
    }

    private fun formatPlaneLabel(label: PlaneLabel, type: PlaneType): String {
        return when (label) {
            PlaneLabel.TABLE -> "Table"
            PlaneLabel.FLOOR -> "Floor"
            PlaneLabel.WALL -> "Wall"
            PlaneLabel.CEILING -> "Ceiling"
            else -> if (type == PlaneType.VERTICAL) "Vertical Surface" else "Flat Surface"
        }
    }

    private fun clearReticle() {
        stopPlacementCaptureAndPreview()
        reticleEntity?.let { r ->
            runCatching {
                r.getAnimations().forEach { anim -> runCatching { anim.stop() } }
                r.setEnabled(false)
                r.parent = null
            }
        }
        reticleEntity = null
        previewEntity?.let { p ->
            runCatching {
                p.getAnimations().forEach { anim -> runCatching { anim.stop() } }
                p.setEnabled(false)
                p.parent = null
            }
        }
        previewEntity = null
        previewSpeciesId = null
        leftHandOrbEntity?.let { orb ->
            runCatching {
                orb.setEnabled(false)
                orb.parent = null
            }
        }
        leftHandOrbEntity = null
        rightHandOrbEntity?.let { orb ->
            runCatching {
                orb.setEnabled(false)
                orb.parent = null
            }
        }
        rightHandOrbEntity = null
        petHeartEffects.forEach { effect ->
            runCatching {
                effect.active = false
                effect.entity.getAnimations().forEach { anim -> runCatching { anim.stop() } }
                effect.entity.setEnabled(false)
                effect.entity.parent = null
            }
        }
        petHeartEffects.clear()
        shelfInitJob?.cancel()
        shelfInitJob = null
        shelfAnchorEntity = null
        activeShelfMoveSpeciesId = null
        carriedShelfAnimal?.let { carried ->
            runCatching {
                carried.entity.getAnimations().forEach { anim -> runCatching { anim.stop() } }
                carried.entity.setEnabled(false)
                carried.entity.parent = null
            }
        }
        carriedShelfAnimal = null
        shelfRackEntity?.let { rack ->
            runCatching {
                rack.setEnabled(false)
                rack.parent = null
            }
        }
        shelfRackEntity = null
        shelfAnimalSlots.forEach { slot ->
            runCatching {
                slot.entity.getAnimations().forEach { anim -> runCatching { anim.stop() } }
                slot.entity.setEnabled(false)
                slot.entity.parent = null
            }
        }
        shelfAnimalSlots.clear()
        _activeShelfStatus.value = null
        _highlightedShelfSpeciesId.value = null
    }

    private fun disposeSingleRuntimeNode(node: PlacedAnimalRuntimeNode) {
        if (node.isDisposed) return
        node.isDisposed = true
        runCatching {
            node.entity.getAnimations().forEach { anim -> runCatching { anim.stop() } }
            node.entity.nodes.forEach { n -> runCatching { n.clearMaterialOverride() } }
            node.entity.setEnabled(false)
            node.entity.parent = null
            node.overrideMaterial?.close()
            // Never set AnchorSpace.parent = null (throws UnsupportedOperationException); detach anchor directly.
            node.anchorSpace = null
            node.anchor?.detach()
            node.anchor = null
        }
    }

    private fun disposeRuntimeEntitiesOnly() {
        runtimeNodes.values.forEach { disposeSingleRuntimeNode(it) }
        runtimeNodes.clear()
        sculptHands.clear()
        sculptTargetId = null
        sculptSmoothedScaleMultiplier = 1.0f
        sculptSamples.clear()
        zoomTargetId = null
        zoomNeedsRebaselineOnResume = false
        zoomLastActiveBothPinchMs = 0L
        bothPinchingSinceMs = 0L
        lastScaleUiSyncMs = 0L
        suppressSingleHandUntilBothOpen = false
        downLockedPreviewPosInActivity = null
        downLockedPreviewRotInActivity = null
        latestTrackedFloorYInActivity = null
        _activeZoomStatus.value = null
        _activePetStatus.value = null
        activePetStatusUntilMs = 0L
        leftHandState.hasFilterSeed = false
        leftHandState.activePettingAnimalId = null
        leftHandState.lastPetContactPoint = null
        leftHandState.strokeDistanceAccumMeters = 0f
        rightHandState.hasFilterSeed = false
        rightHandState.activePettingAnimalId = null
        rightHandState.lastPetContactPoint = null
        rightHandState.strokeDistanceAccumMeters = 0f
    }

    fun close() {
        detachSession()
        modelCache.values.forEach { runCatching { it.close() } }
        modelCache.clear()
        audioController.close()
        controllerScope.cancel()
    }

    private companion object {
        const val TAG = "XrMenagerieController"
        val TOUCH_JOINT_TYPES = listOf(
            HandJointType.MIDDLE_TIP,
            HandJointType.RING_TIP,
            HandJointType.LITTLE_TIP,
            HandJointType.INDEX_DISTAL,
            HandJointType.MIDDLE_DISTAL,
            HandJointType.RING_DISTAL
        )
    }
}
