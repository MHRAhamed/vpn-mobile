package com.myvpn.app

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.wireguard.android.backend.GoBackend

class MainActivity : AppCompatActivity(), TunnelManager.Listener {

    private lateinit var shieldRing: View
    private lateinit var shieldIcon: ImageView
    private lateinit var statusTitle: TextView
    private lateinit var statusSubtitle: TextView
    private lateinit var confNameText: TextView
    private lateinit var confHintText: TextView
    private lateinit var importButton: MaterialButton
    private lateinit var appsSummaryText: TextView
    private lateinit var chooseAppsButton: MaterialButton
    private lateinit var actionButton: MaterialButton
    private lateinit var errorBanner: TextView

    // Open Android's file picker to import a .conf file into private app storage
    private val importConfLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val (ok, error) = ConfigStorage.importFromUri(this, uri)
            if (ok) {
                clearError()
                refreshConfigCard()
            } else {
                showError(error ?: "Failed to import .conf file.")
            }
        }

    // Handle Android's system VPN permission dialog
    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                clearError()
                TunnelManager.connect(this)
            } else {
                showError("VPN permission is required to connect.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        shieldRing = findViewById(R.id.shieldRing)
        shieldIcon = findViewById(R.id.shieldIcon)
        statusTitle = findViewById(R.id.statusTitle)
        statusSubtitle = findViewById(R.id.statusSubtitle)
        confNameText = findViewById(R.id.confNameText)
        confHintText = findViewById(R.id.confHintText)
        importButton = findViewById(R.id.importButton)
        appsSummaryText = findViewById(R.id.appsSummaryText)
        chooseAppsButton = findViewById(R.id.chooseAppsButton)
        actionButton = findViewById(R.id.actionButton)
        errorBanner = findViewById(R.id.errorBanner)

        importButton.setOnClickListener {
            // Use */* because some Android file managers don't map .conf to text/plain
            importConfLauncher.launch(arrayOf("*/*"))
        }

        chooseAppsButton.setOnClickListener {
            startActivity(Intent(this, AppPickerActivity::class.java))
        }

        actionButton.setOnClickListener {
            onActionClicked()
        }

        refreshConfigCard()
        refreshAppsCard()
    }

    override fun onStart() {
        super.onStart()
        TunnelManager.setListener(this)
        TunnelManager.syncStatus(this)
        refreshConfigCard()
        refreshAppsCard()
    }

    override fun onStop() {
        super.onStop()
        TunnelManager.setListener(null)
    }

    private fun onActionClicked() {
        when (TunnelManager.getStatus()) {
            TunnelManager.VpnStatus.CONNECTED -> {
                clearError()
                TunnelManager.disconnect(this)
            }
            TunnelManager.VpnStatus.DISCONNECTED -> {
                if (!ConfigStorage.hasConfig(this)) {
                    showError("Please import a WireGuard .conf file first.")
                    return
                }
                if (ConfigStorage.isSelectedAppsOnly(this) &&
                    ConfigStorage.getSelectedPackages(this).isEmpty()
                ) {
                    showError("No apps selected. Tap 'Choose apps' or switch to 'All apps'.")
                    return
                }

                clearError()
                val permissionIntent = GoBackend.VpnService.prepare(this)
                if (permissionIntent != null) {
                    vpnPermissionLauncher.launch(permissionIntent)
                } else {
                    TunnelManager.connect(this)
                }
            }
            TunnelManager.VpnStatus.CONNECTING,
            TunnelManager.VpnStatus.DISCONNECTING -> Unit
        }
    }

    override fun onStatusChanged(status: TunnelManager.VpnStatus) {
        when (status) {
            TunnelManager.VpnStatus.CONNECTED -> {
                shieldRing.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.connected_ring))
                shieldIcon.setImageResource(R.drawable.ic_shield_connected)
                statusTitle.text = getString(R.string.status_connected)
                statusTitle.setTextColor(ContextCompat.getColor(this, R.color.connected))
                statusSubtitle.text = getString(R.string.subtitle_connected)

                actionButton.text = getString(R.string.btn_disconnect)
                actionButton.isEnabled = true
                actionButton.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.disconnect_btn))
                importButton.isEnabled = false
                chooseAppsButton.isEnabled = false
            }

            TunnelManager.VpnStatus.CONNECTING -> {
                shieldRing.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.connecting_ring))
                shieldIcon.setImageResource(R.drawable.ic_shield_connecting)
                statusTitle.text = getString(R.string.status_connecting)
                statusTitle.setTextColor(ContextCompat.getColor(this, R.color.connecting))
                statusSubtitle.text = getString(R.string.subtitle_connecting)

                actionButton.text = getString(R.string.btn_connecting)
                actionButton.isEnabled = false
                importButton.isEnabled = false
                chooseAppsButton.isEnabled = false
            }

            TunnelManager.VpnStatus.DISCONNECTING -> {
                shieldRing.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.connecting_ring))
                shieldIcon.setImageResource(R.drawable.ic_shield_connecting)
                statusTitle.text = getString(R.string.status_disconnecting)
                statusTitle.setTextColor(ContextCompat.getColor(this, R.color.connecting))
                statusSubtitle.text = getString(R.string.subtitle_disconnecting)

                actionButton.text = getString(R.string.btn_disconnecting)
                actionButton.isEnabled = false
                importButton.isEnabled = false
                chooseAppsButton.isEnabled = false
            }

            TunnelManager.VpnStatus.DISCONNECTED -> {
                shieldRing.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.disconnected_ring))
                shieldIcon.setImageResource(R.drawable.ic_shield)
                statusTitle.text = getString(R.string.status_disconnected)
                statusTitle.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                statusSubtitle.text = getString(R.string.subtitle_disconnected)

                actionButton.text = getString(R.string.btn_connect)
                actionButton.isEnabled = true
                actionButton.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.connect_btn))
                importButton.isEnabled = true
                chooseAppsButton.isEnabled = true
            }
        }
    }

    override fun onError(message: String) {
        showError(message)
    }

    private fun refreshConfigCard() {
        val hasConf = ConfigStorage.hasConfig(this)
        if (hasConf) {
            confNameText.text = ConfigStorage.getDisplayName(this) ?: "vpn.conf"
            confNameText.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            confHintText.text = getString(R.string.conf_stored_privately)
        } else {
            confNameText.text = getString(R.string.conf_none)
            confNameText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            confHintText.text = getString(R.string.conf_none_hint)
        }
    }

    private fun refreshAppsCard() {
        val selectedOnly = ConfigStorage.isSelectedAppsOnly(this)
        if (!selectedOnly) {
            appsSummaryText.text = getString(R.string.apps_all)
        } else {
            val count = ConfigStorage.getSelectedPackages(this).size
            appsSummaryText.text = resources.getQuantityString(
                R.plurals.apps_selected_count,
                count,
                count
            )
        }
    }

    private fun showError(message: String) {
        errorBanner.text = message
        errorBanner.visibility = View.VISIBLE
    }

    private fun clearError() {
        errorBanner.text = ""
        errorBanner.visibility = View.GONE
    }
}
