package com.evtrack.kioskmanager

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.evtrack.kioskmanager.cdn.ManagedApp
import com.evtrack.kioskmanager.update.UpdateManager
import com.evtrack.kioskmanager.lockdown.LockdownManager
import com.evtrack.kioskmanager.update.SelfUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Settings: the things that are not day-to-day kiosk operation.
 *
 * Everything here changes the device rather than installing an app, which is why it is off the
 * main screen - switching the kiosk app starts another app, updating the Manager restarts the app
 * you are looking at, and releasing Device Owner un-manages the kiosk for good. None of it belongs
 * a mis-tap away from the install buttons.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var txtManager: TextView
    private lateinit var txtOwner: TextView
    private lateinit var txtOwnerHint: TextView
    private lateinit var txtKioskApp: TextView
    private lateinit var txtManagerMain: TextView
    private lateinit var txtManagerBeta: TextView
    private lateinit var txtStatus: TextView
    private lateinit var btnManagerUpdate: Button
    private lateinit var btnReleaseOwner: Button
    private lateinit var btnKioskApp: Button

    private val selfUpdater by lazy { SelfUpdater(this) }
    private var checkJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.title = "Settings"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        txtManager = findViewById(R.id.txtSettingsManager)
        txtOwner = findViewById(R.id.txtSettingsOwner)
        txtOwnerHint = findViewById(R.id.txtSettingsOwnerHint)
        txtKioskApp = findViewById(R.id.txtSettingsKioskApp)
        btnKioskApp = findViewById(R.id.btnKioskApp)
        txtManagerMain = findViewById(R.id.txtSettingsManagerMain)
        txtManagerBeta = findViewById(R.id.txtSettingsManagerBeta)
        txtStatus = findViewById(R.id.txtSettingsStatus)
        btnManagerUpdate = findViewById(R.id.btnOpenManagerUpdate)
        btnReleaseOwner = findViewById(R.id.btnReleaseOwner)

        btnManagerUpdate.setOnClickListener {
            startActivity(Intent(this, ManagerUpdateActivity::class.java))
        }
        btnReleaseOwner.setOnClickListener { onReleaseDeviceOwner() }
        btnKioskApp.setOnClickListener { onChangeKioskApp() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        checkArcs()
    }

    override fun onPause() {
        super.onPause()
        // Don't leave a fetch running against a screen nobody is looking at.
        checkJob?.cancel()
    }

    /**
     * Read what ARCS publishes for the Manager, every time this screen is opened.
     *
     * Opening Settings is the moment someone wants to know whether there is a newer Manager, so the
     * versions are already on screen rather than behind another tap. The catalogue is cached for five
     * minutes in [com.evtrack.kioskmanager.cdn.arcs.ArcsCatalogueClient], so re-entering the screen
     * costs nothing.
     */
    private fun checkArcs() {
        txtManagerMain.text = "Kiosk Manager - Main (ARCS): checking…"
        txtManagerBeta.text = "Kiosk Manager - Beta (ARCS): checking…"
        checkJob?.cancel()
        checkJob = lifecycleScope.launch {
            try {
                val main = selfUpdater.published(SelfUpdater.DEFAULT_CHANNEL)
                val beta = selfUpdater.published("beta")
                txtManagerMain.text = "Kiosk Manager - Main (ARCS): " + (main ?: "unavailable")
                txtManagerBeta.text = "Kiosk Manager - Beta (ARCS): " + (beta ?: "unavailable")
                val newer = listOfNotNull(main, beta).any {
                    SelfUpdater.isNewer(it, selfUpdater.installedVersion())
                }
                txtStatus.text = if (newer) "A newer Manager is published." else "Manager is up to date."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                txtManagerMain.text = "Kiosk Manager - Main (ARCS): unavailable"
                txtManagerBeta.text = "Kiosk Manager - Beta (ARCS): unavailable"
                txtStatus.text = "Could not reach ARCS: ${e.message}"
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun refresh() {
        txtManager.text = "Kiosk Manager: ${selfUpdater.installedVersion()}"
        val owner = LockdownManager(this).isDeviceOwner()
        txtOwner.text = "Device Owner: ${if (owner) "YES" else "NO"}"
        txtOwnerHint.visibility = if (owner) android.view.View.GONE else android.view.View.VISIBLE
        if (!owner) {
            txtOwnerHint.text =
                "Not provisioned as Device Owner - silent install unavailable.\n" +
                    "Run: adb shell dpm set-device-owner com.evtrack.kioskmanager/.AdminReceiver"
        }
        btnReleaseOwner.isEnabled = owner

        val kioskApp = KioskApp.get(this)
        val name = if (KioskApp.isChosen(this)) kioskApp.displayName
        else getString(R.string.kiosk_app_default, kioskApp.displayName)
        txtKioskApp.text = getString(R.string.kiosk_app_label, name)
    }

    /**
     * Choose the app this kiosk runs. The technician does this when setting a device up or moving it
     * to another app.
     *
     * On confirm the Manager records the choice and, when the app is installed, starts it now
     * rather than at the next boot. It installs nothing: an app not installed yet is installed by
     * the technician from the Manager screen. The previous app is left installed and paired.
     */
    private fun onChangeKioskApp() {
        val apps = ManagedApp.entries
        val current = KioskApp.get(this)
        var picked = apps.indexOf(current)

        AlertDialog.Builder(this)
            .setTitle(R.string.kiosk_app_title)
            .setSingleChoiceItems(apps.map { it.displayName }.toTypedArray(), picked) { _, which ->
                picked = which
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.kiosk_app_confirm) { _, _ ->
                val chosen = apps[picked]
                if (chosen == current && KioskApp.isChosen(this)) {
                    txtStatus.text = getString(R.string.kiosk_app_unchanged)
                    return@setPositiveButton
                }
                KioskApp.set(this, chosen)
                refresh()
                val lockdown = LockdownManager(this)
                txtStatus.text = when {
                    !UpdateManager(this).isInstalled(chosen) ->
                        getString(R.string.kiosk_app_switched_not_installed, chosen.displayName)
                    !lockdown.isDeviceOwner() ->
                        getString(R.string.kiosk_app_switched_not_owner, chosen.displayName)
                    else -> {
                        lockdown.startKioskApp()
                        getString(R.string.kiosk_app_switched, chosen.displayName)
                    }
                }
            }
            .show()
    }

    /**
     * Hand back Device Owner.
     *
     * The only other way out is a factory reset: adb cannot remove a non-test admin. That makes this
     * destructive in one direction only, so it asks first, and says plainly what is lost.
     */
    private fun onReleaseDeviceOwner() {
        val lockdown = LockdownManager(this)
        if (!lockdown.isDeviceOwner()) {
            txtStatus.text = getString(R.string.release_device_owner_not_owner)
            return
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.release_device_owner_title)
            .setMessage(R.string.release_device_owner_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.release_device_owner_confirm) { _, _ ->
                val released = lockdown.releaseDeviceOwner()
                txtStatus.text = getString(
                    if (released) R.string.release_device_owner_done
                    else R.string.release_device_owner_failed
                )
                refresh()
            }
            .show()
    }
}
