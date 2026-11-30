package com.evtrack.kioskmanager.update

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.evtrack.kioskmanager.cdn.CdnClient
import com.evtrack.kioskmanager.cdn.ChannelLookup
import com.evtrack.kioskmanager.cdn.Flavour
import com.evtrack.kioskmanager.cdn.ManagedApp
import com.evtrack.kioskmanager.cdn.ReleaseMeta
import java.io.File

/** Result of an update / rollback attempt, surfaced to the UI. */
data class UpdateResult(
    val success: Boolean,
    val message: String,
    val rolledBack: Boolean = false,
)

/**
 * Orchestrates the managed app's lifecycle: discover -> download -> verify ->
 * snapshot last-known-good -> install, with rollback on failure.
 *
 * APK working set lives under `filesDir/apks/` for FrontDesk and `filesDir/apks/<package>/` for any
 * other [ManagedApp], so a rollback only ever reinstalls the same app:
 *   - current.apk    : the APK we most recently installed
 *   - last_good.apk  : snapshot of the previously-installed APK, for rollback
 *
 * v1 is entirely MANUAL (driven by buttons in MainActivity). The server-push and
 * watchdog seams below are deliberately left as stubs — see the TODOs.
 */
class UpdateManager(
    private val context: Context,
    private val cdn: CdnClient = CdnClient(),
) {
    private val installer = ApkInstaller(context)
    private val downloader = ApkDownloader()

    /** FrontDesk keeps the original location, so its existing last-known-good survives the update. */
    private fun apkDir(app: ManagedApp): File {
        val root = File(context.filesDir, "apks")
        val dir = if (app == ManagedApp.FRONTDESK) root else File(root, app.packageName)
        return dir.apply { mkdirs() }
    }
    private fun currentApk(app: ManagedApp) = File(apkDir(app), "current.apk")
    private fun lastGoodApk(app: ManagedApp) = File(apkDir(app), "last_good.apk")

    /** Package name of the managed kiosk app. */
    val managedPackage: String = CdnClient.MANAGED_PACKAGE

    /** Returns "versionName (versionCode)" for [pkg], or null if not installed. */
    fun installedVersion(pkg: String = managedPackage): String? {
        return try {
            val pm = context.packageManager
            val info = pm.getPackageInfo(pkg, 0)
            val code = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION") info.versionCode.toLong()
            }
            "${info.versionName} ($code)"
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    /** Discover the latest release of [app] in [flavour] on [channel] ("latest" | "beta"). */
    suspend fun checkForUpdate(
        flavour: Flavour,
        channel: String,
        app: ManagedApp = ManagedApp.FRONTDESK,
    ): ReleaseMeta? = cdn.fetchLatest(flavour, channel, app)

    /** Like [checkForUpdate], but tells "no release yet" apart from a failed lookup. */
    suspend fun lookUpChannel(
        flavour: Flavour,
        channel: String,
        app: ManagedApp = ManagedApp.FRONTDESK,
    ): ChannelLookup = cdn.lookUp(flavour, channel, app)

    /** Legacy: latest release of the Normal flavour for [variant] ("latest" | "beta"). */
    suspend fun checkForUpdate(variant: String): ReleaseMeta? = cdn.fetchLatest(variant)

    /**
     * BOOTSTRAP first-install (issue #31). On a fresh OS image the managed app isn't
     * installed yet, so there is no FrontDesk to send a pinned trigger. The Manager
     * ships with the OS and pulls the release itself. Reuses the same download →
     * verify → install flow.
     *
     * Defaults to the channel this device was last installed from rather than always
     * stable: a fleet running beta that loses its FrontDesk should come back on beta,
     * not be quietly moved to a different channel.
     */
    suspend fun bootstrapLatest(variant: String = preferredChannel()): UpdateResult {
        val meta = cdn.fetchLatest(variant)
            ?: return UpdateResult(false, "Bootstrap: ARCS has no released build for '$variant'")

        // Never let an automatic bootstrap move the device backwards. This path runs whenever
        // the managed app looks absent, and a false negative here once replaced a newer beta
        // with stable - losing the build the device was deliberately put on.
        val installed = installedBuild()
        val candidate = meta.build.toLongOrNull()
        if (installed != null && candidate != null && candidate < installed) {
            val message = "Bootstrap skipped: ${meta.versionBuild} on '$variant' is older than the " +
                "installed build ($installed)"
            Log.w(TAG, message)
            return UpdateResult(false, message)
        }

        Log.i(TAG, "Bootstrap install of ${meta.versionBuild} ($variant); installed build=$installed")
        return updateTo(meta)
    }

    /** The managed app's installed versionCode, or null when it is not installed. */
    fun installedBuild(pkg: String = managedPackage): Long? = try {
        val info = context.packageManager.getPackageInfo(pkg, 0)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION") info.versionCode.toLong()
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** The channel this device was last deliberately installed from. */
    fun preferredChannel(): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CHANNEL, DEFAULT_BOOTSTRAP_VARIANT) ?: DEFAULT_BOOTSTRAP_VARIANT

    /**
     * Records the channel an install was deliberately made from, so a later bootstrap puts the
     * device back on the same one. Only call this for a chosen install, never for a bootstrap.
     */
    fun rememberChannel(channel: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_CHANNEL, channel).apply()
        Log.i(TAG, "Channel preference set to '$channel'")
    }

    /** True if the managed app is currently installed. */
    fun isManagedInstalled(): Boolean = installedVersion() != null

    /**
     * Install an EXACT pinned build — the FrontDesk-triggered path (issue #30). The
     * server pins {version, build}; we resolve the deterministic CDN artifact and run
     * the same download → verify → snapshot → install → rollback-on-failure flow.
     * If that exact build is already installed, [updateTo] still runs (PackageInstaller
     * treats a reinstall of the same build as a benign no-op).
     */
    suspend fun updateToPinned(version: String, build: String): UpdateResult {
        // ARCS publishes only the head of each channel, so a pin can go unresolvable as soon as a
        // newer build ships. That is a refusal to report, not an exception to throw at the UI.
        val meta = try {
            cdn.fetchPinned(version, build)
        } catch (e: Exception) {
            Log.w(TAG, "Pinned install of $version.$build could not be resolved", e)
            return UpdateResult(false, e.message ?: "Could not resolve pinned build $version.$build")
        }
        Log.i(TAG, "Pinned install requested: ${meta.versionBuild} (installed=${installedVersion()})")
        return updateTo(meta)
    }

    /**
     * Download, verify, snapshot last-known-good, then install [meta], a release of [app].
     * On install failure, automatically attempts [rollback] of the same app.
     */
    suspend fun updateTo(
        meta: ReleaseMeta,
        app: ManagedApp = ManagedApp.FRONTDESK,
        onProgress: ((bytesRead: Long, total: Long) -> Unit)? = null,
    ): UpdateResult {
        // 1. Download + verify SHA-256 into current.apk.
        val currentApk = currentApk(app)
        val dl = downloader.download(meta.downloadUrl, currentApk, meta.sha256, onProgress)
        if (dl.isFailure) {
            return UpdateResult(false, "Download/verify failed: ${dl.exceptionOrNull()?.message}")
        }

        // 2. BEFORE installing, snapshot the currently-installed APK as last-known-good.
        //    (Only if the managed app is actually installed and its base.apk is readable.)
        snapshotInstalledAsLastGood(app)

        // 3. Install.
        val outcome = installer.install(currentApk)
        if (outcome.success) {
            return UpdateResult(true, "Installed ${app.displayName} ${meta.versionBuild}")
        }

        // 4. Install failed — try to roll back to last-known-good.
        Log.w(TAG, "Install of ${app.displayName} ${meta.versionBuild} failed (status=${outcome.status}); attempting rollback")
        val rolledBack = rollback(app)
        return UpdateResult(
            success = false,
            message = "Install failed: ${outcome.message}" +
                if (rolledBack) " — rolled back to last known good." else " — rollback unavailable.",
            rolledBack = rolledBack,
        )
    }

    /** Reinstall [app]'s last_good.apk if we have one. Returns true on success. */
    suspend fun rollback(app: ManagedApp = ManagedApp.FRONTDESK): Boolean {
        val lastGoodApk = lastGoodApk(app)
        if (!lastGoodApk.exists()) {
            Log.w(TAG, "No last_good.apk of ${app.displayName} to roll back to")
            return false
        }
        val outcome = installer.install(lastGoodApk)
        Log.i(TAG, "Rollback install outcome: success=${outcome.success} status=${outcome.status}")
        return outcome.success
    }

    /**
     * Copy [app]'s currently-installed base APK to its last_good.apk, so we can
     * reinstall it if a new install misbehaves. Best-effort: silently no-ops if the
     * app isn't installed or its source dir isn't readable.
     */
    private fun snapshotInstalledAsLastGood(app: ManagedApp) {
        val lastGoodApk = lastGoodApk(app)
        try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(app.packageName, 0)
            val baseApk = File(appInfo.sourceDir)
            if (baseApk.exists() && baseApk.canRead()) {
                baseApk.copyTo(lastGoodApk, overwrite = true)
                Log.i(TAG, "Snapshotted last-known-good from ${baseApk.path} (${lastGoodApk.length()} bytes)")
            }
        } catch (e: PackageManager.NameNotFoundException) {
            Log.i(TAG, "${app.displayName} not installed yet — no last-known-good snapshot")
        } catch (e: Exception) {
            Log.w(TAG, "Could not snapshot last-known-good", e)
        }
    }

    // ---------------------------------------------------------------------------
    // PHASE 2 SEAMS — intentionally stubbed for v1. Do NOT implement server push here.
    // ---------------------------------------------------------------------------

    /**
     * TODO(#26): Server-push trigger. Phase 2 will let the backend push an update
     * command (FCM / long-poll / MQTT — TBD) which lands here and drives the same
     * checkForUpdate()/updateTo() flow the UI buttons use today. Keep this the single
     * entry point so the manual and pushed paths converge.
     */
    fun onServerPushTrigger() {
        // TODO(#26): parse push payload -> resolve variant -> checkForUpdate -> updateTo.
        Log.i(TAG, "onServerPushTrigger() called — not implemented in v1 (see issue #26)")
    }

    /**
     * TODO(#24): Watchdog / crash-loop recovery. A watchdog will call this
     * periodically (and/or on managed-app crash signals) to detect a crash-looping
     * kiosk app and auto-recover by reinstalling last-known-good via rollback().
     */
    fun checkManagedAppHealth() {
        // TODO(#24): read crash/heartbeat signals -> if crash-looping, call rollback().
        Log.i(TAG, "checkManagedAppHealth() called — not implemented in v1 (see issue #24)")
    }

    companion object {
        private const val TAG = "UpdateManager"

        /** Channel the Manager bootstraps on a device that has never had one chosen. */
        const val DEFAULT_BOOTSTRAP_VARIANT = "latest"

        private const val PREFS = "kiosk_manager"
        private const val KEY_CHANNEL = "channel"
    }
}
