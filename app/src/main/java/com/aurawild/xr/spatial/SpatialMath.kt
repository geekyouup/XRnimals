package com.aurawild.xr.spatial

import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Pure 3D spatial math utilities for XREAL AURA hand-tracking gestures,
 * upright surface orientation, petting proximity, and animated surface roaming.
 */
object SpatialMath {
    const val DEFAULT_PINCH_START_METERS = 0.032f
    const val DEFAULT_PINCH_END_METERS = 0.052f
    const val STRICT_PINCH_START_METERS = 0.023f
    const val STRICT_PINCH_END_METERS = 0.034f
    const val DEFAULT_PET_RADIUS_METERS = 0.18f

    /**
     * Evaluates pinch state with hysteresis to prevent jitter near the threshold.
     */
    fun evaluatePinch(
        wasPinching: Boolean,
        gapMeters: Float,
        startThreshold: Float = DEFAULT_PINCH_START_METERS,
        endThreshold: Float = DEFAULT_PINCH_END_METERS
    ): Boolean {
        if (!gapMeters.isFinite() || gapMeters < 0f) return false
        return if (wasPinching) {
            gapMeters < endThreshold
        } else {
            gapMeters < startThreshold
        }
    }

    /**
     * Strict biomechanical evaluator ensuring a deliberate thumb-tip + forefinger-tip pinch.
     * Rejects relaxed hands, closed fists (where thumb rests near a curled index finger),
     * thumb-on-knuckle contact, middle-finger pinches, and collapsed edge-of-FoV skeletons.
     */
    fun evaluateThumbForefingerPinch(
        wasPinching: Boolean,
        thumbTip: Vector3,
        indexTip: Vector3,
        wrist: Vector3?,
        indexProximal: Vector3?,
        indexIntermediate: Vector3?,
        middleTip: Vector3?,
        startThreshold: Float = STRICT_PINCH_START_METERS,
        endThreshold: Float = STRICT_PINCH_END_METERS
    ): Boolean {
        val gap = Vector3.distance(thumbTip, indexTip)
        if (!gap.isFinite() || gap < 0f) return false

        if (wrist != null && indexProximal != null) {
            val palmLen = Vector3.distance(wrist, indexProximal)
            if (!palmLen.isFinite() || palmLen < 0.045f || palmLen > 0.165f) return false
            // Anti-fist / curled-hand gate: index tip must remain extended relative to its knuckle
            val indexTipFromWrist = Vector3.distance(indexTip, wrist)
            if (indexTipFromWrist < palmLen * 0.92f) return false
        }

        if (indexProximal != null) {
            val thumbToProx = Vector3.distance(thumbTip, indexProximal)
            if (gap >= thumbToProx * 0.80f) return false
        }

        if (indexIntermediate != null) {
            val thumbToInter = Vector3.distance(thumbTip, indexIntermediate)
            val interTol = if (wasPinching) 0.012f else 0.004f
            if (gap > thumbToInter + interTol) return false
        }

        if (!wasPinching && middleTip != null) {
            val thumbToMiddle = Vector3.distance(thumbTip, middleTip)
            if (gap > thumbToMiddle + 0.002f) return false
        }

        return if (wasPinching) gap < endThreshold else gap < startThreshold
    }

    /**
     * Checks that a tracked hand is positioned inside the user's deliberate forward workspace
     * so resting hands at the user's sides or lap cannot trigger two-hand scaling.
     */
    fun isHandInForwardWorkspace(
        handPosInActivity: Vector3,
        headPosInActivity: Vector3,
        headForwardInActivity: Vector3,
        minForwardDot: Float = 0.20f,
        minDistanceMeters: Float = 0.14f,
        maxDistanceMeters: Float = 0.98f
    ): Boolean {
        if (headForwardInActivity.lengthSquared < 1e-4f) return false
        val offset = handPosInActivity - headPosInActivity
        val dist = sqrt(offset.lengthSquared)
        if (!dist.isFinite() || dist < minDistanceMeters || dist > maxDistanceMeters) return false
        val dot = (offset * (1f / dist)).dot(headForwardInActivity.toNormalized())
        return dot >= minForwardDot
    }

    data class TimedPoseSample<T>(
        val timestampMs: Long,
        val position: Vector3,
        val rotation: Quaternion,
        val payload: T
    )

    /**
     * Selects the settled pose sample recorded [lookbackMs] before [releaseTimeMs],
     * rejecting ray/hand flick spikes that occur while fingers open to unpinch.
     */
    fun <T> selectPreReleasePoseSample(
        samples: List<TimedPoseSample<T>>,
        releaseTimeMs: Long,
        lookbackMs: Long = 135L
    ): TimedPoseSample<T>? {
        if (samples.isEmpty()) return null
        if (samples.size == 1) return samples.last()
        val targetMs = releaseTimeMs - lookbackMs.coerceAtLeast(0L)
        return samples.lastOrNull { it.timestampMs <= targetMs } ?: samples.first()
    }

    /**
     * Returns true when a hand tip or palm is close enough to pet/grab an animal.
     */
    fun isWithinInteractionRadius(
        handPos: Vector3,
        entityPos: Vector3,
        baseRadiusMeters: Float = DEFAULT_PET_RADIUS_METERS,
        scaleMultiplier: Float = 1.0f
    ): Boolean {
        val reach = (baseRadiusMeters * scaleMultiplier.coerceIn(0.6f, 2.5f))
            .coerceAtLeast(0.14f)
        return Vector3.distance(handPos, entityPos) <= reach
    }

