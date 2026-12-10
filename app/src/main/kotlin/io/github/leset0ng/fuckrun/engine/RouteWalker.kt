package io.github.leset0ng.fuckrun.engine

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.PI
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
 *  so the track only has to enter the trigger circle — never the exact centre.
 *
 * Anti-overlay routing. A naive walker heads for each checkpoint *centre*, so every lap traces
 * the same polyline and stacked laps are a pixel-perfect repeat. Two independent sources of
 * variation break that:
 *
 *  1. Per-lap aim point. Each time a checkpoint becomes the target, a fresh point is drawn inside
 *     its trigger circle (0.30R–0.75R from the centre, uniform bearing) and the walker steers at
 *     it instead of the centre. The approach bearing and the chord through the circle therefore
 *     differ every lap, while the checkpoint still registers because the pass test is
 *     centre-relative and only needs `distance <= radius`.
 *
 *  2. Per-leg bend. The straight hop between two circles is replaced by one or two perpendicularly
 *     offset nodes, so the connecting legs differ as well. Offsets are capped by a fraction of the
 *     leg length and an absolute ceiling, and are rejected when they would leave the fence polygon
 *     (outside the fence `DistanceAccumulationGate` stops crediting distance — hookplan 01 §7.5)
 *     or stray into a *different* checkpoint's trigger circle (which would pass it early).
 *
 * Retargeting is driven by distance to the circle CENTRE, never to the aim point: the app's pass
 * test is centre-relative, so the aim point only decides the approach direction.
 *
 * Laps: the waypoint list wraps (% size) so a run can continue indefinitely. Note the app only
 * reports checkpoints that are still absent from `passedCheckpointIds`, and that set is cleared
 * only on a new config or on destroy — so after one full lap no further checkpoint events fire,
 * while distance, steps and pace keep accumulating. That is the intended behaviour.
 */
