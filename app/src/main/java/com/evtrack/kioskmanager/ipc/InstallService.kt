package com.evtrack.kioskmanager.ipc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.evtrack.kioskmanager.R
import com.evtrack.kioskmanager.cdn.ManagedApp
import com.evtrack.kioskmanager.lockdown.LockdownManager
import com.evtrack.kioskmanager.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that carries out a [PendingInstall]. It runs in the foreground so
 * a multi-second CDN download + install survives well past a BroadcastReceiver's short
 * lifetime.
 *
 * Behaviour:
 *  - On success: clears the pending record and stops.
 *  - On failure/crash: LEAVES the pending record in place, so [BootReceiver] retries it
 *    on the next boot (and any re-trigger retries immediately). Naturally idempotent —
 *    installing an already-installed identical build is a no-op-ish PackageInstaller call.
 */
class InstallService : Service() {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()

        if (running) return START_REDELIVER_INTENT // already processing
        running = true

        scope.launch {
            try {
                val pending = PendingInstall.load(applicationContext)
                val target = pending?.let { p -> ManagedApp.entries.firstOrNull { it.packageName == p.target } }
                when {
                    pending == null -> Log.i(TAG, "No pending install; nothing to do")
                    // Only a record from an older Manager could get here: the receiver refuses
                    // unknown targets. Drop it rather than retry it every boot.
                    target == null -> {
                        Log.w(TAG, "Dropping pinned install for unmanaged package '${pending.target}'")
                        PendingInstall.clear(applicationContext)
                    }
                    // Pinned request relayed from a managed app (issue #30).
                    else -> {
                        Log.i(TAG, "Processing pinned install of ${target.displayName} ${pending.version}.${pending.build} (req=${pending.requestId})")
                        val result = UpdateManager(applicationContext)
                            .updateToPinned(target, pending.version, pending.build)
                        if (result.success) {
                            Log.i(TAG, "Install succeeded: ${result.message}")
                            PendingInstall.clear(applicationContext)
                        } else {
                            // Keep the pending file for retry on next boot/trigger.
                            Log.w(TAG, "Install failed: ${result.message} (will retry)")
                        }
                    }
                }

                // The install replaced the running app, so put the kiosk app back in front.
                LockdownManager(applicationContext).startKioskApp()
            } catch (e: Exception) {
                Log.e(TAG, "Install processing crashed (will retry)", e)
            } finally {
                running = false
                stopSelf()
            }
        }
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startInForeground() {
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 14 requires a declared FGS type; a network download is dataSync.
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.install_channel_name), NotificationManager.IMPORTANCE_LOW)
            )
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        return builder
            .setContentTitle(getString(R.string.install_notif_title))
            .setContentText(getString(R.string.install_notif_text))
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "InstallService"
        private const val CHANNEL_ID = "install"
        private const val NOTIF_ID = 42

        /** Start the service (foreground on O+). Safe to call repeatedly. */
        fun start(context: Context) {
            val i = Intent(context, InstallService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i)
            } else {
                context.startService(i)
            }
        }
    }
}
