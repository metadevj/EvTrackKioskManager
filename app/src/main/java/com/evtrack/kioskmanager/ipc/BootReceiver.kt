package com.evtrack.kioskmanager.ipc

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import com.evtrack.kioskmanager.KioskApp
import com.evtrack.kioskmanager.lockdown.LockdownManager
import com.evtrack.kioskmanager.lockdown.LockdownState

/**
 * Runs on boot and starts this device's kiosk app ([KioskApp]: FrontDesk unless the technician
 * chose Lobby), or [InstallService] first when an install an app asked for was interrupted.
 *
 * Nothing is installed on its own: a kiosk app that is not installed stays so until the
 * technician installs it from the Manager screen.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) return

        val kioskApp = KioskApp.get(context)
        when {
            PendingInstall.load(context) != null -> {
                // InstallService starts the kiosk app once the install is done.
                Log.i(TAG, "Boot: pending install → starting InstallService")
                InstallService.start(context)
            }
            !isInstalled(context, kioskApp.packageName) ->
                Log.i(TAG, "Boot: ${kioskApp.displayName} not installed; waiting for the technician")
            else -> {
                Log.i(TAG, "Boot: starting ${kioskApp.displayName} (lockdown=${LockdownState.isEnabled(context)})")
                LockdownManager(context).startKioskApp()
            }
        }
    }

    private fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