    /**
     * Computes an upright yaw-only Quaternion so an animal on a horizontal surface
     * faces [lookTargetPos] without pitching or rolling into the table/floor.
     *
     * Note: model +Z is treated as front. [extraYawOffsetDeg] compensates for models
     * whose native mesh faces another axis (e.g. -90f for Khronos Duck).
     */
    fun computeUprightYawRotation(
        fromPos: Vector3,
        lookTargetPos: Vector3,
        extraYawOffsetDeg: Float = 0f
    ): Quaternion {
        val dx = lookTargetPos.x - fromPos.x
        val dz = lookTargetPos.z - fromPos.z
        val horizLenSq = dx * dx + dz * dz
        if (horizLenSq < 1e-6f) {
            return if (extraYawOffsetDeg == 0f) {
                Quaternion.Identity
            } else {
                Quaternion.fromAxisAngle(Vector3.Up, extraYawOffsetDeg)
            }
        }
        val yawRad = atan2(dx.toDouble(), dz.toDouble())
        val yawDeg = Math.toDegrees(yawRad).toFloat() + extraYawOffsetDeg
        return Quaternion.fromAxisAngle(Vector3.Up, yawDeg)
    }

    /**
     * Computes a clamped scale value during two-hand pinch scaling.
     * Optional [spanPaddingMeters] damps noise amplification when hands start close together.
     */
    fun computeTwoHandScale(
        baseScale: Float,
        baseHandDistance: Float,
        currentHandDistance: Float,
        minScale: Float,
        maxScale: Float,
        spanPaddingMeters: Float = 0f
    ): Float {
        val pad = spanPaddingMeters.coerceAtLeast(0f)
        if (baseHandDistance < 0.03f || currentHandDistance <= 0f) {
            return baseScale.coerceIn(minScale, maxScale)
        }
        val ratio = (currentHandDistance + pad) / (baseHandDistance + pad)
        return (baseScale * ratio).coerceIn(minScale, maxScale)
    }

    /**
     * Computes horizontal-plane (XZ) yaw delta in degrees between two hand-span vectors.
     * Keeping rotation strictly around Vector3.Up prevents animals from tilting sideways
     * when the user's hands are at slightly different heights.
     */
    fun computeTwoHandYawDeltaDegrees(
        baseLeftToRight: Vector3,
        currentLeftToRight: Vector3
    ): Float {
        val bx = baseLeftToRight.x
        val bz = baseLeftToRight.z
        val cx = currentLeftToRight.x
        val cz = currentLeftToRight.z
        val bLen = sqrt(bx * bx + bz * bz)
        val cLen = sqrt(cx * cx + cz * cz)
        if (bLen < 1e-4f || cLen < 1e-4f) return 0f

        val dot = (bx * cx + bz * cz) / (bLen * cLen)
        // Standard right-handed XZ cross Y component: b_z * c_x - b_x * c_z
        // Notice rotating (bx, 0, bz) around +Y by theta moves +X toward -Z and +Z toward +X:
        // x' = bx*cos + bz*sin, z' = -bx*sin + bz*cos => sin = (bz*cx - bx*cz) / (bLen*cLen)
        val crossY = (bz * cx - bx * cz) / (bLen * cLen)
        return Math.toDegrees(atan2(crossY.toDouble(), dot.coerceIn(-1f, 1f).toDouble())).toFloat()
    }

    /**
     * Advances a roaming offset on the local XZ surface toward [targetOffset], clamped
     * within [maxRadiusMeters], and returns (nextOffset, reachedTarget).
     */
    fun stepSurfaceRoamOffset(
        currentOffset: Vector3,
        targetOffset: Vector3,
        speedMetersPerSec: Float,
        deltaSec: Float,
        maxRadiusMeters: Float = 0.28f
    ): Pair<Vector3, Boolean> {
        val clampedTarget = clampHorizontalRadius(targetOffset, maxRadiusMeters)
        val dx = clampedTarget.x - currentOffset.x
        val dz = clampedTarget.z - currentOffset.z
        val dist = sqrt(dx * dx + dz * dz)
        val step = (speedMetersPerSec * deltaSec).coerceAtLeast(0f)
        if (dist <= 0.015f || step >= dist) {
            return clampedTarget to true
        }
        val nx = currentOffset.x + (dx / dist) * step
        val nz = currentOffset.z + (dz / dist) * step
        return clampHorizontalRadius(Vector3(nx, 0f, nz), maxRadiusMeters) to false
    }

    fun clampHorizontalRadius(v: Vector3, maxRadiusMeters: Float): Vector3 {
        val r = sqrt(v.x * v.x + v.z * v.z)
        if (r <= maxRadiusMeters || r < 1e-6f) {
            return Vector3(v.x, 0f, v.z)
        }
        val k = maxRadiusMeters / r
        return Vector3(v.x * k, 0f, v.z * k)
    }

    /**
     * Computes smooth celebratory bounce height in meters during trick/pet reactions.
     */
    fun computeTrickBounceHeight(
        elapsedSec: Float,
        durationSec: Float = 0.9f,
        peakMeters: Float = 0.14f
    ): Float {
        if (elapsedSec <= 0f || elapsedSec >= durationSec || durationSec <= 0f) return 0f
        val t = (elapsedSec / durationSec).coerceIn(0f, 1f)
        // Double joyful bounce: two smooth sine arches that diminish on the second hop
        val envelope = 1f - 0.35f * t
        return (sin(t * 2.0 * PI).let { kotlin.math.abs(it) } * peakMeters * envelope).toFloat()
    }

