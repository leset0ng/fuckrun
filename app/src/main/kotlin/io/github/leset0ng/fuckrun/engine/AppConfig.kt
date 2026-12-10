package io.github.leset0ng.fuckrun.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Reads the app's offline config cache (see evidence/work/hookplan/03-config-route.md §A):
 * `<noBackupFilesDir>/campus-run-config/<sha256(backend,schoolId,studentId)>.json`, wrapped as
 * `{formatVersion, scope, savedAtMillis, configuration:{payload, digest}}`.
 *
 * We only read; the digest stays intact and the app keeps trusting its own cache.
 * All coordinates here are GCJ-02.
 */
data class CheckpointData(
    val id: String,
    val lat: Double,
    val lng: Double,
    val radiusMeters: Double,
    val order: Int,
    val virtual: Boolean,
)

data class FenceData(
    val fenceId: String,
    val polygon: List<DoubleArray>,        // [lat, lng] pairs
    val checkpoints: List<CheckpointData>, // sorted by order
    val unordered: Boolean,
)

data class PlanData(
    val minDistanceMeters: Double,
    val maxDistanceMeters: Double, // <= 0 when absent
    val paceMinSecPerKm: Double,   // fastest pace (smaller = faster)
    val paceMaxSecPerKm: Double,   // slowest pace
)

data class LoadedConfig(val fence: FenceData, val plan: PlanData?)

object AppConfig {
    private const val DIR = "campus-run-config"

    fun load(context: Context, fenceId: Long?, planId: Long?): LoadedConfig? {
        return try {
        val dir = File(context.applicationContext.noBackupFilesDir, DIR)
        val files = dir.listFiles { f -> f.name.endsWith(".json") } ?: return null
        for (f in files.sortedByDescending { it.lastModified() }) {
            try {
                val root = JSONObject(f.readText())
                if (root.optString("formatVersion") != "1") continue
                val payload = root.getJSONObject("configuration").getJSONObject("payload")
                val fence = parseFences(payload.optJSONArray("fences"), fenceId) ?: continue
                val plan = parsePlans(payload.optJSONArray("plans"), planId)
                return LoadedConfig(fence, plan)
            } catch (_: Throwable) {
                // try next file
            }
        }
        null
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseFences(arr: JSONArray?, fenceId: Long?): FenceData? {
        if (arr == null) return null
        var fallback: FenceData? = null
        for (i in 0 until arr.length()) {
            try {
                val bundle = arr.getJSONObject(i)
                val area = bundle.getJSONObject("area")
                val fid = area.optString("fenceId")
                val polygon = ArrayList<DoubleArray>()
                area.optJSONArray("coordinates")?.let { cs ->
                    for (j in 0 until cs.length()) {
                        val p = cs.getJSONObject(j)
                        polygon.add(doubleArrayOf(p.optDouble("latitude"), p.optDouble("longitude")))
                    }
                }
                if (polygon.size < 3) continue

                val cps = ArrayList<CheckpointData>()
                bundle.optJSONArray("checkpoints")?.let { csa ->
                    for (j in 0 until csa.length()) {
                        val c = csa.getJSONObject(j)
                        val type = c.optString("checkpointType", "1").trim().uppercase()
                        val virtual = type == "1" || type == "VIRTUAL" ||
                            type == "VIRTUAL_CHECKPOINT" || type == "虚拟打卡点"
                        cps.add(
                            CheckpointData(
                                id = c.optString("checkpointId"),
                                lat = c.optDouble("latitude"),
                                lng = c.optDouble("longitude"),
                                radiusMeters = c.optDouble("triggerRadiusMeters", 30.0),
                                order = c.optInt("order", j),
                                virtual = virtual,
                            )
                        )
                    }
                }
                cps.sortBy { it.order }
                // null / true -> FREE mode, only explicit false means ordered
                val unordered = bundle.optBoolean("checkpointUnordered", true)
                val data = FenceData(fid, polygon, cps, unordered)
                if (fenceId != null && fid == fenceId.toString()) return data
                if (fallback == null) fallback = data
            } catch (_: Throwable) {
                // skip malformed fence
            }
        }
        return fallback
    }

    private fun parsePlans(arr: JSONArray?, planId: Long?): PlanData? {
        if (arr == null) return null
        for (i in 0 until arr.length()) {
            try {
                val rules = arr.getJSONObject(i).optJSONObject("rules") ?: continue
                if (planId != null && rules.optString("planId") != planId.toString()) continue
                return PlanData(
                    minDistanceMeters = parseDistance(rules.optString("minDistance", "")),
                    maxDistanceMeters = parseDistance(rules.optString("maxDistance", "")),
                    paceMinSecPerKm = parsePace(rules.optString("minPace", "")),
                    paceMaxSecPerKm = parsePace(rules.optString("maxPace", "")),
                )
            } catch (_: Throwable) {
                // skip malformed plan
            }
        }
        return null
    }

    /** "3.0" km when <= 50 else meters; empty/invalid -> 0. (hookplan 03 §A.6) */
    private fun parseDistance(raw: String): Double {
        val v = raw.trim().toDoubleOrNull() ?: return 0.0
        return when {
            v <= 0.0 -> 0.0
            v <= 50.0 -> v * 1000.0
            else -> v
        }
    }

    /** "6:30" / "6.5" minutes -> seconds/km; values > 30 are already seconds. */
    private fun parsePace(raw: String): Double {
        val s = raw.trim()
        if (s.isEmpty()) return 0.0
        if (s.contains(":")) {
            val parts = s.split(":")
            val m = parts.getOrNull(0)?.trim()?.toDoubleOrNull() ?: return 0.0
            val sec = parts.getOrNull(1)?.trim()?.toDoubleOrNull() ?: 0.0
            return if (m > 0) m * 60.0 + sec else 0.0
        }
        val v = s.toDoubleOrNull() ?: return 0.0
        return when {
            v <= 0.0 -> 0.0
            v <= 30.0 -> v * 60.0
            else -> v
        }
    }
}
