package com.aurawild.xr.model

data class PlacedAnimalUiModel(
    val instanceId: String,
    val nickname: String,
    val species: AnimalSpecies,
    val surfaceLabel: String,
    val scaleMultiplier: Float = 1.0f,
    val behavior: AnimalBehavior = AnimalBehavior.IDLE,
    val coatVariant: CoatVariant = CoatVariant.NATURAL,
    val happinessPercent: Int = 72,
    val interactionCount: Int = 0,
    val isAnchoredToSurface: Boolean = false,
    val lastStatusNote: String = "Settled comfortably"
)

data class RoomPerceptionSummary(
    val hasScenePermission: Boolean = false,
    val hasHandPermission: Boolean = false,
    val isSessionConfigured: Boolean = false,
    val tableCount: Int = 0,
    val floorCount: Int = 0,
    val wallCount: Int = 0,
    val otherSurfaceCount: Int = 0,
    val leftHandTracked: Boolean = false,
    val rightHandTracked: Boolean = false,
    val leftPinching: Boolean = false,
    val rightPinching: Boolean = false,
    val hasSurfaceHit: Boolean = false,
    val targetedSurfaceLabel: String = "Scanning Room...",
    val targetedDistanceMeters: Float? = null,
    val statusBanner: String = "Look around slowly to detect tables, floors, and walls."
) {
    val totalSurfaceCount: Int
        get() = tableCount + floorCount + wallCount + otherSurfaceCount
}
