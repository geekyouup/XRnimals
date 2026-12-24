package com.aurawild.xr.model

import androidx.xr.runtime.math.Vector3

enum class HabitatCategory(val label: String) {
    ALL("All"),
    FOREST("Forest"),
    SAVANNA("Savanna"),
    TROPICAL("Tropical"),
    AQUATIC("Aquatic"),
    MEADOW("Meadow"),
    TECH("Tech Lab")
}

enum class PreferredSurface(val badge: String) {
    TABLE_PREFERRED("Table / Desk"),
    FLOOR_PREFERRED("Floor / Rug"),
    WALL_OR_PERCH("Perch / Table"),
    HORIZONTAL_ANY("Any Flat Surface")
}

enum class AnimalBehavior(val label: String) {
    IDLE("Idle"),
    ROAMING("Roam Surface"),
    LOOK_AT_USER("Look at Me"),
    TRICK("Play Trick")
}

enum class CoatVariant(val label: String) {
    NATURAL("Natural"),
    ARCTIC_SNOW("Arctic Snow"),
    SOLAR_GOLD("Solar Gold"),
    AURA_BIOLUMINESCENT("Aura Glow")
}

enum class InteractionMode(val label: String, val hint: String) {
    AIM_AND_PLACE(
        label = "Aim & Place",
        hint = "Gaze at any table, floor, or wall to lock reticle, then Place or Air-Pinch."
    ),
    INTERACT_AND_PET(
        label = "Interact & Pet",
        hint = "Tap animals or reach an open hand close to pet, call, and trigger tricks."
    ),
    HAND_SCULPT(
        label = "Hand Sculpt",
        hint = "Pinch with 1 hand to move; pinch with 2 hands to resize & rotate upright."
    )
}

enum class SurfaceFilter(val label: String) {
    ALL_SURFACES("All Surfaces"),
    HORIZONTAL_ONLY("Tables & Floors"),
    VERTICAL_ONLY("Walls")
}

data class AnimalSpecies(
    val id: String,
    val name: String,
    val speciesLatin: String,
    val habitat: HabitatCategory,
    val assetPath: String,
    val soundAssetPath: String,
    val defaultScale: Float,
    val minScaleMultiplier: Float = 0.25f,
    val maxScaleMultiplier: Float = 5.0f,
    val roamSpeedMetersPerSec: Float = 0.20f,
    val modelForwardYawOffsetDeg: Float = 0f,
    val touchBoundsCenterMeters: Vector3,
    val touchBoundsHalfExtentsMeters: Vector3,
    val shelfUnitScale: Float,
    val shelfDisplayYawOffsetDeg: Float,
    val modelBaseCenterRaw: Vector3,
    val approxSizeLabel: String,
    val preferredSurface: PreferredSurface,
    val idleAnimationCandidates: List<String>,
    val activeAnimationCandidates: List<String>,
    val roamAnimationCandidates: List<String>,
    val funFact: String,
    val emojiBadge: String,
    val accentColorHex: Long
)

object AnimalCatalog {
    const val RETICLE_ASSET_PATH = "models/reticle.glb"
    const val SHELF_PLANK_ASSET_PATH = "models/shelf_plank.glb"
    const val PET_HEART_ASSET_PATH = "models/pet_heart.glb"
    const val HAND_TOUCH_ORB_ASSET_PATH = "models/hand_touch_orb.glb"
    const val PLACE_POP_SOUND_PATH = "sounds/place_pop.wav"
    const val PET_CHIME_SOUND_PATH = "sounds/pet_purr_chime.wav"

