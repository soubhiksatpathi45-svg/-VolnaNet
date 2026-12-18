package com.example

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings tile (API 24+) allowing one-tap toggle of VolnaNet DNS protection
 * directly from the system notification shade.
 */
class AdBlockTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        VpnStateHolder.init(applicationContext)
        syncTileState()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        VpnStateHolder.init(applicationContext)
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        VpnStateHolder.init(applicationContext)

        when (VpnStateHolder.status.value) {
            VpnStatus.Connected, VpnStatus.Connecting -> {
                AdBlockVpnService.stop(applicationContext)
                syncTileState()
            }
            VpnStatus.Disconnected, is VpnStatus.Error -> {
                val prepareIntent = VpnService.prepare(applicationContext)
                if (prepareIntent == null) {
                    AdBlockVpnService.start(applicationContext)
                    syncTileState()
                } else {
                    openAppForVpnConsent()
                }
            }
        }
    }

    private fun openAppForVpnConsent() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_AUTO_CONNECT, true)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                TILE_PENDING_INTENT_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val status = VpnStateHolder.status.value

        tile.label = getString(R.string.tile_label)
        tile.state = when (status) {
            VpnStatus.Connected, VpnStatus.Connecting -> Tile.STATE_ACTIVE
            VpnStatus.Disconnected, is VpnStatus.Error -> Tile.STATE_INACTIVE
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when (status) {
                VpnStatus.Connected -> getString(R.string.tile_subtitle_active)
                VpnStatus.Connecting -> getString(R.string.tile_subtitle_connecting)
                VpnStatus.Disconnected, is VpnStatus.Error -> getString(R.string.tile_subtitle_off)
            }
        }

        tile.updateTile()
    }

    companion object {
        private const val TILE_PENDING_INTENT_REQUEST_CODE = 3001
    }
}