    /**
     * Deterministic, well-spaced surface roam waypoint generator around anchor origin.
     */
    fun generateRoamWaypoint(seedIndex: Int, maxRadiusMeters: Float = 0.26f): Vector3 {
        val angleRad = ((seedIndex * 137.508) % 360.0) * (PI / 180.0)
        val radialFraction = 0.45f + 0.50f * (((seedIndex * 37) % 10) / 9f)
        val r = maxRadiusMeters * radialFraction
        return Vector3((cos(angleRad) * r).toFloat(), 0f, (sin(angleRad) * r).toFloat())
    }

    /**
     * Returns a spacious roaming radius for the anchored surface category.
     */
    fun recommendedRoamRadiusForSurface(surfaceLabel: String): Float {
        return when {
            surfaceLabel.contains("Floor", ignoreCase = true) -> 1.85f
            surfaceLabel.contains("Wall", ignoreCase = true) ||
                surfaceLabel.contains("Vertical", ignoreCase = true) -> 0.45f
            surfaceLabel.contains("Table", ignoreCase = true) ||
                surfaceLabel.contains("Desk", ignoreCase = true) -> 0.65f
            else -> 1.45f
        }
    }

    /**
     * Computes an effective horizontal collision radius in meters for an animal instance.
     */
    fun computeAnimalBodyRadiusMeters(
        touchBoundsHalfExtentsMeters: Vector3,
        scaleMultiplier: Float
    ): Float {
        val s = scaleMultiplier.coerceAtLeast(0.05f)
        val hx = touchBoundsHalfExtentsMeters.x * s
        val hz = touchBoundsHalfExtentsMeters.z * s
        val maxHoriz = maxOf(hx, hz)
        val rmsHoriz = sqrt((hx * hx + hz * hz) * 0.5f)
        return (0.55f * maxHoriz + 0.45f * rmsHoriz).coerceAtLeast(0.06f * s)
    }

    /**
     * Computes a physical visual size score combining 3D bounding half-diagonal and height.
     */
    fun computeAnimalVisualSizeScore(
        touchBoundsHalfExtentsMeters: Vector3,
        scaleMultiplier: Float
    ): Float {
        val s = scaleMultiplier.coerceAtLeast(0.05f)
        val hx = touchBoundsHalfExtentsMeters.x * s
        val hy = touchBoundsHalfExtentsMeters.y * s
        val hz = touchBoundsHalfExtentsMeters.z * s
        val halfDiag = sqrt(hx * hx + hy * hy + hz * hz)
        return halfDiag * 0.65f + hy * 0.70f
    }

    data class EncounterParticipant(
        val id: String,
        val positionInSpace: Vector3,
        val bodyRadiusMeters: Float,
        val halfHeightMeters: Float,
        val visualSizeScore: Float,
        val isRoamingOrFleeing: Boolean
    )

    data class EncounterResolution(
        val smallerId: String,
        val largerId: String,
        val awayHeadingRad: Float,
        val awayDirectionXZ: Vector3,
        val pushOffsetForSmaller: Vector3,
        val shouldTriggerFlee: Boolean
    )

    /**
     * Resolves a same-surface proximity encounter between two animals so they never overlap
     * and the smaller animal turns around and flees when either animal is moving.
     */
    fun evaluateAnimalEncounter(
        a: EncounterParticipant,
        b: EncounterParticipant
    ): EncounterResolution? {
        if (abs(a.positionInSpace.y - b.positionInSpace.y) >
            maxOf(0.22f, (a.halfHeightMeters + b.halfHeightMeters) * 0.85f)
        ) {
            return null
        }

        val dx = a.positionInSpace.x - b.positionInSpace.x
        val dz = a.positionInSpace.z - b.positionInSpace.z
        val dist = sqrt(dx * dx + dz * dz)
        val minBodySep = a.bodyRadiusMeters + b.bodyRadiusMeters + 0.03f
        val encounterDist = minBodySep + 0.12f
        val anyMoving = a.isRoamingOrFleeing || b.isRoamingOrFleeing

        if (dist >= encounterDist) return null
        if (!anyMoving && dist >= minBodySep) return null

        val (smaller, larger) = when {
            abs(a.visualSizeScore - b.visualSizeScore) > 1e-4f -> {
                if (a.visualSizeScore < b.visualSizeScore) a to b else b to a
            }
            a.isRoamingOrFleeing != b.isRoamingOrFleeing -> {
                if (a.isRoamingOrFleeing) a to b else b to a
            }
            else -> {
                if (a.id >= b.id) a to b else b to a
            }
        }

        val sdx = smaller.positionInSpace.x - larger.positionInSpace.x
        val sdz = smaller.positionInSpace.z - larger.positionInSpace.z
        val sDist = sqrt(sdx * sdx + sdz * sdz)
        val awayDir = if (sDist > 1e-4f) {
            Vector3(sdx / sDist, 0f, sdz / sDist)
        } else {
            Vector3(0f, 0f, 1f)
        }
        val push = if (dist < minBodySep) {
            awayDir * (minBodySep - dist)
        } else {
            Vector3.Zero
        }
        val awayHeading = atan2(awayDir.x.toDouble(), awayDir.z.toDouble()).toFloat()
        return EncounterResolution(
            smallerId = smaller.id,
            largerId = larger.id,
            awayHeadingRad = awayHeading,
            awayDirectionXZ = awayDir,
            pushOffsetForSmaller = push,
            shouldTriggerFlee = anyMoving
        )
    }

