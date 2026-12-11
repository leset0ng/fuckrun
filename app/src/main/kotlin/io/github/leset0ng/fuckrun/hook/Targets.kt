package io.github.leset0ng.fuckrun.hook

import java.lang.reflect.Constructor
import java.lang.reflect.Method

/**
 * Resolves the target app's classes/methods by name. All lookups are best-effort:
 * a missed target only disables one specific hook and gets logged.
 */
class Targets(private val loader: ClassLoader, private val log: (String) -> Unit) {

    private fun findClass(name: String): Class<*>? = try {
        Class.forName(name, false, loader)
    } catch (t: Throwable) {
        null
    }

    private fun Class<*>.findMethod(name: String, paramCount: Int): Method? =
        (declaredMethods + methods).distinct()
            .filter { it.name == name && it.parameterTypes.size == paramCount }
            .firstOrNull()
            ?.apply {
                // Targets like handlePlatformLocation are PRIVATE; reflective invoke()
                // throws IllegalAccessException without this, which TrackDriver.pump
                // used to swallow silently (the track never moved).
                isAccessible = true
            }
            .also { if (it == null) log("missing method $canonicalName#$name/$paramCount") }

    private fun Class<*>.findConstructor(paramCount: Int): Constructor<*>? =
        declaredConstructors.firstOrNull { it.parameterTypes.size == paramCount }
            .also { if (it == null) log("missing ctor $canonicalName/$paramCount") }

    // --- location pipeline ---
    val appLocationManager = findClass("com.example.xyp.location.LocationManager")
    val startLocation = appLocationManager?.findMethod("startLocation", 3)
    val handlePlatformLocation = appLocationManager?.findMethod("handlePlatformLocation", 1)
    val stopLocation = appLocationManager?.findMethod("stopLocation", 0)

    val foregroundService = findClass("com.example.xyp.location.LocationForegroundService")
    val startForegroundLocation = foregroundService?.findMethod("startForegroundLocation", 12)
    val updateFenceCredit = foregroundService?.findMethod("updateFenceCredit", 2)
    val markAntiCheatViolation = foregroundService?.findMethod("markAntiCheatViolation", 1)

    val trackRecorder = findClass("com.example.xyp.location.TrackRecorder")
    val recorderStartRun = trackRecorder?.findMethod("startRun", 0)
    val recorderStopRun = trackRecorder?.findMethod("stopRun", 0)
    val recorderPauseRun = trackRecorder?.let { cls ->
        cls.findMethod("pauseRun", 0) ?: cls.findMethod("pauseRun", 1)
    }
    val recorderResumeRun = trackRecorder?.findMethod("resumeRun", 0)

    // --- sensors ---
    val stepSensorManager = findClass("com.example.xyp.util.StepSensorManager")
    val getSessionStepCount = stepSensorManager?.findMethod("getSessionStepCount", 0)
    val getCurrentCadence = stepSensorManager?.findMethod("getCurrentCadence", 0)
    val hasReliableStepData = stepSensorManager?.findMethod("hasReliableStepData", 0)
    val getStepEvidence = stepSensorManager?.findMethod("getStepEvidence", 0)

    // --- anti-cheat / environment ---
    val environmentGuard = findClass("com.example.xyp.util.CampusEnvironmentGuard")
    val blockingDetails = environmentGuard?.findMethod("blockingDetails", 2)

    val antiCheatManager = findClass("com.example.xyp.util.AntiCheatManager")
    val performFullCheck = antiCheatManager?.findMethod("performFullCheck", 0)
    val suspicionLevelClass = findClass("com.example.xyp.util.AntiCheatManager\$SuspicionLevel")
    val cheatCheckResultCtor = antiCheatManager?.findClassInner("CheatCheckResult")?.findConstructor(9)

    val runtimeCheatMonitor = findClass("com.example.xyp.util.RuntimeCheatMonitor")
    val monitorAddEvent = runtimeCheatMonitor?.findMethod("addEvent", 1)
    val monitorOnRunStarted = runtimeCheatMonitor?.findMethod("onRunStarted", 1)

    val coreManager = findClass("com.example.xyp.network.campus.run.CampusRunCoreManager")
    val recordDetectedViolation = coreManager?.findMethod("recordDetectedViolation", 6)

    val appLocation = findClass("com.example.xyp.location.AppLocation")
    val appLocationIsMock = appLocation?.let { cls ->
        cls.findMethod("isMock", 0) ?: cls.findMethod("getIsMock", 0)
    }

    val fiftyMeterGuard = findClass("com.example.xyp.util.FiftyMeterAntiCheatGuard")
    val fiftyMeterEvaluate = fiftyMeterGuard?.findMethod("evaluate", 4)
    val fiftyMeterEvaluationCtor =
        findClass("com.example.xyp.util.FiftyMeterEvaluation")?.findConstructor(4)

    val cadenceGuard = findClass("com.example.xyp.util.RunCadenceGuard")
    val cadenceGuardEvaluate = cadenceGuard?.findMethod("evaluate", 4)
    val cadenceEvaluationCtor = findClass("com.example.xyp.util.RunCadenceEvaluation")?.findConstructor(3)

    val paceGate = findClass("com.example.xyp.location.PaceAnomalyReportGate")
    val paceGateObserve = paceGate?.findMethod("observe", 5)

    // --- face ---
    val faceCheckKt = findClass("com.example.xyp.util.FaceCheckManagerKt")
    val shouldTriggerFaceCheck = faceCheckKt?.findMethod("shouldTriggerFaceCheck", 3)

    val offlineFaceVerifierKt = findClass("com.campus.run.OfflineFaceVerifierKt")
    val decideOfflineIdentity = offlineFaceVerifierKt?.findMethod("decideOfflineIdentity", 1)
    val offlineIdentityDecisionCtor =
        findClass("com.campus.run.OfflineIdentityDecision")?.findConstructor(4)

    // --- submit payload (final gate) ---
    val submitPayloadKt = findClass("com.example.xyp.network.campus.offline.OfflineSubmitPayloadKt")
    val submitPayload = submitPayloadKt?.findMethod("submitPayload", 1)
    val gsonJsonArray = findClass("com.google.gson.JsonArray")

    private fun Class<*>.findClassInner(simpleName: String): Class<*>? =
        findClass("$name\$$simpleName")

    fun summary(): String = listOf(
        "startLocation" to (startLocation != null),
        "handlePlatformLocation" to (handlePlatformLocation != null),
        "startForegroundLocation" to (startForegroundLocation != null),
        "updateFenceCredit" to (updateFenceCredit != null),
        "blockingDetails" to (blockingDetails != null),
        "performFullCheck" to (performFullCheck != null),
        "monitorAddEvent" to (monitorAddEvent != null),
        "recordDetectedViolation" to (recordDetectedViolation != null),
        "shouldTriggerFaceCheck" to (shouldTriggerFaceCheck != null),
        "decideOfflineIdentity" to (decideOfflineIdentity != null),
        "stepGetters" to (getSessionStepCount != null && getCurrentCadence != null),
        "submitPayload" to (submitPayload != null),
    ).joinToString(", ") { (k, ok) -> "$k=${if (ok) "ok" else "MISS"}" }
}
