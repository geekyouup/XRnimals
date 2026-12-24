package com.aurawild.xr

import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import com.aurawild.xr.spatial.SpatialMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SpatialMathTest {

    @Test
    fun pinchHysteresisPreventsBoundaryFlicker() {
        // Not pinching -> requires < 0.032m to start
        assertFalse(SpatialMath.evaluatePinch(wasPinching = false, gapMeters = 0.038f))
        assertTrue(SpatialMath.evaluatePinch(wasPinching = false, gapMeters = 0.029f))

        // Already pinching -> remains true until >= 0.052m
        assertTrue(SpatialMath.evaluatePinch(wasPinching = true, gapMeters = 0.047f))
        assertFalse(SpatialMath.evaluatePinch(wasPinching = true, gapMeters = 0.055f))
    }

    @Test
    fun interactionRadiusScalesWithAnimalSize() {
        val hand = Vector3(0.25f, 0f, 0f)
        val animal = Vector3(0f, 0f, 0f)

        // At 1.0x (default 0.18m reach), 0.25m is out of petting reach
        assertFalse(SpatialMath.isWithinInteractionRadius(hand, animal, scaleMultiplier = 1.0f))
        // At 1.8x (0.324m reach), 0.25m is comfortably within petting reach
        assertTrue(SpatialMath.isWithinInteractionRadius(hand, animal, scaleMultiplier = 1.8f))
    }

    @Test
    fun uprightYawRotationFacesTargetWithoutPitchOrRoll() {
        val origin = Vector3(0f, 0f, 0f)
        val targets = listOf(
            Vector3(0f, 1.5f, 2f),   // +Z
            Vector3(2f, -0.5f, 0f),  // +X
            Vector3(0f, 0.8f, -2f),  // -Z
            Vector3(-2f, 0.2f, 0f)   // -X
        )
        targets.forEach { target ->
            val rot = SpatialMath.computeUprightYawRotation(origin, target)
            // Rotating Vector3.Up by a pure yaw rotation must keep Vector3.Up unchanged
            val rotatedUp = rot * Vector3.Up
            assertEquals(0f, rotatedUp.x, 1e-4f)
            assertEquals(1f, rotatedUp.y, 1e-4f)
            assertEquals(0f, rotatedUp.z, 1e-4f)

            // Forward (+Z) rotated by rot should align with horizontal (dx, 0, dz)
            val rotatedForward = rot * Vector3.Backward // Vector3(0,0,1)
            val expectedDir = Vector3(target.x, 0f, target.z).toNormalized()
            assertEquals(expectedDir.x, rotatedForward.x, 1e-3f)
            assertEquals(0f, rotatedForward.y, 1e-3f)
            assertEquals(expectedDir.z, rotatedForward.z, 1e-3f)
        }

        // Degenerate zero horizontal offset returns identity
        val degenerate = SpatialMath.computeUprightYawRotation(origin, Vector3(0f, 3f, 0f))
        assertEquals(Quaternion.Identity.w, degenerate.w, 1e-4f)
    }

    @Test
    fun twoHandScaleAndYawTwistComputeAccurately() {
        val scaled = SpatialMath.computeTwoHandScale(
            baseScale = 1.0f,
            baseHandDistance = 0.20f,
            currentHandDistance = 0.40f,
            minScale = 0.35f,
            maxScale = 3.0f
        )
        assertEquals(2.0f, scaled, 1e-4f)

        val clamped = SpatialMath.computeTwoHandScale(
            baseScale = 2.0f,
            baseHandDistance = 0.15f,
            currentHandDistance = 0.60f,
            minScale = 0.35f,
            maxScale = 3.0f
        )
        assertEquals(3.0f, clamped, 1e-4f)

        // Turning hands 90 degrees horizontally even with vertical height difference stays clean yaw
        val baseVec = Vector3(0.30f, 0.0f, 0.0f)
        val rotatedVec = Vector3(0.0f, 0.15f, -0.30f)
        val deltaDeg = SpatialMath.computeTwoHandYawDeltaDegrees(baseVec, rotatedVec)
        assertEquals(90f, abs(deltaDeg), 0.1f)
    }

    @Test
    fun roamStepAndTrickBounceStayWithinBounds() {
        var pos = Vector3.Zero
        val target = Vector3(0.50f, 0f, 0.50f) // exceeds maxRadius 0.28m
        repeat(20) {
            pos = SpatialMath.stepSurfaceRoamOffset(pos, target, speedMetersPerSec = 0.2f, deltaSec = 0.05f, maxRadiusMeters = 0.28f).first
        }
        val radius = kotlin.math.sqrt(pos.x * pos.x + pos.z * pos.z)
        assertTrue("Roam radius $radius exceeded 0.28m", radius <= 0.281f)

        assertEquals(0f, SpatialMath.computeTrickBounceHeight(-0.1f), 1e-5f)
        assertEquals(0f, SpatialMath.computeTrickBounceHeight(1.2f), 1e-5f)
        val midHop = SpatialMath.computeTrickBounceHeight(0.225f, durationSec = 0.9f, peakMeters = 0.14f)
        assertTrue(midHop > 0.05f && midHop <= 0.14f)
    }

    @Test
    fun twoHandZoomTargetSelectsByProximityThenGazeThenSelected() {
        val empty = SpatialMath.selectTargetForTwoHandZoom(
            candidates = emptyList(),
            handsMidpoint = Vector3.Zero,
            headPos = Vector3.Zero,
            headForward = Vector3(0f, 0f, -1f),
            selectedAnimalId = null
        )
        assertNull(empty)

        val closeAnimal = SpatialMath.AnimalCandidatePose("fox_1", Vector3(0.25f, 0f, -1.0f))
        val farSelected = SpatialMath.AnimalCandidatePose("duck_2", Vector3(2.0f, 0f, -2.0f))

        // 1. Direct hand proximity (<= 0.45m) wins over selectedAnimalId
        val byProximity = SpatialMath.selectTargetForTwoHandZoom(
            candidates = listOf(closeAnimal, farSelected),
            handsMidpoint = Vector3(0.40f, 0f, -1.0f),
            headPos = Vector3.Zero,
            headForward = Vector3(0f, 0f, -1f),
            selectedAnimalId = "duck_2"
        )
        assertEquals("fox_1", byProximity)

        // 2. Remote gaze cone (<= 30 deg) wins over off-axis selectedAnimalId when hands are far
        val onGaze = SpatialMath.AnimalCandidatePose("bunny_3", Vector3(0.15f, 0f, -2.0f))
        val offAxis = SpatialMath.AnimalCandidatePose("turtle_4", Vector3(2.5f, 0f, -1.0f))
        val byGaze = SpatialMath.selectTargetForTwoHandZoom(
            candidates = listOf(offAxis, onGaze),
            handsMidpoint = Vector3(0f, 0f, -0.3f),
            headPos = Vector3.Zero,
            headForward = Vector3(0f, 0f, -1f),
            selectedAnimalId = "turtle_4"
        )
        assertEquals("bunny_3", byGaze)

        // 3. Fallback to selectedAnimalId when in front of user even outside the tight 30-deg gaze cone
        val bySelected = SpatialMath.selectTargetForTwoHandZoom(
            candidates = listOf(offAxis, farSelected),
            handsMidpoint = Vector3.Zero,
            headPos = Vector3.Zero,
            headForward = Vector3(0f, 0f, -1f),
            selectedAnimalId = "duck_2"
        )
        assertEquals("duck_2", bySelected)

        // 4. Fallback to last forward candidate when selectedAnimalId is missing/null
        val byLast = SpatialMath.selectTargetForTwoHandZoom(
            candidates = listOf(offAxis, farSelected),
            handsMidpoint = Vector3.Zero,
            headPos = Vector3.Zero,
            headForward = Vector3(0f, 0f, -1f),
            selectedAnimalId = null
        )
        assertEquals("duck_2", byLast)

        // 5. Rejects fallbacks completely when user is looking away from all animals
        val lookingAway = SpatialMath.selectTargetForTwoHandZoom(
            candidates = listOf(offAxis, farSelected),
            handsMidpoint = Vector3.Zero,
            headPos = Vector3.Zero,
            headForward = Vector3(-1f, 0f, 0f),
            selectedAnimalId = "duck_2"
        )
        assertNull(lookingAway)
    }

    @Test
    fun smoothScaleInterpolatesCleanly() {
        assertEquals(1.5f, SpatialMath.smoothScale(1.0f, 2.0f), 1e-4f)
        assertEquals(1.25f, SpatialMath.smoothScale(1.0f, 2.0f, smoothingFactor = 0.25f), 1e-4f)
        assertEquals(1.05f, SpatialMath.smoothScale(1.0f, 2.0f, smoothingFactor = 0.0f), 1e-4f)
        assertEquals(2.0f, SpatialMath.smoothScale(1.0f, 2.0f, smoothingFactor = 1.0f), 1e-4f)
    }

    @Test
    fun fallbackRayPlacementPlacesAlongNormalizedRay() {
        val origin = Vector3(0f, 1.4f, 0f)
        val placed = SpatialMath.computeFallbackRayPlacementPosition(
            rayOrigin = origin,
            rayDirection = Vector3(0f, 0f, -4.0f),
            defaultDistanceMeters = 1.35f
        )
        assertEquals(0f, placed.x, 1e-4f)
        assertEquals(1.4f, placed.y, 1e-4f)
        assertEquals(-1.35f, placed.z, 1e-4f)

        val degenerate = SpatialMath.computeFallbackRayPlacementPosition(
            rayOrigin = origin,
            rayDirection = Vector3.Zero,
            defaultDistanceMeters = 1.35f
        )
        assertFalse(degenerate.x.isNaN() || degenerate.y.isNaN() || degenerate.z.isNaN())
    }

    @Test
    fun handTouchDetectsScaledAndRotatedAnimalBodyAndHeadRegion() {
        // Fox bounds at 1.0x: center=(0, 0.177, -0.048), half=(0.085, 0.178, 0.348)
        val foxCenter = Vector3(0f, 0.177f, -0.048f)
        val foxHalf = Vector3(0.085f, 0.178f, 0.348f)
        // Rotated 90 deg around +Y: local +Z points along +X
        val foxPose = Pose(
            translation = Vector3(0f, 0f, -1.5f),
            rotation = Quaternion.fromAxisAngle(Vector3.Up, 90f)
        )

        // 1. Touching head/back of a 2.5x scaled, rotated fox (high Y, forward along +X)
        val headHandPoint = Vector3(0.60f, 0.72f, -1.5f)
        val headTouch = SpatialMath.evaluateHandTouchOnAnimal(
            handPointsInActivity = listOf(headHandPoint),
            animalPoseInActivity = foxPose,
            boundsCenterLocal = foxCenter,
            boundsHalfExtentsLocal = foxHalf,
            scaleMultiplier = 2.5f
        )
        assertNotNull(headTouch)
        assertTrue(headTouch!!.isTouching)
        assertTrue(headTouch.isHeadRegion)
        assertEquals(0f, headTouch.minDistanceMeters, 1e-4f)

        // 2. Palm is far away, but one fingertip joint reaches the back/body -> still touching!
        val farPalm = Vector3(0f, 0.90f, -0.60f)
        val touchingFinger = Vector3(0.0f, 0.25f, -1.5f)
        val multiJointTouch = SpatialMath.evaluateHandTouchOnAnimal(
            handPointsInActivity = listOf(farPalm, touchingFinger),
            animalPoseInActivity = foxPose,
            boundsCenterLocal = foxCenter,
            boundsHalfExtentsLocal = foxHalf,
            scaleMultiplier = 1.0f
        )
        assertNotNull(multiJointTouch)
        assertTrue(multiJointTouch!!.isTouching)
        assertEquals(touchingFinger.x, multiJointTouch.closestHandPoint.x, 1e-4f)
        assertEquals(touchingFinger.y, multiJointTouch.closestHandPoint.y, 1e-4f)
        assertEquals(touchingFinger.z, multiJointTouch.closestHandPoint.z, 1e-4f)

        // 3. Distant hand reports not touching with accurate positive distance
        val distantHand = Vector3(0f, 0.177f, -0.50f)
        val miss = SpatialMath.evaluateHandTouchOnAnimal(
            handPointsInActivity = listOf(distantHand),
            animalPoseInActivity = foxPose,
            boundsCenterLocal = foxCenter,
            boundsHalfExtentsLocal = foxHalf,
            scaleMultiplier = 1.0f
        )
        assertNotNull(miss)
        assertFalse(miss!!.isTouching)
        assertTrue(miss.minDistanceMeters > 0.7f)
    }

    @Test
    fun petSquashStretchAndWiggleStaySmoothAndReturnIdentityAtBounds() {
        val sqStart = SpatialMath.computePetSquashStretch(0f)
        val sqEnd = SpatialMath.computePetSquashStretch(0.85f)
        val sqOut = SpatialMath.computePetSquashStretch(-0.1f)
        assertEquals(1f, sqStart.x, 1e-5f)
        assertEquals(1f, sqStart.y, 1e-5f)
        assertEquals(1f, sqStart.z, 1e-5f)
        assertEquals(1f, sqEnd.x, 1e-5f)
        assertEquals(1f, sqEnd.y, 1e-5f)
        assertEquals(1f, sqOut.y, 1e-5f)

        val sqMid = SpatialMath.computePetSquashStretch(0.10625f, durationSec = 0.85f)
        assertTrue(abs(sqMid.y - 1f) > 0.01f)
        assertTrue(sqMid.y in 0.86f..1.14f)
        assertTrue(sqMid.x in 0.90f..1.12f)

        val wStart = SpatialMath.computePetWiggleRotation(0f)
        val wEnd = SpatialMath.computePetWiggleRotation(0.85f)
        assertEquals(Quaternion.Identity.w, wStart.w, 1e-5f)
        assertEquals(Quaternion.Identity.w, wEnd.w, 1e-5f)

        val wMid = SpatialMath.computePetWiggleRotation(0.12f, durationSec = 0.85f)
        assertTrue(abs(wMid.y) > 0.01f || abs(wMid.z) > 0.01f)
    }

    @Test
    fun shelfSlotsArrangeAllSevenEntriesOnTwoTiersWithDisplayYaw() {
        val rackWidth = 0.65f
        val duckRawBase = Vector3(0.1344f, 0.0993f, -0.0370f)
        val slots = (0..6).map { idx ->
            SpatialMath.computeShelfSlotLocalPose(
                slotIndex = idx,
                rackWidthMeters = rackWidth,
                shelfUnitScale = if (idx == 1) 0.098f else 0.365f,
                modelForwardYawOffsetDeg = if (idx == 1) -90f else 0f,
                shelfDisplayYawOffsetDeg = 15f,
                modelBaseCenterRaw = if (idx == 1) duckRawBase else Vector3.Zero
            )
        }

        // Top row (0, 1, 2) coasters share top surface Y, bottom row (3, 4, 5, 6) sit lower
        val topY = 0.043f * rackWidth
        val bottomY = -0.337f * rackWidth
        assertEquals(topY, slots[0].coasterPosition.y, 1e-4f)
        assertEquals(topY, slots[1].coasterPosition.y, 1e-4f)
        assertEquals(topY, slots[2].coasterPosition.y, 1e-4f)
        assertEquals(bottomY, slots[3].coasterPosition.y, 1e-4f)
        assertEquals(bottomY, slots[4].coasterPosition.y, 1e-4f)
        assertEquals(bottomY, slots[5].coasterPosition.y, 1e-4f)
        assertEquals(bottomY, slots[6].coasterPosition.y, 1e-4f)

        // Symmetrical horizontal X coaster positions matching shelf_plank.glb (3 top + 4 bottom)
        assertEquals(-0.32f * rackWidth, slots[0].coasterPosition.x, 1e-4f)
        assertEquals(0f, slots[1].coasterPosition.x, 1e-4f)
        assertEquals(0.32f * rackWidth, slots[2].coasterPosition.x, 1e-4f)
        assertEquals(-0.375f * rackWidth, slots[3].coasterPosition.x, 1e-4f)
        assertEquals(-0.125f * rackWidth, slots[4].coasterPosition.x, 1e-4f)
        assertEquals(0.125f * rackWidth, slots[5].coasterPosition.x, 1e-4f)
        assertEquals(0.375f * rackWidth, slots[6].coasterPosition.x, 1e-4f)
        slots.forEach { assertEquals(0f, it.coasterPosition.z, 1e-4f) }

        // Model forward + display yaw offset combined for slot 1 (-90 + 15 = -75 deg)
        val expectedQ = Quaternion.fromAxisAngle(Vector3.Up, -75f)
        assertEquals(expectedQ.w, slots[1].rotation.w, 1e-4f)
        assertEquals(expectedQ.y, slots[1].rotation.y, 1e-4f)

        // Duck raw base center offset grounds its feet flush to the coaster and centers X/Z
        val duckSlot = slots[1]
        assertEquals(topY - duckRawBase.y * duckSlot.baseEntityScale, duckSlot.entityPosition.y, 1e-5f)
        val transformedBaseCenter = duckSlot.entityPosition +
            (duckSlot.rotation * (duckRawBase * duckSlot.baseEntityScale))
        assertEquals(duckSlot.coasterPosition.x, transformedBaseCenter.x, 1e-5f)
        assertEquals(duckSlot.coasterPosition.y, transformedBaseCenter.y, 1e-5f)
        assertEquals(duckSlot.coasterPosition.z, transformedBaseCenter.z, 1e-5f)
    }

    @Test
    fun shelfRackPositionedCleanlyBesidePanel() {
        val yaw = Quaternion.fromAxisAngle(Vector3.Up, 30f)
        val panelPose = Pose(Vector3(0.2f, 1.3f, -1.2f), yaw)
        val panelWidth = 0.50f
        val panelHeight = 0.58f
        val panelScale = 1.1f

        val (rackPose, rackWidth) = SpatialMath.computeShelfRackPoseBesidePanel(
            panelPoseInActivity = panelPose,
            panelWidthWorldMeters = panelWidth,
            panelHeightWorldMeters = panelHeight,
            panelActivityScale = panelScale
        )

        assertEquals((panelHeight * 1.12f).coerceIn(0.42f, 1.45f), rackWidth, 1e-5f)
        assertEquals(panelPose.rotation.w, rackPose.rotation.w, 1e-5f)
        assertEquals(panelPose.rotation.y, rackPose.rotation.y, 1e-5f)

        // Relative to panel local frame, the rack sits cleanly to -X with no overlap
        val localOffset = panelPose.rotation.inverse * (rackPose.translation - panelPose.translation)
        val expectedX = -(panelWidth * 0.5f + 0.055f * panelScale + rackWidth * 0.5f)
        assertEquals(expectedX, localOffset.x, 1e-5f)
        assertTrue(localOffset.x + rackWidth * 0.5f < -panelWidth * 0.5f)
        assertEquals(0.085f * rackWidth, localOffset.y, 1e-5f)
        assertEquals(0.03f * panelScale, localOffset.z, 1e-5f)
    }

    @Test
    fun resolveShelfSlotFromRackHitMapsAllSevenCoasterAndBodyZones() {
        val rackWidth = 0.65f
        val rackPose = Pose(Vector3(-0.4f, 1.1f, -1.3f), Quaternion.fromAxisAngle(Vector3.Up, 25f))

        for (slotIdx in 0..6) {
            val isTopRow = slotIdx <= 2
            val cx = (if (isTopRow) (slotIdx - 1) * 0.32f else ((slotIdx - 3) - 1.5f) * 0.25f) * rackWidth
            val coasterY = (if (isTopRow) 0.043f else -0.337f) * rackWidth

            val coasterWorld = rackPose.translation + (rackPose.rotation * Vector3(cx, coasterY, 0f))
            val bodyWorld = rackPose.translation + (rackPose.rotation * Vector3(cx, coasterY + 0.12f * rackWidth, 0.04f * rackWidth))
            assertEquals(
                "Coaster hit should map to slot $slotIdx",
                slotIdx,
                SpatialMath.resolveShelfSlotFromRackHit(coasterWorld, rackPose, rackWidth)
            )
            assertEquals(
                "Body-region hit should map to slot $slotIdx",
                slotIdx,
                SpatialMath.resolveShelfSlotFromRackHit(bodyWorld, rackPose, rackWidth)
            )
        }

        // Out-of-bounds hits in Z, X, and Y, plus gaps between columns on both rows should return null
        val tooDeep = rackPose.translation + (rackPose.rotation * Vector3(0f, 0.043f * rackWidth, 0.30f * rackWidth))
        val tooFarRight = rackPose.translation + (rackPose.rotation * Vector3(0.60f * rackWidth, 0.043f * rackWidth, 0f))
        val tooHigh = rackPose.translation + (rackPose.rotation * Vector3(0f, 0.40f * rackWidth, 0f))
        val tooLow = rackPose.translation + (rackPose.rotation * Vector3(0f, -0.50f * rackWidth, 0f))
        val topGap = rackPose.translation + (rackPose.rotation * Vector3(0.16f * rackWidth, 0.043f * rackWidth, 0f))
        val bottomCenterGap = rackPose.translation + (rackPose.rotation * Vector3(0f, -0.337f * rackWidth, 0f))
        val bottomRightGap = rackPose.translation + (rackPose.rotation * Vector3(0.25f * rackWidth, -0.337f * rackWidth, 0f))

        assertEquals(null, SpatialMath.resolveShelfSlotFromRackHit(tooDeep, rackPose, rackWidth))
        assertEquals(null, SpatialMath.resolveShelfSlotFromRackHit(tooFarRight, rackPose, rackWidth))
        assertEquals(null, SpatialMath.resolveShelfSlotFromRackHit(tooHigh, rackPose, rackWidth))
        assertEquals(null, SpatialMath.resolveShelfSlotFromRackHit(tooLow, rackPose, rackWidth))
        assertEquals(null, SpatialMath.resolveShelfSlotFromRackHit(topGap, rackPose, rackWidth))
        assertEquals(null, SpatialMath.resolveShelfSlotFromRackHit(bottomCenterGap, rackPose, rackWidth))
        assertEquals(null, SpatialMath.resolveShelfSlotFromRackHit(bottomRightGap, rackPose, rackWidth))
    }

    @Test
    fun shelfCarryScaleRampsSmoothlyFromShelfToRoomSize() {
        val shelfS = 0.20f
        val fullS = 1.00f
        assertEquals(shelfS, SpatialMath.computeShelfCarryScale(shelfS, fullS, 0f), 1e-4f)
        assertEquals(shelfS, SpatialMath.computeShelfCarryScale(shelfS, fullS, -0.05f), 1e-4f)
        assertEquals(0.60f, SpatialMath.computeShelfCarryScale(shelfS, fullS, 0.15f, 0.30f), 1e-4f)
        val quarter = SpatialMath.computeShelfCarryScale(shelfS, fullS, 0.075f, 0.30f)
        assertTrue(quarter > shelfS && quarter < 0.60f)
        assertEquals(fullS, SpatialMath.computeShelfCarryScale(shelfS, fullS, 0.30f, 0.30f), 1e-4f)
        assertEquals(fullS, SpatialMath.computeShelfCarryScale(shelfS, fullS, 0.90f, 0.30f), 1e-4f)
    }

    @Test
    fun dropLandingOffsetYFallsAndBouncesToZero() {
        val startH = 0.80f
        assertEquals(startH, SpatialMath.computeDropLandingOffsetY(0f, startH, 0.28f), 1e-4f)
        val midFall = SpatialMath.computeDropLandingOffsetY(0.10f, startH, 0.28f)
        assertTrue(midFall > 0f && midFall < startH)

        // During settling bounce window (t in 0.72..1.0), soft rebound rises slightly above 0
        val midBounce = SpatialMath.computeDropLandingOffsetY(0.2408f, startH, 0.28f)
        assertTrue(midBounce > 0f && midBounce <= 0.036f)

        // After duration or tiny height, settles exactly at 0
        assertEquals(0f, SpatialMath.computeDropLandingOffsetY(0.28f, startH, 0.28f), 1e-5f)
        assertEquals(0f, SpatialMath.computeDropLandingOffsetY(0.50f, startH, 0.28f), 1e-5f)
        assertEquals(0f, SpatialMath.computeDropLandingOffsetY(0.10f, 0.005f, 0.28f), 1e-5f)
    }

    @Test
    fun adaptiveScaleFilterHoldsDeadbandAndTracksDeliberateZoomSmoothly() {
        // Micro-jitter within 0.7% deadband produces zero scale change
        val steady = SpatialMath.filterScaleAdaptive(
            currentSmoothedScale = 1.0f,
            targetScale = 1.005f,
            deltaSec = 1f / 60f,
            deadbandRatio = 0.007f
        )
        assertEquals(1.0f, steady, 0f)

        // Deliberate zoom converges monotonically toward target without overshoot
        var cur = 1.0f
        val target = 2.0f
        repeat(40) {
            val next = SpatialMath.filterScaleAdaptive(cur, target, deltaSec = 1f / 60f)
            assertTrue("Scale should progress monotonically ($next vs $cur)", next >= cur && next <= target)
            cur = next
        }
        assertTrue("Expected scale near target after ~0.66s, got $cur", cur > 1.90f)

        // Span padding damps close-hand (0.05m -> 0.06m) noise spikes by >50% vs unpadded ratio
        val unpadded = SpatialMath.computeTwoHandScale(1.0f, 0.05f, 0.06f, 0.25f, 5.0f, spanPaddingMeters = 0f)
        val padded = SpatialMath.computeTwoHandScale(1.0f, 0.05f, 0.06f, 0.25f, 5.0f, spanPaddingMeters = 0.08f)
        assertTrue("Padded delta should be <50% of unpadded delta ($padded vs $unpadded)", (padded - 1.0f) < 0.5f * (unpadded - 1.0f))
        assertEquals(1.0f, SpatialMath.computeTwoHandScale(1.0f, 0.05f, 0.05f, 0.25f, 5.0f, spanPaddingMeters = 0.08f), 1e-5f)
    }

    @Test
    fun oneEuroPositionFilterDampsTremorAndFollowsFastMotion() {
        val origin = Vector3(0f, 1.0f, -1.0f)
        val tremorTarget = origin + Vector3(0.002f, 0f, 0f)
        val damped = SpatialMath.filterPositionOneEuro(origin, tremorTarget, deltaSec = 1f / 60f)
        val tremorMoved = Vector3.distance(origin, damped)
        assertTrue("Stationary 2mm tremor should move < 0.5mm, moved $tremorMoved", tremorMoved < 0.0005f)

        val fastTarget = origin + Vector3(0.40f, 0f, 0f)
        val fastFiltered = SpatialMath.filterPositionOneEuro(origin, fastTarget, deltaSec = 1f / 60f)
        val fastFraction = Vector3.distance(origin, fastFiltered) / 0.40f
        val tremorFraction = tremorMoved / 0.002f
        assertTrue("Fast motion alpha ($fastFraction) should greatly exceed tremor alpha ($tremorFraction)", fastFraction > tremorFraction * 3f)
    }

    @Test
    fun intersectRayWithHorizontalPlaneYProjectsDownwardRaysAndRejectsUpwardOrParallel() {
        val hit = SpatialMath.intersectRayWithHorizontalPlaneY(
            rayOrigin = Vector3(0f, 1.4f, 0f),
            rayDirection = Vector3(0f, -0.7f, -1.4f),
            planeY = 0f
        )
        assertNotNull(hit)
        assertEquals(0f, hit!!.x, 1e-4f)
        assertEquals(0f, hit.y, 1e-4f)
        assertEquals(-2.8f, hit.z, 1e-4f)

        // Upward ray, nearly horizontal ray, and beyond maxDistance return null
        assertNull(SpatialMath.intersectRayWithHorizontalPlaneY(Vector3(0f, 1.4f, 0f), Vector3(0f, 0.5f, -1f), 0f))
        assertNull(SpatialMath.intersectRayWithHorizontalPlaneY(Vector3(0f, 1.4f, 0f), Vector3(0f, -0.02f, -1f), 0f))
        assertNull(
            SpatialMath.intersectRayWithHorizontalPlaneY(
                rayOrigin = Vector3(0f, 1.4f, 0f),
                rayDirection = Vector3(0f, -0.2f, -1.0f),
                planeY = 0f,
                maxDistanceMeters = 4.2f
            )
        )
    }

    @Test
    fun randomizedCurvedRoamPathsAreDistinctCurvedBoundedAndAvoidNeighbors() {
        assertEquals(1.85f, SpatialMath.recommendedRoamRadiusForSurface("Floor"), 1e-4f)
        assertEquals(1.85f, SpatialMath.recommendedRoamRadiusForSurface("Room Floor (Anchored)"), 1e-4f)
        assertEquals(0.45f, SpatialMath.recommendedRoamRadiusForSurface("Wall"), 1e-4f)
        assertEquals(0.45f, SpatialMath.recommendedRoamRadiusForSurface("Vertical Surface"), 1e-4f)
        assertEquals(0.65f, SpatialMath.recommendedRoamRadiusForSurface("Table"), 1e-4f)
        assertEquals(1.45f, SpatialMath.recommendedRoamRadiusForSurface("Flat Surface"), 1e-4f)
        assertEquals(1.45f, SpatialMath.recommendedRoamRadiusForSurface("Room Surface"), 1e-4f)

        val maxRadius = 1.85f
        val legA = SpatialMath.generateRandomRoamLeg(
            currentOffset = Vector3.Zero,
            currentHeadingRad = null,
            maxRadiusMeters = maxRadius,
            random = kotlin.random.Random(101L)
        )
        val legB = SpatialMath.generateRandomRoamLeg(
            currentOffset = Vector3.Zero,
            currentHeadingRad = null,
            maxRadiusMeters = maxRadius,
            random = kotlin.random.Random(202L)
        )

        // Different seeds produce distinct paths
        assertTrue(
            "Expected distinct roam targets across seeds (${legA.targetOffset} vs ${legB.targetOffset})",
            Vector3.distance(legA.targetOffset, legB.targetOffset) > 0.05f
        )

        // Midpoint of quadratic Bezier curves noticeably away from the straight chord
        val (midPos, midTangent) = SpatialMath.evaluateRoamBezier(legA, progress = 0.5f, maxRadiusMeters = maxRadius)
        val straightMid = Vector3.lerp(legA.startOffset, legA.targetOffset, 0.5f)
        val lateralBulge = Vector3.distance(midPos, straightMid)
        assertTrue("Expected noticeable Bezier curve bulge (> 0.015m), got $lateralBulge", lateralBulge > 0.015f)
        assertTrue("Expected valid forward tangent along Bezier", midTangent.lengthSquared > 1e-5f)

        val chordDist = Vector3.distance(legA.startOffset, legA.targetOffset)
        assertTrue("Arc length (${legA.approxArcLengthMeters}) should be >= chord ($chordDist)", legA.approxArcLengthMeters >= chordDist - 1e-3f)

        // All samples stay bounded inside maxRadius with y == 0f
        var curOffset = Vector3.Zero
        var curHeading: Float? = null
        val rng = kotlin.random.Random(42L)
        repeat(12) {
            val leg = SpatialMath.generateRandomRoamLeg(curOffset, curHeading, maxRadius, rng)
            assertTrue("Speed multiplier out of range: ${leg.speedMultiplier}", leg.speedMultiplier in 0.78f..1.26f)
            assertTrue("Pause out of range: ${leg.pauseAfterSec}", leg.pauseAfterSec == 0f || leg.pauseAfterSec in 0.35f..1.15f)
            for (step in 0..10) {
                val (p, t) = SpatialMath.evaluateRoamBezier(leg, step / 10f, maxRadius)
                assertEquals(0f, p.y, 1e-5f)
                val r = kotlin.math.sqrt(p.x * p.x + p.z * p.z)
                assertTrue("Roam sample exceeded maxRadius ($r > $maxRadius)", r <= maxRadius + 1e-4f)
                if (step == 10 && t.lengthSquared > 1e-6f) {
                    curHeading = kotlin.math.atan2(t.x.toDouble(), t.z.toDouble()).toFloat()
                }
            }
            curOffset = leg.targetOffset
        }

        // Neighbor avoidance steers targets away from crowded offsets
        val crowdedNeighbors = listOf(
            Vector3(0.25f, 0f, 0.25f),
            Vector3(0.35f, 0f, 0.10f),
            Vector3(0.10f, 0f, 0.35f),
            Vector3(0.22f, 0f, 0.05f)
        )
        val avoidRng = kotlin.random.Random(777L)
        var minClearanceCount = 0
        repeat(20) {
            val leg = SpatialMath.generateRandomRoamLeg(
                currentOffset = Vector3.Zero,
                currentHeadingRad = null,
                maxRadiusMeters = 0.50f,
                random = avoidRng,
                avoidOffsets = crowdedNeighbors
            )
            val minDist = crowdedNeighbors.minOf { Vector3.distance(leg.targetOffset, it) }
            if (minDist >= 0.20f) minClearanceCount++
        }
        assertTrue("Expected most targets to steer clear of neighbors ($minClearanceCount/20)", minClearanceCount >= 16)
    }

    @Test
    fun evaluateThumbForefingerPinchAcceptsTruePinchAndRejectsFistsRelaxedHandsAndGlitches() {
        val wrist = Vector3(0f, 0f, 0f)
        val indexProx = Vector3(0f, 0f, -0.09f)
        val indexInter = Vector3(0f, -0.01f, -0.12f)
        val indexTip = Vector3(0f, -0.03f, -0.13f)
        val thumbPinchTip = Vector3(0f, -0.04f, -0.12f)

        // 1. True "OK" thumb+forefinger pinch (gap ~0.014m, extended forefinger)
        assertTrue(
            SpatialMath.evaluateThumbForefingerPinch(
                wasPinching = false,
                thumbTip = thumbPinchTip,
                indexTip = indexTip,
                wrist = wrist,
                indexProximal = indexProx,
                indexIntermediate = indexInter,
                middleTip = Vector3(0.02f, -0.02f, -0.17f)
            )
        )

        // 2. Precision thumb+forefinger pinch with curled middle finger
        assertTrue(
            SpatialMath.evaluateThumbForefingerPinch(
                wasPinching = false,
                thumbTip = thumbPinchTip,
                indexTip = indexTip,
                wrist = wrist,
                indexProximal = indexProx,
                indexIntermediate = indexInter,
                middleTip = Vector3(0.02f, -0.04f, -0.07f)
            )
        )

        // 3. Closed fist (tight thumb-index gap, but indexTip curled back toward wrist)
        assertFalse(
            SpatialMath.evaluateThumbForefingerPinch(
                wasPinching = false,
                thumbTip = Vector3(0f, -0.04f, -0.068f),
                indexTip = Vector3(0f, -0.04f, -0.05f),
                wrist = wrist,
                indexProximal = indexProx,
                indexIntermediate = Vector3(0f, -0.03f, -0.07f),
                middleTip = Vector3(0.02f, -0.04f, -0.05f)
            )
        )

        // 4. Thumb resting on curled middle phalanx (thumb closer to indexIntermediate than indexTip)
        assertFalse(
            SpatialMath.evaluateThumbForefingerPinch(
                wasPinching = false,
                thumbTip = Vector3(0f, -0.022f, -0.12f),
                indexTip = Vector3(0f, -0.015f, -0.14f),
                wrist = wrist,
                indexProximal = indexProx,
                indexIntermediate = indexInter,
                middleTip = Vector3(0.02f, -0.02f, -0.15f)
            )
        )

        // 5. Relaxed 0.028m gap does not start pinch; active pinch opening to 0.036m releases immediately
        assertFalse(
            SpatialMath.evaluateThumbForefingerPinch(
                wasPinching = false,
                thumbTip = Vector3(0f, -0.048f, -0.12f),
                indexTip = Vector3(0f, -0.020f, -0.12f),
                wrist = wrist,
                indexProximal = indexProx,
                indexIntermediate = indexInter,
                middleTip = Vector3(0.02f, -0.02f, -0.17f)
            )
        )
        assertFalse(
            SpatialMath.evaluateThumbForefingerPinch(
                wasPinching = true,
                thumbTip = Vector3(0f, -0.056f, -0.12f),
                indexTip = Vector3(0f, -0.020f, -0.12f),
                wrist = wrist,
                indexProximal = indexProx,
                indexIntermediate = indexInter,
                middleTip = Vector3(0.02f, -0.02f, -0.17f)
            )
        )

        // 6. Collapsed edge-of-FoV skeleton (palmLen = 0.020m < 0.045m)
        assertFalse(
            SpatialMath.evaluateThumbForefingerPinch(
                wasPinching = false,
                thumbTip = thumbPinchTip,
                indexTip = indexTip,
                wrist = Vector3(0f, 0f, -0.07f),
                indexProximal = indexProx,
                indexIntermediate = indexInter,
                middleTip = Vector3(0.02f, -0.02f, -0.17f)
            )
        )
    }

    @Test
    fun forwardWorkspaceAndPreReleaseSamplePreventAccidentalZoomAndUnpinchFlick() {
        val headPos = Vector3(0f, 1.5f, 0f)
        val headForward = Vector3(0f, 0f, -1f)

        // Hands in front of user accepted; hands down at hips or behind head rejected
        assertTrue(SpatialMath.isHandInForwardWorkspace(Vector3(-0.18f, 1.40f, -0.45f), headPos, headForward))
        assertTrue(SpatialMath.isHandInForwardWorkspace(Vector3(0.18f, 1.40f, -0.45f), headPos, headForward))
        assertFalse(SpatialMath.isHandInForwardWorkspace(Vector3(0.25f, 0.85f, -0.02f), headPos, headForward))
        assertFalse(SpatialMath.isHandInForwardWorkspace(Vector3(0.15f, 1.40f, 0.40f), headPos, headForward))

        // Pre-release selector picks settled pose at t - 135ms and ignores final 100ms ray flick spike
        val steadyPos = Vector3(0.2f, 0.0f, -1.2f)
        val flickedPos = Vector3(1.6f, 0.0f, -1.2f)
        val samples = listOf(
            SpatialMath.TimedPoseSample(1000L, Vector3(0.1f, 0f, -1.2f), Quaternion.Identity, "old"),
            SpatialMath.TimedPoseSample(1160L, steadyPos, Quaternion.Identity, "settled"),
            SpatialMath.TimedPoseSample(1220L, Vector3(0.9f, 0f, -1.2f), Quaternion.Identity, "opening"),
            SpatialMath.TimedPoseSample(1300L, flickedPos, Quaternion.Identity, "flick")
        )
        val chosen = SpatialMath.selectPreReleasePoseSample(samples, releaseTimeMs = 1300L, lookbackMs = 135L)
        assertNotNull(chosen)
        assertEquals("settled", chosen!!.payload)
        assertEquals(steadyPos.x, chosen.position.x, 1e-5f)

        // Edge cases: empty list -> null; single sample -> returns that sample
        assertNull(SpatialMath.selectPreReleasePoseSample<String>(emptyList(), releaseTimeMs = 1000L))
        val single = listOf(SpatialMath.TimedPoseSample(900L, steadyPos, Quaternion.Identity, "only"))
        assertEquals("only", SpatialMath.selectPreReleasePoseSample(single, releaseTimeMs = 1000L)?.payload)
    }

    @Test
    fun stepScaleMultiplierStepsCleanlyAndSnapsToOneX() {
        // Upward progression from 1.0x
        assertEquals(1.25f, SpatialMath.stepScaleMultiplier(1.0f, +1), 1e-4f)
        assertEquals(1.50f, SpatialMath.stepScaleMultiplier(1.25f, +1), 1e-4f)
        assertEquals(1.75f, SpatialMath.stepScaleMultiplier(1.50f, +1), 1e-4f)
        assertEquals(2.00f, SpatialMath.stepScaleMultiplier(1.75f, +1), 1e-4f)
        assertEquals(2.50f, SpatialMath.stepScaleMultiplier(2.00f, +1), 1e-4f)

        // Downward progression from 1.0x
        assertEquals(0.85f, SpatialMath.stepScaleMultiplier(1.0f, -1), 1e-4f)
        assertEquals(0.70f, SpatialMath.stepScaleMultiplier(0.85f, -1), 1e-4f)

        // Round-trip snap back to 1.0x (and crossing 1.0x from an arbitrary pinch-zoomed scale)
        assertEquals(1.0f, SpatialMath.stepScaleMultiplier(0.85f, +1), 1e-4f)
        assertEquals(1.0f, SpatialMath.stepScaleMultiplier(1.25f, -1), 1e-4f)
        assertEquals(1.0f, SpatialMath.stepScaleMultiplier(0.92f, +1), 1e-4f)
        assertEquals(1.0f, SpatialMath.stepScaleMultiplier(1.12f, -1), 1e-4f)

        // Zero direction preserves clamped value; bounds clamp cleanly
        assertEquals(1.37f, SpatialMath.stepScaleMultiplier(1.37f, 0), 1e-4f)
        assertEquals(0.25f, SpatialMath.stepScaleMultiplier(0.30f, -1), 1e-4f)
        assertEquals(5.0f, SpatialMath.stepScaleMultiplier(4.80f, +1), 1e-4f)
    }

    @Test
    fun animalEncounterPreventsOverlapAndMakesSmallerAnimalTurnAndRunAway() {
        val foxExtents = Vector3(0.055f, 0.116f, 0.226f)
        val elephantExtents = Vector3(0.136f, 0.128f, 0.171f)
        val duckExtents = Vector3(0.086f, 0.080f, 0.060f)

        // 1.0x Fox vs 1.0x Elephant overlapping at 0.10m separation -> Fox flees & is pushed clear
        val foxRadius = SpatialMath.computeAnimalBodyRadiusMeters(foxExtents, 1.0f)
        val elephantRadius = SpatialMath.computeAnimalBodyRadiusMeters(elephantExtents, 1.0f)
        val fox = SpatialMath.EncounterParticipant(
            id = "fox-1",
            positionInSpace = Vector3(0.10f, 0.0f, 0.0f),
            bodyRadiusMeters = foxRadius,
            halfHeightMeters = foxExtents.y,
            visualSizeScore = SpatialMath.computeAnimalVisualSizeScore(foxExtents, 1.0f),
            isRoamingOrFleeing = true
        )
        val elephant = SpatialMath.EncounterParticipant(
            id = "ele-1",
            positionInSpace = Vector3(0.0f, 0.0f, 0.0f),
            bodyRadiusMeters = elephantRadius,
            halfHeightMeters = elephantExtents.y,
            visualSizeScore = SpatialMath.computeAnimalVisualSizeScore(elephantExtents, 1.0f),
            isRoamingOrFleeing = false
        )

        val res = SpatialMath.evaluateAnimalEncounter(fox, elephant)
        assertNotNull(res)
        assertEquals("fox-1", res!!.smallerId)
        assertEquals("ele-1", res.largerId)
        assertTrue(res.shouldTriggerFlee)
        val pushedFoxPos = fox.positionInSpace + res.pushOffsetForSmaller
        val minBodySep = foxRadius + elephantRadius + 0.03f
        assertTrue(
            "Post-push distance should be >= minBodySep ($minBodySep)",
            Vector3.distance(pushedFoxPos, elephant.positionInSpace) >= minBodySep - 1e-4f
        )

        val fleeLeg = SpatialMath.createFleeRoamLeg(
            currentOffset = Vector3.Zero,
            awayHeadingRad = res.awayHeadingRad,
            maxRadiusMeters = SpatialMath.recommendedRoamRadiusForSurface("Floor"),
            random = kotlin.random.Random(123L)
        )
        assertTrue("Flee speedMultiplier must be >= 2.0f", fleeLeg.speedMultiplier >= 2.0f)
        val fleeDot = fleeLeg.targetOffset.x * res.awayDirectionXZ.x + fleeLeg.targetOffset.z * res.awayDirectionXZ.z
        assertTrue("Flee leg should move away from larger animal (dot=$fleeDot)", fleeDot > 0.35f)

        // Scale override: 3.0x Duck towers over 1.0x Elephant, so Elephant flees
        val giantDuck = SpatialMath.EncounterParticipant(
            id = "duck-1",
            positionInSpace = Vector3(0.0f, 0.0f, 0.0f),
            bodyRadiusMeters = SpatialMath.computeAnimalBodyRadiusMeters(duckExtents, 3.0f),
            halfHeightMeters = duckExtents.y * 3.0f,
            visualSizeScore = SpatialMath.computeAnimalVisualSizeScore(duckExtents, 3.0f),
            isRoamingOrFleeing = true
        )
        val duckRes = SpatialMath.evaluateAnimalEncounter(giantDuck, elephant)
        assertNotNull(duckRes)
        assertEquals("ele-1", duckRes!!.smallerId)
        assertEquals("duck-1", duckRes.largerId)

        // Vertical tier isolation: floor vs tabletop at identical (x, z) never collide
        val tableFox = fox.copy(positionInSpace = Vector3(0.0f, 0.75f, 0.0f))
        assertNull(SpatialMath.evaluateAnimalEncounter(tableFox, elephant))
    }
}
