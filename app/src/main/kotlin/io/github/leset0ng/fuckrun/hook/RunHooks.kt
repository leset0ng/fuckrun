package io.github.leset0ng.fuckrun.hook

import android.location.Location
import io.github.leset0ng.fuckrun.engine.TrackDriver
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Hooker

/**
 * All hooks, in four groups:
 *  A. environment detection bypass
 *  B. face verification bypass
 *  C. anti-cheat suppression
 *  D. fake track + step injection
 *
 * Note on Chain semantics: the intercept return value IS the new result (skipping the
 * original); call chain.proceed() explicitly to keep the original behaviour.
 */
class RunHooks(
    private val module: XposedInterface,
    private val loader: ClassLoader,
) {
    private val targets = Targets(loader) { msg -> module.log(android.util.Log.WARN, TAG, msg) }

    private fun install(method: java.lang.reflect.Executable?, id: String, hooker: Hooker) {
        if (method == null) {
            module.log(android.util.Log.WARN, TAG, "skip hook $id (target missing)")
            return
        }
        try {
            module.hook(method).setId(id).intercept(hooker)
        } catch (t: Throwable) {
            module.log(android.util.Log.ERROR, TAG, "hook failed: $id", t)
        }
    }

    fun installAll() {
        installEnvironmentHooks()
        installFaceHooks()
        installAntiCheatHooks()
        installTrackHooks()
        module.log(android.util.Log.INFO, TAG, "targets: ${targets.summary()}")
    }

    // ---------------------------------------------------------------
    // A. environment detection (root/magisk/emulator/dual-app/hook/vpn/proxy)
    // ---------------------------------------------------------------
    private fun installEnvironmentHooks() {
        // Covers both the pre-run gate and the in-run guard loop.
        install(targets.blockingDetails, "env.blockingDetails", Hooker { _ -> ArrayList<Any?>() })

        // Clean CheatCheckResult: also silences the LSPosed self-exposure scans.
        val ctor = targets.cheatCheckResultCtor
        val clean = targets.suspicionLevelClass?.enumConstants
            ?.firstOrNull { (it as Enum<*>).name == "CLEAN" }
        install(targets.performFullCheck, "env.performFullCheck", Hooker { chain ->
            if (ctor != null && clean != null) {
                ctor.isAccessible = true
                ctor.newInstance(clean, 0, ArrayList<Any?>(), false, false, false, false, false, false)
            } else {
                chain.proceed()
            }
        })
    }

    // ---------------------------------------------------------------
    // B. face verification (purely local facenet comparison)
    // ---------------------------------------------------------------
    private fun installFaceHooks() {
        // Never trigger mid-run checks (covers the 1 s ticker AND the pre-finish gate).
        install(targets.shouldTriggerFaceCheck, "face.shouldTrigger", Hooker { _ -> false })

        // Always pass the local comparison (pre-run gate + mid-run verification).
        val ctor = targets.offlineIdentityDecisionCtor
        install(targets.decideOfflineIdentity, "face.decideIdentity", Hooker { chain ->
            if (ctor != null) {
                ctor.isAccessible = true
                ctor.newInstance(true, 1.0f, 3, 3)
            } else {
                chain.proceed()
            }
        })
    }

    // ---------------------------------------------------------------
    // C. anti-cheat suppression
    // ---------------------------------------------------------------
    private fun installAntiCheatHooks() {
        // Kill all runtime cheat event types at the source.
        install(targets.monitorAddEvent, "cheat.addEvent", Hooker { _ -> null })

        // Stop the notification-bar "run flagged" path.
        install(targets.markAntiCheatViolation, "cheat.markViolation", Hooker { _ -> null })

        // Stop violations from ever entering pendingEvidence (violations[] source).
        install(targets.recordDetectedViolation, "cheat.recordDetected", Hooker { _ -> false })

        // isMock stays false no matter what.
        install(targets.appLocationIsMock, "cheat.isMock", Hooker { _ -> false })

        // 200 m rule set: never match any rule.
        val fiftyCtor = targets.fiftyMeterEvaluationCtor
        install(targets.fiftyMeterEvaluate, "cheat.fiftyMeter.evaluate", Hooker { chain ->
            val state = chain.getArg(0)
            if (fiftyCtor != null && state != null) {
                fiftyCtor.isAccessible = true
                fiftyCtor.newInstance(state, ArrayList<Any?>(), ArrayList<Any?>(), ArrayList<Any?>())
            } else {
                chain.proceed()
            }
        })

        // Cadence segment guard: never abnormal.
        val cadenceCtor = targets.cadenceEvaluationCtor
        install(targets.cadenceGuardEvaluate, "cheat.cadenceGuard.evaluate", Hooker { chain ->
            val state = chain.getArg(1)
            val sample = chain.getArg(2)
            if (cadenceCtor != null && state != null) {
                try {
                    cadenceCtor.isAccessible = true
                    cadenceCtor.newInstance(state, sample, null)
                } catch (_: Throwable) {
                    chain.proceed()
                }
            } else {
                chain.proceed()
            }
        })

        // Pace anomaly report gate: never report.
        install(targets.paceGateObserve, "cheat.paceGate.observe", Hooker { _ -> false })

        // Fence credit: keep the original Inside/Outside flow (the UI fence validation
        // depends on it) but force distance counting on so mileage never stalls.
        install(targets.updateFenceCredit, "cheat.updateFenceCredit", Hooker { chain ->
            val result = chain.proceed()
            try {
                val svc = chain.thisObject
                val m = svc.javaClass.declaredMethods.firstOrNull {
                    it.name == "setDistanceCountingEnabled" && it.parameterTypes.size == 2
                }
                m?.isAccessible = true
                m?.invoke(svc, true, "LOCAL_INSIDE")
            } catch (_: Throwable) {
            }
            result
        })

        // Final gate: strip violations from the submit payload so hasViolation stays "0".
        install(targets.submitPayload, "cheat.submitPayload", Hooker { chain ->
            val payload = chain.proceed() ?: return@Hooker null
            try {
                targets.gsonJsonArray?.getDeclaredConstructor()?.newInstance()?.let { arr ->
                    payload.javaClass.methods.firstOrNull {
                        it.name == "add" && it.parameterTypes.size == 2
                    }?.invoke(payload, "violations", arr)
                }
                payload.javaClass.methods.firstOrNull {
                    it.name == "addProperty" && it.parameterTypes.size == 2 &&
                        it.parameterTypes[0] == String::class.java &&
                        it.parameterTypes[1] == String::class.java
                }?.invoke(payload, "hasViolation", "0")
            } catch (_: Throwable) {
            }
            payload
        })
    }

    // ---------------------------------------------------------------
    // D. fake track + step injection
    // ---------------------------------------------------------------
    private fun installTrackHooks() {
        TrackDriver.log = { msg -> module.log(android.util.Log.INFO, TAG, msg) }

        // Capture run parameters from the start intent (12-arg private method).
        install(targets.startForegroundLocation, "track.startForegroundLocation", Hooker { chain ->
            val result = chain.proceed()
            try {
                val svc = chain.thisObject as? android.content.Context
                val fenceId = chain.getArg(6) as? Long
                val planId = chain.getArg(4) as? Long
                val target = chain.getArg(11) as? Double
                if (svc != null) {
                    TrackDriver.configure(
                        svc,
                        fenceId?.takeIf { it > 0 },
                        planId?.takeIf { it > 0 },
                        if (target != null && !target.isNaN() && target > 0) target else 0.0,
                    )
                }
            } catch (_: Throwable) {
            }
            result
        })

        // Start emission when the run-mode location stream starts (recordEveryFix=true
        // distinguishes it from AppLocationWarmup), and push the first fix immediately.
        install(targets.startLocation, "track.startLocation", Hooker { chain ->
            val result = chain.proceed()
            try {
                val everyFix = chain.getArg(2) as? Boolean == true
                if (everyFix && result == true) {
                    TrackDriver.begin(chain.thisObject, targets.handlePlatformLocation)
                    TrackDriver.pump()
                }
            } catch (_: Throwable) {
            }
            result
        })

        // Replace every platform location with our synthesized one while emitting.
        // While the config is still loading, drop real fixes so no genuine point can
        // enter the track and teleport to the route start.
        install(targets.handlePlatformLocation, "track.handlePlatformLocation", Hooker { chain ->
            val fake = TrackDriver.fakeLocation(chain.getArg(0) as? Location)
            when {
                fake != null -> chain.proceed(arrayOf(fake))
                TrackDriver.isEmitting() -> null
                else -> chain.proceed()
            }
        })

        install(targets.stopLocation, "track.stopLocation", Hooker { chain ->
            TrackDriver.stop()
            chain.proceed()
        })

        // Run lifecycle: capture the real baseline step count before run flags flip.
        install(targets.monitorOnRunStarted, "track.onRunStarted", Hooker { chain ->
            val baseline = try {
                val monitor = chain.thisObject
                val field = monitor.javaClass.declaredFields.firstOrNull {
                    it.name == "stepSensorManager"
                }
                field?.isAccessible = true
                val mgr = field?.get(monitor)
                val getter = mgr?.javaClass?.methods?.firstOrNull { it.name == "getSessionStepCount" }
                // runActive is still false here, so the hooked getter returns the real value.
                (getter?.invoke(mgr) as? Long) ?: 0L
            } catch (_: Throwable) {
                0L
            }
            val result = chain.proceed()
            TrackDriver.markRunStarted(baseline)
            result
        })

        install(targets.recorderStopRun, "track.recorderStopRun", Hooker { chain ->
            TrackDriver.markRunStopped()
            chain.proceed()
        })
        install(targets.recorderPauseRun, "track.recorderPauseRun", Hooker { chain ->
            val result = chain.proceed()
            TrackDriver.markPaused(true)
            result
        })
        install(targets.recorderResumeRun, "track.recorderResumeRun", Hooker { chain ->
            val result = chain.proceed()
            TrackDriver.markPaused(false)
            result
        })

        // Step counters: everything downstream reads these four getters.
        install(targets.getSessionStepCount, "steps.sessionStepCount", Hooker { chain ->
            val fake = TrackDriver.currentStepCount()
            if (fake >= 0) fake else chain.proceed()
        })
        install(targets.getCurrentCadence, "steps.currentCadence", Hooker { chain ->
            val fake = TrackDriver.currentCadence()
            if (fake >= 0) fake else chain.proceed()
        })
        install(targets.hasReliableStepData, "steps.hasReliableData", Hooker { chain ->
            if (TrackDriver.runActive) true else chain.proceed()
        })
        install(targets.getStepEvidence, "steps.stepEvidence", Hooker { chain ->
            val original = chain.proceed()
            if (!TrackDriver.runActive) return@Hooker original
            try {
                @Suppress("UNCHECKED_CAST")
                val map = (original as? MutableMap<String, String>) ?: LinkedHashMap()
                val steps = TrackDriver.currentStepCount()
                val cadence = TrackDriver.currentCadence()
                map["stepSensorTotal"] = steps.toString()
                map["stepDetectorCadenceSpm"] = cadence.toString()
                map["stepCounterCadenceSpm"] = cadence.toString()
                map["stepUploadCadenceSpm"] = cadence.toString()
                map["stepCadenceSource"] = "step_counter"
                map["stepRejectedEvents"] = "0"
                map["stepCounterResets"] = "0"
                map["stepCounterRegistered"] = "true"
                map["stepDetectorRegistered"] = "true"
                map["stepDataReliable"] = "true"
                return@Hooker map
            } catch (_: Throwable) {
                original
            }
        })
    }

    private companion object {
        const val TAG = "FuckRun"
    }
}
