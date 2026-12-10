package io.github.leset0ng.fuckrun

import android.util.Log
import io.github.leset0ng.fuckrun.hook.RunHooks
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

class FuckRunModule : XposedModule() {

    private var processName: String = ""
    private var hooksInstalled = false

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
        log(Log.INFO, TAG, "loaded API $apiVersion in $processName")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != TARGET_PKG) return
        if (hooksInstalled) return
        hooksInstalled = true
        val hooks = RunHooks(this, param.classLoader)
        try {
            hooks.installAll()
            log(Log.INFO, TAG, "hooks installed in $processName")
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "failed to install hooks", t)
        }
    }

    companion object {
        const val TAG = "FuckRun"
        // 燃动青春 v1.7.11
        const val TARGET_PKG = "com.gscakids.campusrun.a8fe61b7491164303a149007e9fc18d05"
    }
}
