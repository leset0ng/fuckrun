package io.github.leset0ng.fuckrun.engine

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.lang.ref.WeakReference
import java.lang.reflect.Method

/**
 * Drives the fake track: captures run parameters from the start intent, loads the app's
 * offline config, then feeds synthesized platform Locations into the app's own
 * `LocationManager.handlePlatformLocation` at ~1 Hz (plus replacing any real GPS callbacks).
 *
 * Sequence (hookplan 01 §4/§7):
 *  startForegroundLocation (capture extras) -> startLocation(recordEveryFix=true) (begin)
 *  -> awaitRunStartLocation sees a <= 50 m fake fix immediately
 *  -> RuntimeCheatMonitor.onRunStarted (capture baseline steps) -> running
 */
object TrackDriver {
    /** Set by RunHooks; routes diagnostics into the LSPosed log. */
    @Volatile var log: ((String) -> Unit)? = null

    @Volatile var runActive = false
        private set

    @Volatile private var emitActive = false
    @Volatile private var paused = false
    @Volatile private var walker: RouteWalker? = null
    @Volatile private var walkerReady = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private var appLocMgrRef: WeakReference<Any>? = null
    private var handleMethod: Method? = null
    private var baseSteps = 0L
    private var lastEmitAtMs = 0L
    private var lastSample: RouteWalker.Sample? = null

    /** Called from the LocationForegroundService.startForegroundLocation hook. */
    fun configure(context: Context, fenceId: Long?, planId: Long?, targetDistance: Double) {
        Thread {
            try {
                val cfg = AppConfig.load(context, fenceId, planId)
                if (cfg == null) {
                    log?.invoke("TrackDriver: config load FAILED (fenceId=$fenceId planId=$planId) " +
                        "-- no walker, real GPS will pass through / giveUp in 40s")
                    return@Thread
                }
                val target = if (targetDistance > 0) targetDistance else deriveTarget(cfg)
                walker = RouteWalker(cfg.fence, target, deriveSpeed(cfg))
                walkerReady = true
                log?.invoke("TrackDriver: walker ready fence=${cfg.fence.fenceId} " +
                    "cps=${cfg.fence.checkpoints.size} unordered=${cfg.fence.unordered} " +
                    "target=$target speed=${deriveSpeed(cfg)}")
            } catch (t: Throwable) {
                log?.invoke("TrackDriver: configure failed: $t")
            }
        }.start()
    }

    private fun deriveTarget(cfg: LoadedConfig): Double {
        val plan = cfg.plan
        val min = plan?.minDistanceMeters ?: 0.0
        val max = plan?.maxDistanceMeters ?: 0.0
        return when {
            min > 0 && max > min -> minOf(min + 300.0, max - 100.0)
            min > 0 -> min + 500.0
            else -> 3000.0
        }
    }

    /** Middle of the plan pace window, clamped to 1.6–4.0 m/s; falls back to ~6'32"/km. */
    private fun deriveSpeed(cfg: LoadedConfig): Double {
        val plan = cfg.plan ?: return 2.55
        val lo = plan.paceMinSecPerKm
        val hi = plan.paceMaxSecPerKm
        if (lo <= 0 || hi <= 0 || hi <= lo) return 2.55
        return (1000.0 / ((lo + hi) / 2.0)).coerceIn(1.6, 4.0)
    }

    /** Called from the app LocationManager.startLocation hook (recordEveryFix == true). */
    fun begin(manager: Any?, handle: Method?) {
        appLocMgrRef = manager?.let { WeakReference(it) }
        handleMethod = handle
        if (handle == null) {
            log?.invoke("TrackDriver: begin with NULL handleMethod -- pump can never emit")
        } else if (!handle.isAccessible) {
            // Belt and braces: pump() reflects into a private app method.
            handle.isAccessible = true
        }
        emitActive = true
        log?.invoke("TrackDriver: begin (manager=${manager != null}, handle=${handle != null})")
        mainHandler.removeCallbacks(ticker)
        mainHandler.removeCallbacks(giveUp)
        mainHandler.postDelayed(ticker, 500)
        // If the config never loads (fresh install / cache miss), stop intercepting after
        // 40 s so the app falls back to real GPS instead of silently dropping every fix.
        mainHandler.postDelayed(giveUp, 40_000)
    }

    private val giveUp = Runnable {
        if (!walkerReady) {
            emitActive = false
            mainHandler.removeCallbacks(ticker)
            log?.invoke("TrackDriver: giveUp -- config never loaded in 40s, back to real GPS")
        }
    }

    fun isEmitting(): Boolean = emitActive

    fun stop() {
        emitActive = false
        runActive = false
        paused = false
        mainHandler.removeCallbacks(ticker)
    }

    fun markRunStarted(baselineSteps: Long) {
        baseSteps = baselineSteps
        runActive = true
    }

    fun markRunStopped() {
        runActive = false
    }

    fun markPaused(pausedNow: Boolean) {
        paused = pausedNow
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!emitActive) return
            pump()
            mainHandler.postDelayed(this, 1000)
        }
    }

    /** Independent 1 Hz trigger so the track flows even without any real GPS callback. */
    fun pump() {
        if (!emitActive || !walkerReady) return
        val mgr = appLocMgrRef?.get() ?: return
        val method = handleMethod ?: return
        try {
            method.invoke(mgr, Location("gps"))
        } catch (t: Throwable) {
            log?.invoke("TrackDriver: pump invoke FAILED: $t")
        }
    }

    /**
     * Called from the handlePlatformLocation hook. Returns the platform Location the app
     * should process (WGS-84 — the app converts it to GCJ-02 itself), or null to let the
     * real location through.
     */
    fun fakeLocation(template: Location?): Location? {
        if (!emitActive || !walkerReady) return null
        val w = walker ?: return null
        val now = System.currentTimeMillis()

        val previous = lastSample
        val sample: RouteWalker.Sample = when {
            paused && previous != null -> previous.copy(timestampMs = now)
            previous != null && now - lastEmitAtMs < 900 ->
                // Real GPS callbacks land between our ticks; replay the same sample to
                // avoid duplicate near-zero-distance points.
                previous.copy(timestampMs = now)
            else -> w.advance(now).also {
                lastEmitAtMs = now
                lastSample = it
            }
        }
        return build(template, sample)
    }

    private fun build(template: Location?, s: RouteWalker.Sample): Location {
        val (wLat, wLng) = Gcj02.gcj02ToWgs84(s.lat, s.lng)
        val loc = template ?: Location("gps")
        if (template != null) try { loc.reset() } catch (_: Throwable) {}
        // A fresh "gps" location that never went through a test provider: isMock() stays false.
        loc.provider = "gps"
        loc.latitude = wLat
        loc.longitude = wLng
        loc.accuracy = s.accuracyMeters.toFloat()
        loc.speed = s.speedMps.toFloat()
        loc.time = s.timestampMs
        loc.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        loc.bearing = 0f
        return loc
    }

    // ---- Step/cadence getters fed by the hooks on StepSensorManager ----
    // Return -1 to signal "use the original value".

    fun currentStepCount(): Long {
        val w = walker ?: return -1
        if (!runActive || paused) return -1
        return baseSteps + w.currentSteps()
    }

    fun currentCadence(): Int {
        val w = walker ?: return -1
        if (!runActive) return -1
        return if (paused) 0 else w.currentCadence()
    }
}
