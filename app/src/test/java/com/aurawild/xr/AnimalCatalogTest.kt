package com.aurawild.xr

import com.aurawild.xr.model.AnimalCatalog
import com.aurawild.xr.model.HabitatCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimalCatalogTest {

    @Test
    fun catalogHasSevenUniqueSpeciesWithCalibratedDefaults() {
        val species = AnimalCatalog.allSpecies
        assertEquals(7, species.size)
        assertEquals(7, species.map { it.id }.distinct().size)

        species.forEach { animal ->
            assertTrue("${animal.name} defaultScale must be positive", animal.defaultScale > 0f)
            assertTrue("${animal.name} shelfUnitScale must be positive", animal.shelfUnitScale > 0f)
            assertTrue("${animal.name} roamSpeedMetersPerSec must be positive", animal.roamSpeedMetersPerSec > 0f)
            assertTrue(animal.minScaleMultiplier < 1.0f)
            assertTrue("${animal.name} maxScaleMultiplier must allow scaling up to 5x", animal.maxScaleMultiplier >= 5.0f)
            assertTrue(animal.assetPath.startsWith("models/"))
            assertTrue(animal.assetPath.endsWith(".glb"))
            assertTrue(animal.soundAssetPath.startsWith("sounds/"))
            assertTrue(animal.soundAssetPath.endsWith(".wav"))
            assertTrue(animal.idleAnimationCandidates.isNotEmpty())
            assertTrue(animal.activeAnimationCandidates.isNotEmpty())
            assertTrue(animal.roamAnimationCandidates.isNotEmpty())
            assertTrue(animal.funFact.isNotBlank())
        }
    }

    @Test
    fun habitatFilterMatchesExpectedSpecies() {
        assertEquals(7, AnimalCatalog.filterByHabitat(HabitatCategory.ALL).size)

        val aquatic = AnimalCatalog.filterByHabitat(HabitatCategory.AQUATIC)
        assertEquals(listOf("duck", "turtle"), aquatic.map { it.id })

        val forest = AnimalCatalog.filterByHabitat(HabitatCategory.FOREST)
        assertEquals(listOf("fox"), forest.map { it.id })

        val tech = AnimalCatalog.filterByHabitat(HabitatCategory.TECH)
        assertEquals(listOf("android_bot"), tech.map { it.id })

        val searchFox = AnimalCatalog.filterByHabitat(HabitatCategory.ALL, "vulpes")
        assertEquals(1, searchFox.size)
        assertNotNull(AnimalCatalog.findById("elephant"))
        assertNotNull(AnimalCatalog.findById("android_bot"))
    }

    @Test
    fun shelfDisplayScalesDoNotOverlapAcrossAdjacentSlots() {
        val species = AnimalCatalog.allSpecies
        assertEquals(7, species.size)

        fun halfWidthXUnit(slotIdx: Int): Float {
            val s = species[slotIdx]
            val ratio = s.shelfUnitScale / s.defaultScale
            val yawRad = Math.toRadians((s.modelForwardYawOffsetDeg + s.shelfDisplayYawOffsetDeg).toDouble())
            val c = kotlin.math.abs(kotlin.math.cos(yawRad)).toFloat()
            val sn = kotlin.math.abs(kotlin.math.sin(yawRad)).toFloat()
            return (c * s.touchBoundsHalfExtentsMeters.x + sn * s.touchBoundsHalfExtentsMeters.z) * ratio
        }

        val rows = listOf(
            0 to listOf(0 to -0.32f, 1 to 0.0f, 2 to 0.32f),
            1 to listOf(3 to -0.375f, 4 to -0.125f, 5 to 0.125f, 6 to 0.375f)
        )

        for ((rowIdx, slots) in rows) {
            for ((slotIdx, cx) in slots) {
                val hw = halfWidthXUnit(slotIdx)
                assertTrue(
                    "${species[slotIdx].id} extends past left post on shelf row $rowIdx (${cx - hw})",
                    cx - hw >= -0.476f
                )
                assertTrue(
                    "${species[slotIdx].id} extends past right post on shelf row $rowIdx (${cx + hw})",
                    cx + hw <= 0.476f
                )
            }
            for (i in 0 until slots.size - 1) {
                val (leftIdx, leftCx) = slots[i]
                val (rightIdx, rightCx) = slots[i + 1]
                val leftRightEdge = leftCx + halfWidthXUnit(leftIdx)
                val rightLeftEdge = rightCx - halfWidthXUnit(rightIdx)
                assertTrue(
                    "${species[leftIdx].id} and ${species[rightIdx].id} overlap on shelf row $rowIdx ($leftRightEdge >= $rightLeftEdge)",
                    leftRightEdge < rightLeftEdge
                )
            }
        }
    }
}
