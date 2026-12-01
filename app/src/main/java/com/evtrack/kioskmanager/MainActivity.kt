package com.evtrack.kioskmanager

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.evtrack.kioskmanager.cdn.ChannelLookup
import com.evtrack.kioskmanager.cdn.Flavour
import com.evtrack.kioskmanager.cdn.ManagedApp
import com.evtrack.kioskmanager.cdn.arcs.ArcsCredentials
import com.evtrack.kioskmanager.update.UpdateManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Manual control surface for the kiosk manager, as three pages:
 *
 * 1. the app: FrontDesk or Lobby, each with its installed version;
 * 2. the flavour: Standard, or Eida (the build with the Emirates ID card reader);
 * 3. install: Main ("latest") or Beta, each with the version ARCS has on that channel.
 *
 * The flavours and channels of one app all install the same package, so they replace each other.
 * Rollback is FrontDesk's; an Lobby install that fails rolls itself back. Back goes up one page,
 * except while an operation runs. Server-push (issue #26) reuses the same UpdateManager entry points.
 */
class MainActivity : AppCompatActivity() {

    private enum class Page { APP, FLAVOUR, INSTALL }

    private lateinit var updateManager: UpdateManager

    private lateinit var txtPageTitle: TextView
    private lateinit var pages: Map<Page, View>

    private lateinit var btnAppFrontDesk: Button
    private lateinit var btnAppLobby: Button

    private lateinit var txtInstalled: TextView
    private lateinit var txtMain: TextView
    private lateinit var txtBeta: TextView
    private lateinit var btnInstallMain: Button
    private lateinit var btnInstallBeta: Button
    private lateinit var btnCheck: Button
    private lateinit var btnRollback: Button
    private lateinit var btnCancel: Button
    private lateinit var progressDownload: ProgressBar
    private lateinit var txtStatus: TextView

    private var page = Page.APP
    private var app = ManagedApp.FRONTDESK
    private var flavour = Flavour.NORMAL

    /** The currently-running operation, so Cancel can abort a stuck download. */
    private var currentJob: Job? = null

    /** The ARCS lookup for the install page, replaced whenever that page is opened again. */
    private var lookupJob: Job? = null

    /** Channels ("latest", "beta") with a release to install; their Install buttons are enabled. */
    private val installable = mutableSetOf<String>()

    /** True while an operation runs; every action button is disabled. */
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setSupportActionBar(findViewById(R.id.toolbar))
        // The toolbar draws the EvTrack logo and the app name itself.
        supportActionBar?.setDisplayShowTitleEnabled(false)

        updateManager = UpdateManager(applicationContext)

        txtPageTitle = findViewById(R.id.txtPageTitle)
        pages = mapOf(
            Page.APP to findViewById(R.id.pageApp),
            Page.FLAVOUR to findViewById(R.id.pageFlavour),
            Page.INSTALL to findViewById(R.id.pageInstall),
        )

        btnAppFrontDesk = findViewById(R.id.btnAppFrontDesk)
        btnAppLobby = findViewById(R.id.btnAppLobby)
        btnAppFrontDesk.setOnClickListener { onAppChosen(ManagedApp.FRONTDESK) }
        btnAppLobby.setOnClickListener { onAppChosen(ManagedApp.LOBBY) }

        findViewById<Button>(R.id.btnFlavourNormal).apply {
            text = choiceText(getString(R.string.flavour_standard))
            setOnClickListener { onFlavourChosen(Flavour.NORMAL) }
        }
        findViewById<Button>(R.id.btnFlavourEida).apply {
            text = choiceText(getString(R.string.flavour_eida), getString(R.string.flavour_eida_detail))
            setOnClickListener { onFlavourChosen(Flavour.EIDA) }
        }

        txtInstalled = findViewById(R.id.txtInstalled)
        txtMain = findViewById(R.id.txtMain)
        txtBeta = findViewById(R.id.txtBeta)
        btnInstallMain = findViewById(R.id.btnInstallMain)
        btnInstallBeta = findViewById(R.id.btnInstallBeta)
        btnCheck = findViewById(R.id.btnCheck)
        btnRollback = findViewById(R.id.btnRollback)
        btnCancel = findViewById(R.id.btnCancel)
        progressDownload = findViewById(R.id.progressDownload)
        txtStatus = findViewById(R.id.txtStatus)

        btnInstallMain.setOnClickListener { onInstall("latest") }
        btnInstallBeta.setOnClickListener { onInstall("beta") }
        btnCheck.setOnClickListener { onCheck() }
        btnRollback.setOnClickListener { onRollback() }
        btnCancel.setOnClickListener { onCancel() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })

        page = savedInstanceState?.getString(KEY_PAGE)?.let { Page.valueOf(it) } ?: Page.APP
        app = savedInstanceState?.getString(KEY_APP)?.let { ManagedApp.valueOf(it) } ?: ManagedApp.FRONTDESK
        flavour = savedInstanceState?.getString(KEY_FLAVOUR)?.let { Flavour.valueOf(it) } ?: Flavour.NORMAL
        show(page)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PAGE, page.name)
        outState.putString(KEY_APP, app.name)
        outState.putString(KEY_FLAVOUR, flavour.name)
    }

    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean = when (item.itemId) {
        R.id.action_settings -> {
            startActivity(android.content.Intent(this, SettingsActivity::class.java))
            true
        }
        android.R.id.home -> {
            goBack()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    override fun onResume() {
        super.onResume()
        refreshInstalled()
    }

    // ---------------------------------------------------------------------------------------------
    // Pages
    // ---------------------------------------------------------------------------------------------

    private fun onAppChosen(chosen: ManagedApp) {
        app = chosen
        show(Page.FLAVOUR)
    }

    private fun onFlavourChosen(chosen: Flavour) {
        flavour = chosen
        show(Page.INSTALL)
    }

    /** One page up; leaves the app from the first page. Ignored while an operation runs. */
    private fun goBack() {
        if (currentJob?.isActive == true) {
            setStatus("Busy - cancel the running operation first.")
            return
        }
        when (page) {
            Page.APP -> finish()
            Page.FLAVOUR -> show(Page.APP)
            Page.INSTALL -> show(Page.FLAVOUR)
        }
    }

    private fun show(target: Page) {
        page = target
        for ((p, view) in pages) view.visibility = if (p == target) View.VISIBLE else View.GONE
        supportActionBar?.setDisplayHomeAsUpEnabled(target != Page.APP)
        txtPageTitle.text = when (target) {
            Page.APP -> getString(R.string.page_choose_app)
            Page.FLAVOUR -> getString(R.string.page_choose_build, app.displayName)
            Page.INSTALL -> optionLabel()
        }
        lookupJob?.cancel()
        setStatus(getString(R.string.status_ready))
        refreshInstalled()
        if (target == Page.INSTALL) {
            btnRollback.visibility = if (app == ManagedApp.FRONTDESK) View.VISIBLE else View.GONE
            lookUpChannels()
        }
    }

    /** "Lobby Eida", "FrontDesk". */
    private fun optionLabel(): String =
        if (flavour == Flavour.EIDA) "${app.displayName} Eida" else app.displayName

    /** Installed versions: both apps on the first page, the chosen one on the install page. */
    private fun refreshInstalled() {
        btnAppFrontDesk.text = appButtonText(ManagedApp.FRONTDESK)
        btnAppLobby.text = appButtonText(ManagedApp.LOBBY)
        txtInstalled.text = getString(R.string.installed_package, app.packageName, installedText(app))
    }

    /** The app's name, large, over a smaller "Installed: …" line. */
    private fun appButtonText(a: ManagedApp): CharSequence =
        choiceText(a.displayName, getString(R.string.app_installed_line, installedText(a)))

    /** A choice button's text: [title] large ([CHOICE_TITLE_SCALE]), then [detail] at the button's size. */
    private fun choiceText(title: String, detail: String? = null): CharSequence {
        val text = SpannableStringBuilder()
        text.append(title, RelativeSizeSpan(CHOICE_TITLE_SCALE), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (detail != null) text.append('\n').append(detail)
        return text
    }

    private fun installedText(a: ManagedApp) =
        updateManager.installedVersion(a.packageName) ?: getString(R.string.not_installed)

    // ---------------------------------------------------------------------------------------------
    // ARCS lookups
    // ---------------------------------------------------------------------------------------------

    /**
     * Fill in what ARCS has on Main and Beta for the chosen app and flavour. Retries for a while
     * because at first boot the network may not be up yet.
     */
    private fun lookUpChannels() {
        installable.clear()
        updateButtons()
        setChannelText("latest", getString(R.string.arcs_checking))
        setChannelText("beta", getString(R.string.arcs_checking))
        if (!ArcsCredentials.isConfigured()) {
            // Without this the page just reads "unavailable", which looks like an outage rather
            // than a build that was never given a credential.
            setChannelText("latest", getString(R.string.arcs_unavailable))
            setChannelText("beta", getString(R.string.arcs_unavailable))
            setStatus("No ARCS licence in this build - set arcs.licenseJwt in local.properties.")
            return
        }
        lookupJob = lifecycleScope.launch {
            // Retry only failures: "no release yet" is an answer, not a network that is still coming up.
            repeat(10) {
                val main = check("latest")
                val beta = check("beta")
                setChannelVersion("latest", main)
                setChannelVersion("beta", beta)
                if (main !is ChannelLookup.Failed && beta !is ChannelLookup.Failed) return@launch
                delay(3000)
            }
        }
    }

    private suspend fun check(channel: String): ChannelLookup {
        val result = try {
            updateManager.lookUpChannel(flavour, channel, app)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ChannelLookup.Failed(e.message ?: e.javaClass.simpleName)
        }
        if (result is ChannelLookup.Failed) setStatus("Check failed (${channelName(channel)}): ${result.reason}")
        return result
    }

    /** Show what ARCS has on [channel], and enable its Install button only when there is a release. */
    private fun setChannelVersion(channel: String, lookup: ChannelLookup) {
        setChannelText(
            channel,
            when (lookup) {
                is ChannelLookup.Found -> lookup.meta.versionBuild
                ChannelLookup.NoRelease -> getString(R.string.arcs_no_release)
                is ChannelLookup.Failed -> getString(R.string.arcs_unavailable)
            },
        )
        if (lookup is ChannelLookup.Found) installable += channel else installable -= channel
        updateButtons()
    }

    private fun setChannelText(channel: String, value: String) {
        val view = if (channel == "beta") txtBeta else txtMain
        view.text = getString(R.string.channel_on_arcs, channelName(channel), value)
    }

    private fun channelName(channel: String) =
        getString(if (channel == "beta") R.string.channel_beta else R.string.channel_main)

    /** Check the chosen app and flavour on ARCS again (answers come from the 5 minute catalogue cache). */
    private fun onCheck() {
        lookupJob?.cancel()
        setBusy(true)
        setStatus("Checking ARCS…")
        currentJob = lifecycleScope.launch {
            try {
                setChannelVersion("latest", check("latest"))
                setChannelVersion("beta", check("beta"))
                setStatus("Check complete.")
            } catch (e: CancellationException) {
                setStatus("Cancelled.")
                throw e
            } finally {
                setBusy(false)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Operations
    // ---------------------------------------------------------------------------------------------

    private fun isDeviceOwner(): Boolean {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isDeviceOwnerApp(packageName)
    }

    private fun setStatus(text: String) {
        txtStatus.text = text
    }

    /** Enable/disable the action buttons and show/hide the progress bar for a running op. */
    private fun setBusy(busy: Boolean) {
        this.busy = busy
        updateButtons()
        btnCancel.visibility = if (busy) View.VISIBLE else View.GONE
        if (busy) {
            progressDownload.isIndeterminate = true
            progressDownload.visibility = View.VISIBLE
        } else {
            progressDownload.visibility = View.GONE
        }
    }

    /** Action buttons: all off while busy; an Install button also needs a release on its channel. */
    private fun updateButtons() {
        btnInstallMain.isEnabled = !busy && "latest" in installable
        btnInstallBeta.isEnabled = !busy && "beta" in installable
        btnCheck.isEnabled = !busy
        btnRollback.isEnabled = !busy
    }

    /** Abort the running operation (e.g. a stuck download). */
    private fun onCancel() {
        setStatus("Cancelling…")
        currentJob?.cancel()
    }

    /** Download + install (or update) the chosen app and flavour from [channel], with a live progress bar. */
    private fun onInstall(channel: String) {
        if (!isDeviceOwner()) {
            setStatus("Cannot install: not Device Owner.")
            return
        }
        val label = "${optionLabel()} — ${channelName(channel)}"
        val target = app
        lookupJob?.cancel()
        setBusy(true)
        setStatus("Resolving $label…")
        currentJob = lifecycleScope.launch {
            try {
                val lookup = check(channel)
                setChannelVersion(channel, lookup)
                val meta = when (lookup) {
                    is ChannelLookup.Found -> lookup.meta
                    ChannelLookup.NoRelease -> {
                        setStatus("$label has no release on ARCS yet.")
                        return@launch
                    }
                    is ChannelLookup.Failed -> return@launch // check() already put the reason in the status
                }
                val result = updateManager.updateTo(meta, target) { read, total ->
                    runOnUiThread { onDownloadProgress(meta.versionBuild, read, total) }
                }
                if (result.success && target == ManagedApp.FRONTDESK) {
                    // Deliberate choice of channel, so a later bootstrap restores this one rather
                    // than dropping the device back to stable. Only FrontDesk is bootstrapped.
                    updateManager.rememberChannel(channel)
                }
                setStatus(result.message)
                refreshInstalled()
            } catch (e: CancellationException) {
                setStatus("Cancelled — download aborted.")
                refreshInstalled()
                throw e
            } finally {
                setBusy(false)
            }
        }
    }

    /**
     * UI-thread progress handler: fills the bar during download, and flips to an
     * indeterminate "Installing…" once all bytes are in (install isn't trackable).
     */
    private fun onDownloadProgress(versionBuild: String, read: Long, total: Long) {
        val mb = 1024L * 1024
        if (total > 0) {
            if (read >= total) {
                progressDownload.isIndeterminate = true
                setStatus("Installing $versionBuild…")
            } else {
                val pct = ((read * 100) / total).toInt().coerceIn(0, 100)
                progressDownload.isIndeterminate = false
                progressDownload.progress = pct
                setStatus("Downloading $versionBuild…  $pct%  (${read / mb}/${total / mb} MB)")
            }
        } else {
            progressDownload.isIndeterminate = true
            setStatus("Downloading $versionBuild…  ${read / mb} MB")
        }
    }

    private fun onRollback() {
        if (!isDeviceOwner()) {
            setStatus("Cannot roll back: not Device Owner.")
            return
        }
        setBusy(true)
        setStatus("Rolling back to last known good…")
        currentJob = lifecycleScope.launch {
            try {
                val ok = updateManager.rollback(ManagedApp.FRONTDESK)
                setStatus(if (ok) "Rolled back to last known good." else "Rollback unavailable (no snapshot).")
                refreshInstalled()
            } catch (e: CancellationException) {
                setStatus("Cancelled.")
                throw e
            } finally {
                setBusy(false)
            }
        }
    }

    private companion object {
        const val KEY_PAGE = "page"
        const val KEY_APP = "app"
        const val KEY_FLAVOUR = "flavour"

        /** A choice button's title (app name, Standard, Eida), relative to the line under it. */
        const val CHOICE_TITLE_SCALE = 1.6f
    }
}
