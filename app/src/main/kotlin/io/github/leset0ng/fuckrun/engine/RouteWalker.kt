package io.github.leset0ng.fuckrun.engine

import kotlin.math.cos
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Streaming track walker in GCJ-02 space: one sample per advance() call (~1 Hz).
 *
 * Constraints implemented (evidence/work/hookplan/01-location.md §7.4, 03-config-route.md §E,
 * 04-server-thresholds.md):
 *  - speed well under 8 m/s (pace report gate) and inside plan pace range
 *  - accuracy 5–8 m (< 30 m gate, < 12 m recovery gate, < 10 m pace-gate accuracy)
 *  - cadence ~168 spm (< 240 cap, < 188/198 server thresholds)
 *  - stride ~0.92 m (< 1.4/1.5 server thresholds, keeps 200 m segments sane)
 *  - 200 m segments take ~75 s: avoids S1 (<32 s) / S2 (<40 steps) / S3 (<24 s) / S6 (>50% delta)
 *  - gaussian micro-jitter on position/speed/accuracy/cadence to look organic
 *
 * Checkpoint semantics (FenceGeometry.isCheckpointReached):
 *  `distanceMeters(checkpoint, point) <= checkpoint.triggerRadiusMeters`
 *  so the track only has to enter the trigger circle — never the exact centre. Each waypoint
 *  therefore carries its own radius and the walker retargets as soon as it is comfortably
 *  inside, which keeps the travelled path close to the real checkpoint chain.
 *
 * Laps: the waypoint list wraps (% size) so a run can continue indefinitely. Note the app only
 * reports checkpoints that are still absent from `passedCheckpointIds`, and that set is cleared
 * only on a new config or on destroy — so after one full lap no further checkpoint events fire,
 * while distance, steps and pace keep accumulating. That is the intended behaviour.
 */