    val allSpecies: List<AnimalSpecies> = listOf(
        AnimalSpecies(
            id = "fox",
            name = "Red Fox",
            speciesLatin = "Vulpes vulpes",
            habitat = HabitatCategory.FOREST,
            assetPath = "models/fox.glb",
            soundAssetPath = "sounds/fox_yip.wav",
            // ~35% smaller starting room scale (~23 cm tall)
            defaultScale = 0.002925f,
            roamSpeedMetersPerSec = 0.26f,
            touchBoundsCenterMeters = Vector3(0f, 0.115f, -0.031f),
            touchBoundsHalfExtentsMeters = Vector3(0.055f, 0.116f, 0.226f),
            shelfUnitScale = 0.00240f,
            shelfDisplayYawOffsetDeg = 18f,
            modelBaseCenterRaw = Vector3(0f, -0.12f, -10.74f),
            approxSizeLabel = "23 cm tall",
            preferredSurface = PreferredSurface.FLOOR_PREFERRED,
            idleAnimationCandidates = listOf("Survey", "Idle"),
            activeAnimationCandidates = listOf("Run", "Survey", "Interact"),
            roamAnimationCandidates = listOf("Walk", "Run"),
            funFact = "Red foxes sense the Earth's magnetic field to pounce with pinpoint precision.",
            emojiBadge = "🦊",
            accentColorHex = 0xFFFB923C
        ),
        AnimalSpecies(
            id = "duck",
            name = "Sunny Duck",
            speciesLatin = "Anas platyrhynchos",
            habitat = HabitatCategory.AQUATIC,
            assetPath = "models/duck.glb",
            soundAssetPath = "sounds/duck_quack.wav",
            // ~35% smaller starting room scale (~16 cm tall)
            defaultScale = 0.104f,
            roamSpeedMetersPerSec = 0.18f,
            modelForwardYawOffsetDeg = -90f,
            touchBoundsCenterMeters = Vector3(0.014f, 0.090f, -0.004f),
            touchBoundsHalfExtentsMeters = Vector3(0.086f, 0.080f, 0.060f),
            shelfUnitScale = 0.114f,
            shelfDisplayYawOffsetDeg = 10f,
            modelBaseCenterRaw = Vector3(0.1344f, 0.0993f, -0.0370f),
            approxSizeLabel = "16 cm tall",
            preferredSurface = PreferredSurface.TABLE_PREFERRED,
            idleAnimationCandidates = listOf("Idle"),
            activeAnimationCandidates = listOf("Interact", "Idle"),
            roamAnimationCandidates = listOf("Roam", "Walk"),
            funFact = "A duck's waterproof plumage traps warm air pockets so water beads right off.",
            emojiBadge = "🦆",
            accentColorHex = 0xFFFACC15
        ),
        AnimalSpecies(
            id = "elephant",
            name = "Savanna Elephant",
            speciesLatin = "Loxodonta africana",
            habitat = HabitatCategory.SAVANNA,
            assetPath = "models/elephant.glb",
            soundAssetPath = "sounds/elephant_trumpet.wav",
            defaultScale = 0.533f,
            roamSpeedMetersPerSec = 0.15f,
            touchBoundsCenterMeters = Vector3(0f, 0.128f, 0.039f),
            touchBoundsHalfExtentsMeters = Vector3(0.136f, 0.128f, 0.171f),
            shelfUnitScale = 0.400f,
            shelfDisplayYawOffsetDeg = -18f,
            modelBaseCenterRaw = Vector3(0f, 0f, 0.073f),
            approxSizeLabel = "30 cm tall",
            preferredSurface = PreferredSurface.FLOOR_PREFERRED,
            idleAnimationCandidates = listOf("Idle"),
            activeAnimationCandidates = listOf("Interact", "Idle"),
            roamAnimationCandidates = listOf("Roam", "Idle"),
            funFact = "An elephant's trunk packs over 40,000 muscles and can lift a single blade of grass.",
            emojiBadge = "🐘",
            accentColorHex = 0xFF60A5FA
        ),
        AnimalSpecies(
            id = "parrot",
            name = "Scarlet Macaw",
            speciesLatin = "Ara macao",
            habitat = HabitatCategory.TROPICAL,
            assetPath = "models/parrot.glb",
            soundAssetPath = "sounds/parrot_chirp.wav",
            defaultScale = 0.533f,
            roamSpeedMetersPerSec = 0.21f,
            touchBoundsCenterMeters = Vector3(0f, 0.090f, -0.017f),
            touchBoundsHalfExtentsMeters = Vector3(0.055f, 0.090f, 0.079f),
            shelfUnitScale = 0.62f,
            shelfDisplayYawOffsetDeg = 16f,
            modelBaseCenterRaw = Vector3(0f, 0f, -0.032f),
            approxSizeLabel = "22 cm tall",
            preferredSurface = PreferredSurface.WALL_OR_PERCH,
            idleAnimationCandidates = listOf("Idle"),
            activeAnimationCandidates = listOf("Interact", "Idle"),
            roamAnimationCandidates = listOf("Roam", "Interact"),
            funFact = "Scarlet macaws form lifelong bonds and can mimic complex rhythms and calls.",
            emojiBadge = "🦜",
            accentColorHex = 0xFFF43F5E
        ),
        AnimalSpecies(
            id = "turtle",
            name = "Emerald Sea Turtle",
            speciesLatin = "Chelonia mydas",
            habitat = HabitatCategory.AQUATIC,
            assetPath = "models/turtle.glb",
            soundAssetPath = "sounds/turtle_splash.wav",
            defaultScale = 0.6175f,
            roamSpeedMetersPerSec = 0.12f,
            touchBoundsCenterMeters = Vector3(0f, 0.048f, 0.018f),
            touchBoundsHalfExtentsMeters = Vector3(0.112f, 0.048f, 0.130f),
            shelfUnitScale = 0.46f,
            shelfDisplayYawOffsetDeg = 6f,
            modelBaseCenterRaw = Vector3(0f, -0.004f, 0.029f),
            approxSizeLabel = "20 cm long",
            preferredSurface = PreferredSurface.TABLE_PREFERRED,
            idleAnimationCandidates = listOf("Idle"),
            activeAnimationCandidates = listOf("Interact", "Idle"),
            roamAnimationCandidates = listOf("Roam", "Interact"),
            funFact = "Sea turtles navigate across entire oceans back to the exact beach where they hatched.",
            emojiBadge = "🐢",
            accentColorHex = 0xFF34D399
        ),
        AnimalSpecies(
            id = "bunny",
            name = "Meadow Lop Bunny",
            speciesLatin = "Oryctolagus cuniculus",
            habitat = HabitatCategory.MEADOW,
            assetPath = "models/bunny.glb",
            soundAssetPath = "sounds/bunny_hop.wav",
            defaultScale = 0.7475f,
            roamSpeedMetersPerSec = 0.24f,
            touchBoundsCenterMeters = Vector3(0f, 0.116f, 0.007f),
            touchBoundsHalfExtentsMeters = Vector3(0.062f, 0.118f, 0.107f),
            shelfUnitScale = 0.65f,
            shelfDisplayYawOffsetDeg = -16f,
            modelBaseCenterRaw = Vector3(0f, -0.002f, 0.010f),
            approxSizeLabel = "14 cm tall",
            preferredSurface = PreferredSurface.HORIZONTAL_ANY,
            idleAnimationCandidates = listOf("Idle"),
            activeAnimationCandidates = listOf("Interact", "Idle"),
            roamAnimationCandidates = listOf("Roam", "Interact"),
            funFact = "When bunnies feel pure joy, they leap and twist mid-air in a move called a binky!",
            emojiBadge = "🐰",
            accentColorHex = 0xFFF472B6
        ),
        AnimalSpecies(
            id = "android_bot",
            name = "Android Bot",
            speciesLatin = "Androidus googlei",
            habitat = HabitatCategory.TECH,
            assetPath = "models/android_bot.glb",
            soundAssetPath = "sounds/android_beep.wav",
            defaultScale = 0.60f,
            roamSpeedMetersPerSec = 0.22f,
            touchBoundsCenterMeters = Vector3(0f, 0.103f, 0f),
            touchBoundsHalfExtentsMeters = Vector3(0.080f, 0.103f, 0.056f),
            shelfUnitScale = 0.54f,
            shelfDisplayYawOffsetDeg = -18f,
            modelBaseCenterRaw = Vector3.Zero,
            approxSizeLabel = "21 cm tall",
            preferredSurface = PreferredSurface.HORIZONTAL_ANY,
            idleAnimationCandidates = listOf("Idle"),
            activeAnimationCandidates = listOf("Interact", "Idle"),
            roamAnimationCandidates = listOf("Roam", "Interact"),
            funFact = "Google's green Android bot—affectionately nicknamed Bugdroid—is open-source and loves waving hello in XR!",
            emojiBadge = "🤖",
            accentColorHex = 0xFF3DDC84
        )
    )

    fun filterByHabitat(category: HabitatCategory, searchQuery: String = ""): List<AnimalSpecies> {
        val trimmed = searchQuery.trim().lowercase()
        return allSpecies.filter { species ->
            val matchesHabitat = category == HabitatCategory.ALL || species.habitat == category
            val matchesQuery = trimmed.isEmpty() ||
                species.name.lowercase().contains(trimmed) ||
                species.habitat.label.lowercase().contains(trimmed) ||
                species.speciesLatin.lowercase().contains(trimmed)
            matchesHabitat && matchesQuery
        }
    }

    fun findById(id: String): AnimalSpecies? = allSpecies.firstOrNull { it.id == id }
}
