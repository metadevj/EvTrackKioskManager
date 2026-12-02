package com.evtrack.kioskmanager.provisioning

import android.app.Activity
import android.os.Bundle

/**
 * QR / NFC provisioning completion (Android 12+ / API 31).
 *
 * Called by the system after the Manager has been set as Device Owner, to let the
 * DPC confirm setup is complete. Nothing is installed here: the technician installs
 * the kiosk app from the Manager screen. It only reports compliance, so provisioning
 * finishes and the device lands on the home screen.
 *
 * Without this activity, QR/NFC provisioning fails with "Something went wrong".
 */
class PolicyComplianceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_OK)
        finish()
    }
}
