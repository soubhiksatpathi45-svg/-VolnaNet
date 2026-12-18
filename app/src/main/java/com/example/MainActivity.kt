package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.VolnaNetTheme

class MainActivity : ComponentActivity() {

    private var hasRequestedNotificationPermission = false

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            AdBlockVpnService.start(applicationContext)
        } else {
            VpnStateHolder.setStatus(
                VpnStatus.Error(getString(R.string.error_vpn_permission_denied)),
            )
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Proceed with VPN consent regardless of notification choice so protection stays functional.
        proceedWithVpnConsentAndStart()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        VpnStateHolder.init(applicationContext)

        setContent {
            VolnaNetTheme {
                val status by VpnStateHolder.status.collectAsStateWithLifecycle()
                val adsBlockedCount by VpnStateHolder.adsBlockedCount.collectAsStateWithLifecycle()
                val lastBlockPulseMs by VpnStateHolder.lastBlockPulseMs.collectAsStateWithLifecycle()

                MainScreen(
                    status = status,
                    adsBlockedCount = adsBlockedCount,
                    lastBlockPulseMs = lastBlockPulseMs,
                    onToggleConnection = ::handleToggleConnection,
                    onResetCounter = { VpnStateHolder.resetAdsBlocked() },
                )
            }
        }

        handleAutoConnectIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutoConnectIntent(intent)
    }

    private fun handleAutoConnectIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_AUTO_CONNECT, false) == true) {
            intent.removeExtra(EXTRA_AUTO_CONNECT)
            val current = VpnStateHolder.status.value
            if (current == VpnStatus.Disconnected || current is VpnStatus.Error) {
                requestConnectFlow()
            }
        }
    }

    private fun handleToggleConnection() {
        when (VpnStateHolder.status.value) {
            VpnStatus.Connected, VpnStatus.Connecting -> {
                AdBlockVpnService.stop(applicationContext)
            }
            VpnStatus.Disconnected, is VpnStatus.Error -> {
                requestConnectFlow()
            }
        }
    }

    private fun requestConnectFlow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasRequestedNotificationPermission) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                hasRequestedNotificationPermission = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        proceedWithVpnConsentAndStart()
    }

    private fun proceedWithVpnConsentAndStart() {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnConsentLauncher.launch(prepareIntent)
        } else {
            AdBlockVpnService.start(applicationContext)
        }
    }

    companion object {
        const val EXTRA_AUTO_CONNECT = "com.example.volnanet.EXTRA_AUTO_CONNECT"
    }
}
