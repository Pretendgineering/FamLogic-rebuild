package org.famlogic.launcher.updates

import android.content.Context
import java.io.File
import org.famlogic.core.appupdate.ApiUpdateBackend
import org.famlogic.core.appupdate.AppUpdater
import org.famlogic.core.appupdate.AutoUpdateJobService
import org.famlogic.core.appupdate.PackageInstallerApkInstaller
import org.famlogic.core.appupdate.PackageManagerApkInspector
import org.famlogic.core.appupdate.UpdateJobs
import org.famlogic.core.appupdate.UpdateSettings
import org.famlogic.core.appupdate.installedApp
import org.famlogic.launcher.SharedPrefsSettings
import org.famlogic.feature.updates.AppUpdates

/** Same switches as the main app, kept in the launcher's own preferences. Whether to update by itself and whether to update here though another app installed this one. Both start off. Nothing secret. */
class SharedPrefsUpdateSettings(context: Context) : UpdateSettings {
    private val p = context.getSharedPreferences("famlogic.updates", Context.MODE_PRIVATE)
    override var automatic: Boolean
        get() = p.getBoolean("automatic", false)
        set(v) { p.edit().putBoolean("automatic", v).apply() }
    override var updateHere: Boolean
        get() = p.getBoolean("updateHere", false)
        set(v) { p.edit().putBoolean("updateHere", v).apply() }
}

/** Builds the updater for the server this phone is set up with, or nothing before there is one. */
object LauncherUpdateSetup {
    fun updater(context: Context, settings: UpdateSettings = SharedPrefsUpdateSettings(context)): AppUpdater? {
        val app = context.applicationContext
        val url = SharedPrefsSettings(app).serverUrl?.takeIf { it.isNotBlank() } ?: return null
        return AppUpdater(
            installedApp(app),
            ApiUpdateBackend(url),
            PackageManagerApkInspector(app),
            PackageInstallerApkInstaller(app),
            settings,
            File(app.cacheDir, "updates"),
        )
    }

    /** What the Updates screen uses. The idle job is scheduled when the switch is turned on and cancelled when it is turned off. */
    fun forScreen(context: Context): AppUpdates? {
        val settings = SharedPrefsUpdateSettings(context)
        val updater = updater(context, settings) ?: return null
        return AppUpdates(updater, settings) { on ->
            if (on) UpdateJobs.schedule(context.applicationContext, AutoUpdateJobService::class.java) else UpdateJobs.cancel(context.applicationContext)
        }
    }

    /** Called once at start so the idle job can build the updater when the app was not running. */
    fun registerJob() {
        UpdateJobs.updaterFor = { ctx -> updater(ctx) }
    }
}