    /**
     * Generates a brisk curved flee leg directed roughly away from [awayHeadingRad].
     */
    fun createFleeRoamLeg(
        currentOffset: Vector3,
        awayHeadingRad: Float,
        maxRadiusMeters: Float,
        random: Random
    ): RoamLeg {
        val safeRadius = maxRadiusMeters.coerceAtLeast(0.25f)
        val start = clampHorizontalRadius(currentOffset, safeRadius)
        val jitterRad = Math.toRadians(((random.nextFloat() * 2f - 1f) * 26f).toDouble()).toFloat()
        val fleeHeading = awayHeadingRad + jitterRad
        val fleeDist = (safeRadius * 0.62f).coerceIn(0.45f, 1.15f)
        val target = clampHorizontalRadius(
            Vector3(
                start.x + sin(fleeHeading.toDouble()).toFloat() * fleeDist,
                0f,
                start.z + cos(fleeHeading.toDouble()).toFloat() * fleeDist
            ),
            safeRadius
        )

        val chordX = target.x - start.x
        val chordZ = target.z - start.z
        val chordLen = sqrt(chordX * chordX + chordZ * chordZ).coerceAtLeast(1e-4f)
        val perpX = -chordZ / chordLen
        val perpZ = chordX / chordLen
        val sideSign = if (random.nextBoolean()) 1f else -1f
        val bulge = 0.10f * chordLen * sideSign
        val control = clampHorizontalRadius(
            Vector3(
                (start.x + target.x) * 0.5f + perpX * bulge,
                0f,
                (start.z + target.z) * 0.5f + perpZ * bulge
            ),
            safeRadius * 1.02f
        )

        var arcLen = 0f
        var prev = start
        val samples = 6
        for (k in 1..samples) {
            val u = k.toFloat() / samples.toFloat()
            val inv = 1f - u
            val cur = Vector3(
                inv * inv * start.x + 2f * inv * u * control.x + u * u * target.x,
                0f,
                inv * inv * start.z + 2f * inv * u * control.z + u * u * target.z
            )
            arcLen += Vector3.distance(prev, cur)
            prev = cur
        }

        return RoamLeg(
            startOffset = start,
            controlOffset = control,
            targetOffset = target,
            approxArcLengthMeters = arcLen.coerceAtLeast(0.08f),
            speedMultiplier = 2.15f,
            pauseAfterSec = 0.25f
        )
    }

    /**
     * Describes a single smooth curved roaming leg around an animal's home anchor.
     */
    data class RoamLeg(
        val startOffset: Vector3,
        val controlOffset: Vector3,
        val targetOffset: Vector3,
        val approxArcLengthMeters: Float,
        val speedMultiplier: Float,
        val pauseAfterSec: Float
    )

    /**
     * Generates a randomized curved quadratic Bezier roaming leg inside [maxRadiusMeters],
     * steering away from nearby [avoidOffsets] and varying arc curvature, speed, and pauses.
     */
    fun generateRandomRoamLeg(
        currentOffset: Vector3,
        currentHeadingRad: Float?,
        maxRadiusMeters: Float,
        random: Random,
        avoidOffsets: List<Vector3> = emptyList()
    ): RoamLeg {
        val safeRadius = maxRadiusMeters.coerceAtLeast(0.08f)
        val start = clampHorizontalRadius(currentOffset, safeRadius)
        val minTravelDist = 0.24f * safeRadius

        var bestTarget = Vector3.Zero
        var bestScore = Float.NEGATIVE_INFINITY

        for (i in 0 until 8) {
            val candidate = if (currentHeadingRad == null || i % 2 == 0) {
                val angle = random.nextDouble() * 2.0 * PI
                val r = safeRadius * sqrt((0.06f + 0.94f * random.nextFloat()).toDouble()).toFloat()
                Vector3((cos(angle) * r).toFloat(), 0f, (sin(angle) * r).toFloat())
            } else {
                val startDist = sqrt(start.x * start.x + start.z * start.z)
                val baseHeading = if (startDist > safeRadius * 0.72f) {
                    // Gently bias back toward the interior when near the boundary
                    atan2((-start.x).toDouble(), (-start.z).toDouble()).toFloat()
                } else {
                    currentHeadingRad
                }
                val turnRad = Math.toRadians(((random.nextFloat() * 2f - 1f) * 115f).toDouble()).toFloat()
                val heading = baseHeading + turnRad
                val stepLen = safeRadius * (0.38f + 0.57f * random.nextFloat())
                clampHorizontalRadius(
                    Vector3(
                        start.x + sin(heading.toDouble()).toFloat() * stepLen,
                        0f,
                        start.z + cos(heading.toDouble()).toFloat() * stepLen
                    ),
                    safeRadius
                )
            }

            val dx = candidate.x - start.x
            val dz = candidate.z - start.z
            val travelDist = sqrt(dx * dx + dz * dz)

            var score = if (travelDist >= minTravelDist) {
                0.65f + (travelDist / safeRadius).coerceAtMost(1.4f) * 0.25f
            } else {
                -2.0f + (travelDist / minTravelDist.coerceAtLeast(1e-4f))
            }

            for (other in avoidOffsets) {
                val ox = candidate.x - other.x
                val oz = candidate.z - other.z
                val otherDist = sqrt(ox * ox + oz * oz)
                if (otherDist < 0.24f) {
                    score -= (0.24f - otherDist) * 4.5f
                }
            }
            score += random.nextFloat() * 0.22f

            if (score > bestScore) {
                bestScore = score
                bestTarget = candidate
            }
        }

        val chordX = bestTarget.x - start.x
        val chordZ = bestTarget.z - start.z
        val chordLen = sqrt(chordX * chordX + chordZ * chordZ).coerceAtLeast(1e-4f)
        val perpX = -chordZ / chordLen
        val perpZ = chordX / chordLen
        val sideSign = if (random.nextBoolean()) 1f else -1f
        val bulge = (0.20f + 0.28f * random.nextFloat()) * chordLen * sideSign

        val midX = (start.x + bestTarget.x) * 0.5f
        val midZ = (start.z + bestTarget.z) * 0.5f
        var ctrlX = midX + perpX * bulge
        var ctrlZ = midZ + perpZ * bulge

        if (currentHeadingRad != null) {
            val contLen = 0.45f * chordLen
            val contX = start.x + sin(currentHeadingRad.toDouble()).toFloat() * contLen
            val contZ = start.z + cos(currentHeadingRad.toDouble()).toFloat() * contLen
            ctrlX = ctrlX * 0.75f + contX * 0.25f
            ctrlZ = ctrlZ * 0.75f + contZ * 0.25f
        }

        val control = clampHorizontalRadius(Vector3(ctrlX, 0f, ctrlZ), safeRadius * 1.02f)

        var arcLen = 0f
        var prev = start
        val samples = 6
        for (k in 1..samples) {
            val u = k.toFloat() / samples.toFloat()
            val inv = 1f - u
            val px = inv * inv * start.x + 2f * inv * u * control.x + u * u * bestTarget.x
            val pz = inv * inv * start.z + 2f * inv * u * control.z + u * u * bestTarget.z
            val cur = Vector3(px, 0f, pz)
            arcLen += Vector3.distance(prev, cur)
            prev = cur
        }

        val speedMult = 0.78f + 0.48f * random.nextFloat()
        val pauseSec = if (random.nextFloat() < 0.35f) 0.35f + 0.80f * random.nextFloat() else 0f

        return RoamLeg(
            startOffset = start,
            controlOffset = control,
            targetOffset = bestTarget,
            approxArcLengthMeters = arcLen.coerceAtLeast(0.04f),
            speedMultiplier = speedMult,
            pauseAfterSec = pauseSec
        )
    }