class RouteWalker(
    fence: FenceData,
    @Suppress("unused") private val targetDistanceMeters: Double,
    private val targetSpeedMps: Double,
) {
    data class Sample(
        val lat: Double,
        val lng: Double,
        val speedMps: Double,
        val accuracyMeters: Double,
        val timestampMs: Long,
        val cadenceSpm: Int,
        val cumulativeDistanceMeters: Double,
        val cumulativeSteps: Long,
    )

    /** One target on the track plus the radius that counts as "reached" for it. */
    private class Waypoint(val lat: Double, val lng: Double, val radiusMeters: Double)

    private val rng = Random(System.nanoTime())
    private var route: List<Waypoint> = routePoints(fence)
    private val strideMeters = 0.92
    private val cadenceBase = 168

    private var lat: Double
    private var lng: Double
    private var targetIdx: Int
    private var lastNowMs = 0L
    private var cumDistance = 0.0

    init {
        val start = route.first()
        lat = start.lat
        lng = start.lng
        targetIdx = if (route.size > 1) 1 else 0
    }

    fun advance(nowMs: Long): Sample {
        val dtMs = if (lastNowMs == 0L) 0L else (nowMs - lastNowMs).coerceIn(0L, 3000L)
        lastNowMs = nowMs

        val speed = targetSpeedMps + (rng.nextDouble() * 2 - 1) * 0.25
        val moveTarget = speed * dtMs / 1000.0
        var moved = 0.0
        // Separate budgets: skips must never eat the movement hops, otherwise a dense cluster of
        // overlapping trigger circles would burn the whole tick retargeting and stand still.
        var hops = 8
        var skips = 0
        val maxSkips = route.size + 1
        while (moveTarget - moved > 0.05 && hops > 0) {
            val tgt = route[targetIdx]
            val remain = haversine(lat, lng, tgt.lat, tgt.lng)
            // Retarget as soon as we are inside the trigger circle: the app passes on
            // distance <= radius (FenceGeometry.isCheckpointReached), so walking the remaining
            // radius to the exact centre is wasted distance. Half the radius leaves a wide margin
            // for the emitted jitter while still cutting the approach short.
            val passAt = passRadius(tgt.radiusMeters)
            if (remain <= passAt && skips < maxSkips) {
                advanceTarget()
                skips++
                continue
            }
            // Walk toward the centre. When every remaining circle already contains us, `remain`
            // is tiny but the loop still moves, which is what keeps the track alive.
            val step = min(moveTarget - moved, remain)
            if (step < 1e-4) {
                advanceTarget()
                skips++
                hops--
                continue
            }
            val frac = step / remain
            val nLat = lat + (tgt.lat - lat) * frac
            val nLng = lng + (tgt.lng - lng) * frac
            cumDistance += haversine(lat, lng, nLat, nLng)
            lat = nLat
            lng = nLng
            moved += step
            hops--
        }

        // Organic GPS micro-jitter (~0.5 m) on the emitted coordinate
        if (moved < 1e-6) {
            // Guaranteed progress: whatever the geometry, the track must never stand still
            // (a frozen position is what made the app report 0.245 m/s for the rest of a run).
            val nudge = (speed * dtMs / 1000.0).coerceAtLeast(0.5)
            val heading = 2 * PI * rng.nextDouble()
            val dLat = nudge * cos(heading) / 111_320.0
            val dLng = nudge * sin(heading) / (111_320.0 * cos(Math.toRadians(lat)))
            cumDistance += nudge
            lat += dLat
            lng += dLng
        }
        val cosLat = cos(Math.toRadians(lat))
        val jLat = lat + rng.nextDouble() * 0.0000045
        val jLng = lng + rng.nextDouble() * (0.0000045 / cosLat)

        val accuracy = 5.0 + rng.nextDouble() * 3.0
        val cadence = cadenceBase + (rng.nextDouble() * 6 - 3).toInt()
        val steps = (cumDistance / strideMeters).toLong()
        return Sample(jLat, jLng, speed, accuracy, nowMs, cadence, cumDistance, steps)
    }

    private fun advanceTarget() {
        targetIdx = (targetIdx + 1) % route.size
        // A single waypoint would otherwise loop on itself forever and never move.
        if (route.size == 1) orbit()
    }

    /**
     * Distance at which we consider a waypoint handled. Must stay strictly between 0 and the
     * real trigger radius: 0 would freeze the track, and anything >= radius would retarget
     * before the app could ever register the pass.
     */
    private fun passRadius(radiusMeters: Double): Double {
        val r = radiusMeters
        if (r <= 0.0) return 0.5
        return (r * 0.5).coerceIn(0.5, r * 0.9)
    }

    /** Virtual checkpoints only — camera checkpoints can never be passed by GPS (hookplan 03 §B.1). */
    private fun routePoints(fence: FenceData): List<Waypoint> {
        val virtual = fence.checkpoints.filter { it.virtual && it.radiusMeters > 0.0 }
        val cps = if (virtual.isNotEmpty()) virtual else fence.checkpoints
        val ordered = when {
            cps.isEmpty() -> return circleAround(fence)
            fence.unordered || cps.size == 1 ->
                nearestNeighbour(centroid(fence.polygon), cps)
            else -> cps
        }
        return dedupe(ordered.map { Waypoint(it.lat, it.lng, it.radiusMeters) })
    }

    /**
     * Collapse waypoints whose trigger circles already overlap: standing inside one passes both,
     * so keeping them separate would only make the walker retarget in place and never move.
     */
    private fun dedupe(points: List<Waypoint>): List<Waypoint> {
        if (points.size < 2) return points
        val kept = ArrayList<Waypoint>(points.size)
        for (p in points) {
            val dup = kept.any { k ->
                haversine(k.lat, k.lng, p.lat, p.lng) <
                    minOf(passRadius(k.radiusMeters), passRadius(p.radiusMeters))
            }
            if (!dup) kept.add(p)
        }
        return kept
    }

    private fun centroid(polygon: List<DoubleArray>): Pair<Double, Double> =
        polygon.map { it[0] }.average() to polygon.map { it[1] }.average()

    private fun nearestNeighbour(
        start: Pair<Double, Double>,
        cps: List<CheckpointData>,
    ): List<CheckpointData> {
        val remaining = cps.toMutableList()
        val ordered = ArrayList<CheckpointData>(cps.size)
        var lat = start.first
        var lng = start.second
        while (remaining.isNotEmpty()) {
            val best = remaining.minBy { haversine(lat, lng, it.lat, it.lng) }
            ordered.add(best)
            remaining.remove(best)
            lat = best.lat
            lng = best.lng
        }
        return ordered
    }

    /** Fallback loop when the fence has no usable checkpoints. */
    private fun circleAround(fence: FenceData): List<Waypoint> {
        val lats = fence.polygon.map { it[0] }
        val lngs = fence.polygon.map { it[1] }
        val cLat = lats.average()
        val cLng = lngs.average()
        val span = ((lats.max() - lats.min()) + (lngs.max() - lngs.min())) / 2.0
        val radius = (span / 4.0).coerceIn(0.0015, 0.0045) // ~170–500 m in degrees
        val points = ArrayList<Waypoint>(12)
        for (i in 0 until 12) {
            val a = 2 * PI * i / 12
            points.add(
                Waypoint(cLat + radius * cos(a), cLng + radius * sin(a), SYNTHETIC_RADIUS_METERS)
            )
        }
        return points
    }

    /** Rebuild a small orbit around the lone checkpoint so a single-checkpoint fence still laps. */
    private fun orbit() {
        val cLat = route[0].lat
        val cLng = route[0].lng
        val radiusDeg = 120.0 / 111_320.0
        val points = ArrayList<Waypoint>(8)
        for (i in 0 until 8) {
            val a = 2 * PI * i / 8
            points.add(
                Waypoint(
                    cLat + radiusDeg * cos(a),
                    cLng + radiusDeg * sin(a) / cos(Math.toRadians(cLat)),
                    SYNTHETIC_RADIUS_METERS,
                )
            )
        }
        route = points
        targetIdx = 1
    }

    fun haversine(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    fun currentDistance(): Double = cumDistance

    fun currentSteps(): Long = (cumDistance / strideMeters).toLong()

    fun currentCadence(): Int = cadenceBase + (rng.nextDouble() * 6 - 3).toInt()

    private companion object {
        /** Synthetic waypoints have no server-side radius; any value above 2 m keeps laps moving. */
        const val SYNTHETIC_RADIUS_METERS = 30.0
    }
}
