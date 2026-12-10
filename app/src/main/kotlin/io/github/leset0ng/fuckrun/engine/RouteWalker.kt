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
 *  - every pass lands well inside the checkpoint trigger radius
 *  - the route wraps around (% route.size) so laps continue indefinitely; a fence with a
 *    single checkpoint gets an implicit orbit instead of freezing on the spot
 *  - gaussian micro-jitter on position/speed/accuracy/cadence to look organic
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

    private val rng = Random(System.nanoTime())
    private var route: List<DoubleArray> = routePoints(fence)
    private val strideMeters = 0.92
    private val cadenceBase = 168

    private var lat: Double
    private var lng: Double
    private var targetIdx: Int
    private var lastNowMs = 0L
    private var cumDistance = 0.0

    init {
        val start = route.first()
        lat = start[0]
        lng = start[1]
        targetIdx = if (route.size > 1) 1 else 0
    }

    fun advance(nowMs: Long): Sample {
        val dtMs = if (lastNowMs == 0L) 0L else (nowMs - lastNowMs).coerceIn(0L, 3000L)
        lastNowMs = nowMs

        val speed = targetSpeedMps + (rng.nextDouble() * 2 - 1) * 0.25
        val moveTarget = speed * dtMs / 1000.0
        var moved = 0.0
        var hops = 4 // snap across at most a few checkpoints per tick
        while (moveTarget - moved > 0.05 && hops-- > 0) {
            val tgt = route[targetIdx]
            val remain = haversine(lat, lng, tgt[0], tgt[1])
            // Aim 4 m short of the checkpoint centre so any trigger radius > 4 m passes.
            // snapAt must be strictly greater than aimAt: walking to exactly aimAt leaves
            // remain == aimAt + 1e-10 in double math, which used to make the stop test fail
            // forever and freeze the track (distance/step counters stalled mid-run).
            val aimAt = 4.0
            val snapAt = aimAt + 0.5
            if (remain <= snapAt) {
                // Advance the target without teleporting: jumping to the checkpoint centre
                // produced a 6-7 m single-tick displacement (~9 m/s), which trips the
                // server max-speed gate. Keep the position and turn toward the next point.
                targetIdx = (targetIdx + 1) % route.size
                // A single checkpoint would otherwise loop on itself forever and the
                // track would never move. Rebuild a small orbit so laps keep going.
                if (route.size == 1) orbit()
                continue
            }
            val step = min(moveTarget - moved, remain - aimAt)
            if (step < 1e-4) {
                // Cannot make meaningful progress toward this target; advance instead of spinning.
                targetIdx = (targetIdx + 1) % route.size
                if (route.size == 1) orbit()
                continue
            }
            val frac = step / remain
            val nLat = lat + (tgt[0] - lat) * frac
            val nLng = lng + (tgt[1] - lng) * frac
            cumDistance += haversine(lat, lng, nLat, nLng)
            lat = nLat
            lng = nLng
            moved += step
        }

        // organic GPS micro-jitter (~0.5 m) on the emitted coordinate
        val cosLat = cos(Math.toRadians(lat))
        val jLat = lat + rng.nextDouble() * 0.0000045
        val jLng = lng + rng.nextDouble() * (0.0000045 / cosLat)

        val accuracy = 5.0 + rng.nextDouble() * 3.0
        val cadence = cadenceBase + (rng.nextDouble() * 6 - 3).toInt()
        val steps = (cumDistance / strideMeters).toLong()
        return Sample(jLat, jLng, speed, accuracy, nowMs, cadence, cumDistance, steps)
    }

    /** Virtual checkpoints only — camera checkpoints can never be passed by GPS (hookplan 03 §B.1). */
    private fun routePoints(fence: FenceData): List<DoubleArray> {
        val virtual = fence.checkpoints.filter { it.virtual && it.radiusMeters > 0.0 }
        val cps = if (virtual.isNotEmpty()) virtual else fence.checkpoints
        return when {
            cps.isEmpty() -> circleAround(fence)
            fence.unordered || cps.size == 1 -> nearestNeighbour(centroid(fence.polygon), cps)
                .map { doubleArrayOf(it.lat, it.lng) }
            else -> cps.map { doubleArrayOf(it.lat, it.lng) }
        }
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
    private fun circleAround(fence: FenceData): List<DoubleArray> {
        val lats = fence.polygon.map { it[0] }
        val lngs = fence.polygon.map { it[1] }
        val cLat = lats.average()
        val cLng = lngs.average()
        val span = ((lats.max() - lats.min()) + (lngs.max() - lngs.min())) / 2.0
        val radius = (span / 4.0).coerceIn(0.0015, 0.0045) // ~170–500 m in degrees
        val points = ArrayList<DoubleArray>(12)
        for (i in 0 until 12) {
            val a = 2 * PI * i / 12
            points.add(doubleArrayOf(cLat + radius * cos(a), cLng + radius * kotlin.math.sin(a)))
        }
        return points
    }

    /** Rebuild a small orbit around the lone checkpoint so a single-checkpoint fence still laps. */
    private fun orbit() {
        val cLat = route[0][0]
        val cLng = route[0][1]
        val radiusDeg = 120.0 / 111_320.0
        val points = ArrayList<DoubleArray>(8)
        for (i in 0 until 8) {
            val a = 2 * PI * i / 8
            points.add(
                doubleArrayOf(
                    cLat + radiusDeg * cos(a),
                    cLng + radiusDeg * kotlin.math.sin(a) / cos(Math.toRadians(cLat)),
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
}