    /**
     * Evaluates position (clamped to [maxRadiusMeters], y = 0) and analytic forward tangent
     * along a quadratic Bezier [RoamLeg] at normalized [progress] in [0, 1].
     */
    fun evaluateRoamBezier(
        leg: RoamLeg,
        progress: Float,
        maxRadiusMeters: Float
    ): Pair<Vector3, Vector3> {
        val u = progress.coerceIn(0f, 1f)
        val inv = 1f - u

        val px = inv * inv * leg.startOffset.x +
            2f * inv * u * leg.controlOffset.x +
            u * u * leg.targetOffset.x
        val pz = inv * inv * leg.startOffset.z +
            2f * inv * u * leg.controlOffset.z +
            u * u * leg.targetOffset.z
        val pos = clampHorizontalRadius(Vector3(px, 0f, pz), maxRadiusMeters.coerceAtLeast(0.08f))

        val tx = 2f * inv * (leg.controlOffset.x - leg.startOffset.x) +
            2f * u * (leg.targetOffset.x - leg.controlOffset.x)
        val tz = 2f * inv * (leg.controlOffset.z - leg.startOffset.z) +
            2f * u * (leg.targetOffset.z - leg.controlOffset.z)
        val tangent = if (tx * tx + tz * tz > 1e-6f) {
            Vector3(tx, 0f, tz)
        } else {
            Vector3(leg.targetOffset.x - leg.startOffset.x, 0f, leg.targetOffset.z - leg.startOffset.z)
        }
        return pos to tangent
    }

    /**
     * Smoothly interpolates scale values to filter hand-tracking micro-jitter during two-hand zoom.
     */
    fun smoothScale(
        currentScale: Float,
        targetScale: Float,
        smoothingFactor: Float = 0.5f
    ): Float {
        val alpha = smoothingFactor.coerceIn(0.05f, 1.0f)
        return currentScale + (targetScale - currentScale) * alpha
    }

    /**
     * Converts a continuous cutoff frequency (Hz) and frame delta into an exponential low-pass alpha.
     */
    fun computeLowPassAlpha(cutoffHz: Float, deltaSec: Float): Float {
        val dt = deltaSec.coerceIn(1e-4f, 0.25f)
        val omega = (2.0 * PI * cutoffHz.coerceAtLeast(0.05f) * dt).toFloat()
        return (1f - exp(-omega)).coerceIn(0.01f, 1f)
    }

    /**
     * Velocity-adaptive 1-Euro 3D position filter: heavily damps stationary optical tremor
     * while staying crisp during deliberate hand motion.
     */
    fun filterPositionOneEuro(
        previousFiltered: Vector3,
        rawPosition: Vector3,
        deltaSec: Float,
        minCutoffHz: Float = 1.6f,
        beta: Float = 5.5f
    ): Vector3 {
        val dt = deltaSec.coerceIn(1e-3f, 0.15f)
        val speed = Vector3.distance(previousFiltered, rawPosition) / dt
        val cutoff = minCutoffHz + beta * speed
        val alpha = computeLowPassAlpha(cutoff, dt)
        return Vector3.lerp(previousFiltered, rawPosition, alpha)
    }

    /**
     * Adaptive scale filter with a stationary deadband so tiny optical distance fluctuations
     * never produce visible jitter while deliberate zoom gestures stay responsive.
     */
    fun filterScaleAdaptive(
        currentSmoothedScale: Float,
        targetScale: Float,
        deltaSec: Float,
        deadbandRatio: Float = 0.007f,
        minCutoffHz: Float = 1.4f,
        beta: Float = 3.2f
    ): Float {
        if (currentSmoothedScale <= 1e-4f) return targetScale
        val dt = deltaSec.coerceIn(1e-3f, 0.15f)
        val relDiff = abs(targetScale - currentSmoothedScale) / currentSmoothedScale
        if (relDiff <= deadbandRatio) {
            return currentSmoothedScale
        }
        val relSpeed = relDiff / dt
        val cutoff = minCutoffHz + beta * relSpeed
        val alpha = computeLowPassAlpha(cutoff, dt)
        return currentSmoothedScale + (targetScale - currentSmoothedScale) * alpha
    }