class RouteWalker(
    private val fence: FenceData,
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

    /** A transient steering point on the current leg: a bend node or the aim point. */
    private class Node(val lat: Double, val lng: Double)

    private val rng = Random(System.nanoTime())
    private var route: List<Waypoint> = routePoints(fence)
    private val strideMeters = 0.92
    private val cadenceBase = 168

    private var lat: Double
    private var lng: Double
    private var targetIdx: Int

    /** Steering points for the leg in progress; the last entry is always the aim point. */
    private var pending: MutableList<Node> = ArrayList(3)

    private var lastNowMs = 0L
    private var cumDistance = 0.0

    init {
        val start = route.first()
        lat = start.lat
        lng = start.lng
        targetIdx = if (route.size > 1) 1 else 0
        rebuildLeg()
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
            // Retarget on distance to the CENTRE. The app passes a checkpoint when
            // `distanceMeters(checkpoint, point) <= triggerRadiusMeters` (FenceGeometry.java:89),
            // so the aim point must never gate this decision — it only steers the approach.
            // 0.8R leaves a margin for the emitted jitter while staying strictly inside the circle.
            if (haversine(lat, lng, tgt.lat, tgt.lng) <= passRadius(tgt.radiusMeters) &&
                skips < maxSkips
            ) {
                advanceTarget()
                skips++
                continue
            }
            // Consume bend nodes as they are reached. The final entry is the aim point and is
            // never popped: arriving there is handled by the centre check above.
            if (pending.size > 1 &&
                haversine(lat, lng, pending[0].lat, pending[0].lng) <= NODE_REACHED_METERS
            ) {
                pending.removeAt(0)
                continue
            }
            val node = pending.firstOrNull()
            if (node == null) {
                // No steering point left (should not happen): retarget rather than stall.
                advanceTarget()
                skips++
                hops--
                continue
            }
            val remain = haversine(lat, lng, node.lat, node.lng)
            if (remain < 1e-4) {
                if (pending.size > 1) pending.removeAt(0) else advanceTarget()
                skips++
                hops--
                continue
            }
            val step = min(moveTarget - moved, remain)
            val frac = step / remain
            val nLat = lat + (node.lat - lat) * frac
            val nLng = lng + (node.lng - lng) * frac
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
        rebuildLeg()
    }

    // ---- Per-leg geometry -------------------------------------------------------------

    /** Draw this leg's steering points: optional bend nodes, then a fresh aim inside the circle. */
    private fun rebuildLeg() {
        pending = ArrayList(3)
        val tgt = route[targetIdx]
        val aim = aimPoint(tgt)
        for (bend in bendNodes(tgt, aim)) pending.add(bend)
        pending.add(Node(aim.first, aim.second))
    }

    /**
     * A point on the retarget ring to steer at, re-drawn every lap so the approach bearing differs.
     *
     * The band straddles [PASS_RADIUS_FRACTION] on purpose: aiming outside the ring means the walker
     * crosses the ring on the way in and retargets there, aiming on it means it arrives and
     * retargets there — either way the entry point lands on the ring at the drawn bearing, so
     * "walk to the aim point" and "retarget inside 0.8R" describe the same movement.
     *
     * Shallow entry is deliberate. Every lap must still reach the circle, and the deeper it goes the
     * more all laps converge on the centre; staying near the rim is what turns a random bearing into
     * a visibly different chord through the circle. The band also stops short of the radius edge,
     * where the ~0.5 m emitted jitter could push a sample back outside and cost the lap.
     */
    private fun aimPoint(w: Waypoint): Pair<Double, Double> {
        if (w.radiusMeters <= 0.0) return w.lat to w.lng
        repeat(AIM_ATTEMPTS) {
            val dist = aimDistance(w)
            val p = offsetPoint(w.lat, w.lng, dist, 2 * PI * rng.nextDouble())
            if (acceptable(p.first, p.second, w)) return p
        }
        // Dense fences defeat the random draw: with heavily overlapping trigger circles most of the
        // ring sits inside a neighbour's circle. Never fall back to the centre — that restores the
        // dead-straight approach this change exists to remove. Sweep bearings instead and take the
        // roomiest one, which keeps the entry direction varying lap to lap even when nothing is
        // strictly clear.
        val dist = aimDistance(w)
        val start = 2 * PI * rng.nextDouble()
        var best: Pair<Double, Double>? = null
        var bestClearance = -1.0
        for (i in 0 until AIM_SWEEP) {
            val p = offsetPoint(w.lat, w.lng, dist, start + 2 * PI * i / AIM_SWEEP)
            if (!insidePolygon(p.first, p.second)) continue
            val clearance = neighbourClearance(p.first, p.second, w)
            if (clearance > bestClearance) {
                bestClearance = clearance
                best = p
            }
        }
        return best ?: (w.lat to w.lng)
    }

    private fun aimDistance(w: Waypoint): Double =
        passRadius(w.radiusMeters) * (AIM_MIN_FRACTION + rng.nextDouble() * (AIM_MAX_FRACTION - AIM_MIN_FRACTION))

    /** Smallest gap between a point and any neighbour trigger circle; negative means inside one. */
    private fun neighbourClearance(lat: Double, lng: Double, tgt: Waypoint): Double {
        var min = Double.MAX_VALUE
        for (w in route) {
            if (w === tgt) continue
            min = minOf(min, haversine(lat, lng, w.lat, w.lng) - w.radiusMeters)
        }
        return if (min == Double.MAX_VALUE) Double.MAX_VALUE else min
    }

    /**
     * Perpendicular bend nodes for the leg from the current position to [aim], so the connecting
     * hop between two circles does not repeat either. Returns an empty list (straight leg) when the
     * leg is too short to bend, or when no candidate survives [acceptable].
     */
    private fun bendNodes(tgt: Waypoint, aim: Pair<Double, Double>): List<Node> {
        val segLen = haversine(lat, lng, aim.first, aim.second)
        if (segLen < MIN_BEND_LEG_METERS) return emptyList()
        val count = if (segLen >= LONG_BEND_LEG_METERS) 2 else 1
        val perp = bearingTo(lat, lng, aim.first, aim.second) + PI / 2.0
        val cap = (segLen * MAX_BEND_FRACTION).coerceAtMost(MAX_BEND_METERS)
        val nodes = ArrayList<Node>(count)
        for (i in 1..count) {
            val t = i.toDouble() / (count + 1)
            val baseLat = lat + (aim.first - lat) * t
            val baseLng = lng + (aim.second - lng) * t
            val startSign = if (rng.nextBoolean()) 1.0 else -1.0
            var sign = startSign
            var amp = (0.3 + rng.nextDouble() * 0.7) * cap
            var node: Node? = null
            var attempt = 0
            while (attempt < BEND_ATTEMPTS && amp >= MIN_BEND_METERS) {
                val p = offsetPoint(baseLat, baseLng, amp * sign, perp)
                if (acceptable(p.first, p.second, tgt)) {
                    node = Node(p.first, p.second)
                    break
                }
                // Try the other side first, then shrink the amplitude.
                if (sign == startSign) sign = -startSign else { sign = startSign; amp *= 0.5 }
                attempt++
            }
            // A partial bend looks like a wobble, so drop the whole leg back to a straight line.
            if (node == null) return emptyList()
            nodes.add(node)
        }
        return nodes
    }

    /**
     * Reject a candidate steering point that would leave the fence polygon or that already sits
     * inside a different checkpoint's trigger circle.
     *
     * Fence: `DistanceAccumulationGate` only credits distance while `isInCampus` holds, so a node
     * outside the polygon would silently discard that part of the run (hookplan 01 §7.5).
     *
     * Neighbour circles: `FenceManagerKt.checkpointCandidates` returns *every* unpassed checkpoint
     * in FREE mode, so a leg cutting through another circle passes it early and reshuffles the lap.
     * In ORDERED mode only the lowest-order candidate exists and this check is merely harmless.
     */
    private fun acceptable(lat: Double, lng: Double, tgt: Waypoint): Boolean {
        if (!insidePolygon(lat, lng)) return false
        for (w in route) {
            if (w === tgt) continue
            if (haversine(lat, lng, w.lat, w.lng) <= w.radiusMeters * NEIGHBOUR_CLEAR_FRACTION) {
                return false
            }
        }
        return true
    }

    /**
     * Ray casting on the lat/lng plane, mirroring `FenceGeometry.isInsidePolygon`
     * (FenceGeometry.java:66-87) so our idea of "inside" matches the app's exactly.
     * A polygon too short to close cannot restrict anything, so treat it as inside.
     */
    private fun insidePolygon(lat: Double, lng: Double): Boolean {
        val poly = fence.polygon
        if (poly.size < 3) return true
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val yI = poly[i][0]
            val xI = poly[i][1]
            val yJ = poly[j][0]
            val xJ = poly[j][1]
            if ((xI > lng) != (xJ > lng)) {
                if (lat < (yJ - yI) * (lng - xI) / (xJ - xI) + yI) inside = !inside
            }
            j = i
        }
        return inside
    }

    /** Initial bearing from one point to another, radians clockwise from north. */
    private fun bearingTo(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLng = Math.toRadians(lng2 - lng1)
        val y = sin(dLng) * cos(Math.toRadians(lat2))
        val x = cos(Math.toRadians(lat1)) * sin(Math.toRadians(lat2)) -
            sin(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * cos(dLng)
        return atan2(y, x)
    }

    /** Offset a coordinate by [meters] along [bearing] (radians clockwise from north). */
    private fun offsetPoint(
        lat: Double,
        lng: Double,
        meters: Double,
        bearing: Double,
    ): Pair<Double, Double> {
        val dLat = meters * cos(bearing) / 111_320.0
        val dLng = meters * sin(bearing) / (111_320.0 * cos(Math.toRadians(lat)))
        return (lat + dLat) to (lng + dLng)
    }

    // ---- Route construction -----------------------------------------------------------

    /**
     * Distance from a waypoint's centre at which we consider it handled.
     *
     * Sits at 0.8R but is pulled in by [JITTER_MARGIN_METERS] so that the emitted coordinate, which
     * carries up to ~0.5 m of jitter on top of the internal position, still lands inside the real
     * trigger radius. Without the clamp a small radius (say 2 m) would put the retarget ring so
     * close to the edge that the jitter could leave the circle and cost the lap. The result stays
     * strictly between 0 and the radius: 0 would freeze the track, and anything >= radius would
     * retarget before the app could ever register the pass.
     */
    private fun passRadius(radiusMeters: Double): Double {
        val r = radiusMeters
        if (r <= 0.0) return 0.5
        val jitterSafe = maxOf(r - JITTER_MARGIN_METERS, r * 0.5)
        return minOf(maxOf(r * PASS_RADIUS_FRACTION, 0.5), jitterSafe, r * 0.9)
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
        var curLat = start.first
        var curLng = start.second
        while (remaining.isNotEmpty()) {
            val best = remaining.minBy { haversine(curLat, curLng, it.lat, it.lng) }
            ordered.add(best)
            remaining.remove(best)
            curLat = best.lat
            curLng = best.lng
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

        /** Retarget ring as a fraction of the real trigger radius; must stay below 1.0. */
        const val PASS_RADIUS_FRACTION = 0.8

        /**
         * Headroom kept between the retarget ring and the real trigger radius so the emitted
         * coordinate jitter (~0.5 m) can never push a sample outside the circle.
         */
        const val JITTER_MARGIN_METERS = 2.0

        /**
         * Aim band, as a fraction of the RETARGET RING (not the raw radius). Straddles 1.0 so the
         * aim point sits on the ring rather than inside it: an aim point well inside the ring would
         * be reached before the ring test fires and would only contribute a bearing.
         */
        const val AIM_MIN_FRACTION = 1.00
        const val AIM_MAX_FRACTION = 1.10
        const val AIM_ATTEMPTS = 6

        /** Bearings swept when the random draw is fully blocked by neighbour circles. */
        const val AIM_SWEEP = 16

        /** Legs shorter than this stay straight: bending them only reads as a wobble. */
        const val MIN_BEND_LEG_METERS = 25.0
        const val LONG_BEND_LEG_METERS = 90.0

        /** Perpendicular offset cap: a fraction of the leg, then an absolute ceiling. */
        const val MAX_BEND_FRACTION = 0.06
        const val MAX_BEND_METERS = 12.0
        const val MIN_BEND_METERS = 1.5
        const val BEND_ATTEMPTS = 6

        /** A steering node counts as reached within this distance. */
        const val NODE_REACHED_METERS = 0.5

        /** Neighbour circles are avoided out to this fraction of their trigger radius. */
        const val NEIGHBOUR_CLEAR_FRACTION = 0.9
    }
}
