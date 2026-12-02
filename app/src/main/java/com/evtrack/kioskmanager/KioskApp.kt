package com.evtrack.kioskmanager

import android.content.Context
import android.util.Log
import com.evtrack.kioskmanager.cdn.ManagedApp

/**
 * Which app this kiosk runs: the one the Manager installs on a fresh device, starts at boot, puts
 * back in front after a Manager update and installs pinned builds of.
 *
 * A per-device setting, chosen by the technician in Settings. It defaults to [DEFAULT], so a device
 * nobody has set keeps running FrontDesk as before. When the standard kiosk app changes, a Manager
 * release changes [DEFAULT]; a device whose technician chose an app keeps that choice.
 *
 * Switching does not uninstall the other app: its install and its pairing stay, so switching back
 * needs no new install or pairing. The Manager just stops starting it.
 */
object KioskApp {

    /** The kiosk app of a device nobody has set. */
    val DEFAULT = ManagedApp.FRONTDESK

    private const val TAG = "KioskApp"
    private const val PREFS = "kiosk_manager"
    private const val KEY_APP = "kiosk_app"

    fun get(context: Context): ManagedApp {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_APP, null)
            ?: return DEFAULT
        return ManagedApp.entries.firstOrNull { it.name == stored } ?: run {
            Log.w(TAG, "Unknown kiosk app '$stored' stored; using ${DEFAULT.displayName}")
            DEFAULT
        }
    }

    fun set(context: Context, app: ManagedApp) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_APP, app.name).apply()
        Log.i(TAG, "Kiosk app set to ${app.displayName} (${app.packageName})")
    }

    /** Whether the technician has chosen an app, rather than the device following [DEFAULT]. */
    fun isChosen(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(KEY_APP)
}