    /**
     * Intersects a ray with an infinite horizontal plane at Y = [planeY] within
     * [[minDistanceMeters], [maxDistanceMeters]]. Returns null for parallel/away/too-far rays.
     */
    fun intersectRayWithHorizontalPlaneY(
        rayOrigin: Vector3,
        rayDirection: Vector3,
        planeY: Float,
        minDistanceMeters: Float = 0.35f,
        maxDistanceMeters: Float = 4.2f
    ): Vector3? {
        if (rayDirection.lengthSquared < 1e-6f) return null
        val dir = rayDirection.toNormalized()
        if (abs(dir.y) < 0.06f) return null
        val t = (planeY - rayOrigin.y) / dir.y
        if (!t.isFinite() || t < minDistanceMeters || t > maxDistanceMeters) return null
        return rayOrigin + (dir * t)
    }

    /**
     * Computes a steady 3D preview/placement target along an aiming ray when no ARCore plane
     * hit is currently returned, keeping the live reticle and ghost animal visible anywhere.
     */
    fun computeFallbackRayPlacementPosition(
        rayOrigin: Vector3,
        rayDirection: Vector3,
        defaultDistanceMeters: Float = 1.35f
    ): Vector3 {
        val dir = if (rayDirection.lengthSquared > 1e-4f) {
            rayDirection.toNormalized()
        } else {
            Vector3(0f, -0.1f, -1f).toNormalized()
        }
        return rayOrigin + (dir * defaultDistanceMeters.coerceAtLeast(0.4f))
    }

    data class AnimalCandidatePose(
        val id: String,
        val positionInActivity: Vector3
    )

    /**
     * Selects which placed animal a two-hand pinch-zoom gesture targets:
     * 1. Closest animal within [directProximityMeters] of the midpoint between both hands.
     * 2. Otherwise, the animal most aligned with the user's head gaze within [maxGazeConeDegrees].
     * 3. Otherwise, [selectedAnimalId] (if still active) or the most recently placed animal.
     */
    fun selectTargetForTwoHandZoom(
        candidates: List<AnimalCandidatePose>,
        handsMidpoint: Vector3,
        headPos: Vector3,
        headForward: Vector3,
        selectedAnimalId: String?,
        directProximityMeters: Float = 0.45f,
        maxGazeConeDegrees: Float = 30f
    ): String? {
        if (candidates.isEmpty()) return null

        val nearby = candidates
            .map { it to Vector3.distance(handsMidpoint, it.positionInActivity) }
            .filter { (_, dist) -> dist <= directProximityMeters }
            .minByOrNull { (_, dist) -> dist }
        if (nearby != null) {
            return nearby.first.id
        }

        val hasForward = headForward.lengthSquared > 1e-4f
        val forwardNorm = if (hasForward) headForward.toNormalized() else Vector3.Zero
        if (hasForward) {
            val minCos = cos(Math.toRadians(maxGazeConeDegrees.toDouble())).toFloat()
            val gazeMatch = candidates
                .mapNotNull { cand ->
                    val offset = cand.positionInActivity - headPos
                    if (offset.lengthSquared < 1e-4f) {
                        null
                    } else {
                        val dot = offset.toNormalized().dot(forwardNorm)
                        if (dot >= minCos) cand to dot else null
                    }
                }
                .maxByOrNull { (_, dot) -> dot }
            if (gazeMatch != null) {
                return gazeMatch.first.id
            }
        }

        fun isInFrontOfUser(cand: AnimalCandidatePose): Boolean {
            if (!hasForward) return true
            val offset = cand.positionInActivity - headPos
            if (offset.lengthSquared < 1e-4f) return false
            return offset.toNormalized().dot(forwardNorm) >= 0.30f
        }

        val selectedCand = selectedAnimalId?.let { id -> candidates.firstOrNull { it.id == id } }
        if (selectedCand != null && isInFrontOfUser(selectedCand)) {
            return selectedCand.id
        }
        return candidates.lastOrNull { isInFrontOfUser(it) }?.id
    }

    data class HandTouchResult(
        val isTouching: Boolean,
        val minDistanceMeters: Float,
        val closestHandPoint: Vector3,
        val isHeadRegion: Boolean
    )

