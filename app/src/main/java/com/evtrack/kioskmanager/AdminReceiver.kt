package com.evtrack.kioskmanager

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context

/**
 * Device admin receiver for the Kiosk Manager. Holding Device Owner (granted via
 * `adb shell dpm set-device-owner com.evtrack.kioskmanager/.AdminReceiver`) is what
 * allows the manager to silently install/uninstall the managed kiosk app.
 */
class AdminReceiver : DeviceAdminReceiver() {

    // Becoming Device Owner installs nothing: on a fresh device the technician installs the
    // kiosk app from the Manager screen. From the next boot BootReceiver starts it.

    companion object {

        /** The ComponentName the platform (and DevicePolicyManager calls) refer to. */
        fun componentName(context: Context): ComponentName =
            ComponentName(context.applicationContext, AdminReceiver::class.java)
    }
}