    /**
     * Computes exact Euclidean distance from [pointInActivity] to an animal's oriented,
     * scaled 3D bounding box (padded by [touchPaddingMeters]). Returns `0f` when touching/inside.
     */
    fun computeDistanceToAnimalBody(
        pointInActivity: Vector3,
        animalPoseInActivity: Pose,
        boundsCenterLocal: Vector3,
        boundsHalfExtentsLocal: Vector3,
        scaleMultiplier: Float,
        touchPaddingMeters: Float = 0.065f
    ): Float {
        val safeScale = scaleMultiplier.coerceIn(0.2f, 5.0f)
        val localPoint = animalPoseInActivity.rotation.inverse * (pointInActivity - animalPoseInActivity.translation)
        val scaledCenter = boundsCenterLocal * safeScale
        val pad = touchPaddingMeters.coerceAtLeast(0f)
        val hx = boundsHalfExtentsLocal.x * safeScale + pad
        val hy = boundsHalfExtentsLocal.y * safeScale + pad
        val hz = boundsHalfExtentsLocal.z * safeScale + pad

        val dx = (abs(localPoint.x - scaledCenter.x) - hx).coerceAtLeast(0f)
        val dy = (abs(localPoint.y - scaledCenter.y) - hy).coerceAtLeast(0f)
        val dz = (abs(localPoint.z - scaledCenter.z) - hz).coerceAtLeast(0f)
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * Evaluates a set of hand joint positions against an animal's oriented 3D body box.
     */
    fun evaluateHandTouchOnAnimal(
        handPointsInActivity: List<Vector3>,
        animalPoseInActivity: Pose,
        boundsCenterLocal: Vector3,
        boundsHalfExtentsLocal: Vector3,
        scaleMultiplier: Float,
        touchPaddingMeters: Float = 0.065f
    ): HandTouchResult? {
        if (handPointsInActivity.isEmpty()) return null
        val safeScale = scaleMultiplier.coerceIn(0.2f, 5.0f)
        val scaledCenter = boundsCenterLocal * safeScale
        val scaledHalfY = boundsHalfExtentsLocal.y * safeScale
        val invRot = animalPoseInActivity.rotation.inverse

        var bestDist = Float.POSITIVE_INFINITY
        var bestPoint = handPointsInActivity.first()
        var bestLocalY = scaledCenter.y

        for (pt in handPointsInActivity) {
            val d = computeDistanceToAnimalBody(
                pointInActivity = pt,
                animalPoseInActivity = animalPoseInActivity,
                boundsCenterLocal = boundsCenterLocal,
                boundsHalfExtentsLocal = boundsHalfExtentsLocal,
                scaleMultiplier = safeScale,
                touchPaddingMeters = touchPaddingMeters
            )
            if (d < bestDist) {
                bestDist = d
                bestPoint = pt
                bestLocalY = (invRot * (pt - animalPoseInActivity.translation)).y
            }
        }

        val isHeadRegion = bestLocalY >= scaledCenter.y + scaledHalfY * 0.15f
        return HandTouchResult(
            isTouching = bestDist <= 0f,
            minDistanceMeters = bestDist,
            closestHandPoint = bestPoint,
            isHeadRegion = isHeadRegion
        )
    }

    /**
     * Smooth damped affectionate squash-stretch pulse multiplier while being petted.
     */
    fun computePetSquashStretch(
        elapsedSec: Float,
        durationSec: Float = 0.85f
    ): Vector3 {
        if (elapsedSec <= 0f || elapsedSec >= durationSec || durationSec <= 0f) {
            return Vector3(1f, 1f, 1f)
        }
        val t = (elapsedSec / durationSec).coerceIn(0f, 1f)
        val envelope = (1f - t) * (1f - t)
        val pulse = sin(t * 4.0 * PI).toFloat() * 0.085f * envelope
        val sy = (1f - pulse).coerceIn(0.86f, 1.14f)
        val sxz = (1f + pulse * 0.65f).coerceIn(0.90f, 1.12f)
        return Vector3(sxz, sy, sxz)
    }

    /**
     * Gentle affectionate yaw + roll nuzzle wiggle quaternion while being petted.
     */
    fun computePetWiggleRotation(
        elapsedSec: Float,
        durationSec: Float = 0.85f,
        maxYawDeg: Float = 10f,
        maxRollDeg: Float = 7f
    ): Quaternion {
        if (elapsedSec <= 0f || elapsedSec >= durationSec || durationSec <= 0f) {
            return Quaternion.Identity
        }
        val t = (elapsedSec / durationSec).coerceIn(0f, 1f)
        val envelope = sin(t * PI).toFloat() * (1f - 0.35f * t)
        val yawDeg = sin(t * 4.0 * PI).toFloat() * maxYawDeg * envelope
        val rollDeg = sin(t * 4.0 * PI + PI * 0.5).toFloat() * maxRollDeg * envelope
        val yawQ = Quaternion.fromAxisAngle(Vector3.Up, yawDeg)
        val rollQ = Quaternion.fromAxisAngle(Vector3(0f, 0f, 1f), rollDeg)
        return yawQ * rollQ
    }

    data class ShelfSlotLocalPose(
        val coasterPosition: Vector3,
        val entityPosition: Vector3,
        val rotation: Quaternion,
        val baseEntityScale: Float
    )

    /**
     * Computes the world pose and width of the floating 2-tier 3D wooden display stand
     * positioned cleanly to the left (-X) of the control panel with zero overlap.
     */
    fun computeShelfRackPoseBesidePanel(
        panelPoseInActivity: Pose,
        panelWidthWorldMeters: Float,
        panelHeightWorldMeters: Float,
        panelActivityScale: Float
    ): Pair<Pose, Float> {
        val rackWidth = (panelHeightWorldMeters * 1.12f).coerceIn(0.42f, 1.45f)
        val offsetX = -(panelWidthWorldMeters * 0.5f + 0.055f * panelActivityScale + rackWidth * 0.5f)
        val offsetY = 0.085f * rackWidth
        val offsetZ = 0.03f * panelActivityScale
        val rackPos = panelPoseInActivity.translation +
            (panelPoseInActivity.rotation * Vector3(offsetX, offsetY, offsetZ))
        return Pose(rackPos, panelPoseInActivity.rotation) to rackWidth
    }

    /**
     * Computes local slot position (with exact raw mesh base-center grounding & centering),
     * display rotation, and uniform scale relative to the unified 2-tier 3D shelf stand.
     */
    fun computeShelfSlotLocalPose(
        slotIndex: Int,
        rackWidthMeters: Float,
        shelfUnitScale: Float,
        modelForwardYawOffsetDeg: Float,
        shelfDisplayYawOffsetDeg: Float,
        modelBaseCenterRaw: Vector3 = Vector3.Zero,
        extraScaleMultiplier: Float = 1f,
        hoverLiftMeters: Float = 0f
    ): ShelfSlotLocalPose {
        val isTopRow = slotIndex <= 2
        val coasterXUnit: Float
        val coasterYUnit: Float
        if (isTopRow) {
            val col = slotIndex.coerceIn(0, 2)
            coasterXUnit = (col - 1) * 0.32f
            coasterYUnit = 0.043f
        } else {
            val col = (slotIndex - 3).coerceIn(0, 3)
            coasterXUnit = (col - 1.5f) * 0.25f
            coasterYUnit = -0.337f
        }
        val coasterPos = Vector3(
            x = coasterXUnit * rackWidthMeters,
            y = coasterYUnit * rackWidthMeters,
            z = 0f
        )
        val rotation = Quaternion.fromAxisAngle(
            Vector3.Up,
            modelForwardYawOffsetDeg + shelfDisplayYawOffsetDeg
        )
        val entityScale = shelfUnitScale * rackWidthMeters * extraScaleMultiplier
        val pivotComp = rotation * (modelBaseCenterRaw * entityScale)
        val entityPos = coasterPos + Vector3(0f, hoverLiftMeters, 0f) - pivotComp
        return ShelfSlotLocalPose(
            coasterPosition = coasterPos,
            entityPosition = entityPos,
            rotation = rotation,
            baseEntityScale = entityScale
        )
    }

    /**
     * Resolves a hit point on or directly above the 2-tier 3D shelf rack into slot index 0..6
     * (3 on top tier, 4 on bottom tier), allowing coaster/plank clicks beneath thin legs or
     * low-profile figurines to select the animal or mascot.
     */
    fun resolveShelfSlotFromRackHit(
        hitPosInActivity: Vector3,
        rackPoseInActivity: Pose,
        rackWidthMeters: Float
    ): Int? {
        if (rackWidthMeters <= 1e-4f) return null
        val localUnit = (rackPoseInActivity.rotation.inverse * (hitPosInActivity - rackPoseInActivity.translation)) *
            (1f / rackWidthMeters)
        if (abs(localUnit.z) > 0.22f) return null

        val isTopRow = when {
            localUnit.y in -0.025f..0.28f -> true
            localUnit.y in -0.405f..-0.095f -> false
            else -> return null
        }

        val slotCount = if (isTopRow) 3 else 4
        val maxDx = if (isTopRow) 0.145f else 0.115f
        val rowBase = if (isTopRow) 0 else 3

        var bestCol: Int? = null
        var bestDx = Float.POSITIVE_INFINITY
        for (col in 0 until slotCount) {
            val cx = if (isTopRow) (col - 1) * 0.32f else (col - 1.5f) * 0.25f
            val dx = abs(localUnit.x - cx)
            if (dx <= maxDx && dx < bestDx) {
                bestDx = dx
                bestCol = col
            }
        }
        return bestCol?.let { rowBase + it }
    }

    /**
     * Smoothly ramps an animal's scale from miniature shelf size to full room size
     * using smoothstep over [rampDistanceMeters] as it is pulled off the shelf.
     */
    fun computeShelfCarryScale(
        shelfScale: Float,
        fullRoomScale: Float,
        distanceFromShelfMeters: Float,
        rampDistanceMeters: Float = 0.30f
    ): Float {
        if (rampDistanceMeters <= 1e-4f) return fullRoomScale
        val raw = (distanceFromShelfMeters / rampDistanceMeters).coerceIn(0f, 1f)
        val smoothT = raw * raw * (3f - 2f * raw)
        return shelfScale + (fullRoomScale - shelfScale) * smoothT
    }

    /**
     * Computes vertical height offset above the landing floor/table surface for a gravity
     * drop followed by a soft settling bounce.
     */
    fun computeDropLandingOffsetY(
        elapsedSec: Float,
        startHeightAboveSurfaceMeters: Float,
        durationSec: Float = 0.28f
    ): Float {
        if (startHeightAboveSurfaceMeters <= 0.01f || elapsedSec >= durationSec || durationSec <= 0f) {
            return 0f
        }
        val t = (elapsedSec / durationSec).coerceIn(0f, 1f)
        return if (t <= 0.72f) {
            val u = t / 0.72f
            startHeightAboveSurfaceMeters * (1f - u * u)
        } else {
            val v = (t - 0.72f) / 0.28f
            val peak = minOf(0.035f, startHeightAboveSurfaceMeters * 0.14f)
            sin(v * PI).toFloat() * peak
        }
    }

    /**
     * Steps an animal's scale multiplier cleanly up ([direction] > 0) or down ([direction] < 0),
     * using finer increments below 1.0x, coarser steps above 2.0x, and snapping cleanly to 1.0x.
     */
    fun stepScaleMultiplier(
        currentMultiplier: Float,
        direction: Int,
        minMultiplier: Float = 0.25f,
        maxMultiplier: Float = 5.0f
    ): Float {
        val current = currentMultiplier.coerceIn(minMultiplier, maxMultiplier)
        if (direction == 0) return current
        val raw = if (direction > 0) {
            val step = when {
                current < 1.0f -> 0.15f
                current < 2.0f -> 0.25f
                else -> 0.50f
            }
            current + step
        } else {
            val step = when {
                current > 2.05f -> 0.50f
                current > 1.05f -> 0.25f
                else -> 0.15f
            }
            current - step
        }
        val rounded = kotlin.math.round(raw * 20f) / 20f
        val crossedOne = (raw - 1.0f) * (current - 1.0f) < 0f
        val snapped = if (crossedOne || abs(rounded - 1.0f) <= 0.06f) 1.0f else rounded
        return snapped.coerceIn(minMultiplier, maxMultiplier)
    }
}
