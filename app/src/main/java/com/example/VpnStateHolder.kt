package com.example

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.service.quicksettings.TileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Represents the live lifecycle state of the local DNS VPN service.
 */
sealed interface VpnStatus {
    data object Disconnected : VpnStatus
    data object Connecting : VpnStatus
    data object Connected : VpnStatus
    data class Error(val message: String) : VpnStatus
}

/**
 * Lightweight process-wide state holder backed exclusively by SharedPreferences.
 * Persists only the cumulative Ads Blocked counter and last known active state.
 */
object VpnStateHolder {

    private const val PREFS_NAME = "volnanet_prefs"
    private const val KEY_ADS_BLOCKED = "ads_blocked_count"
    private const val KEY_LAST_ACTIVE = "last_vpn_active"

    private val initialized = AtomicBoolean(false)
    @Volatile
    private var prefs: SharedPreferences? = null
    @Volatile
    private var appContext: Context? = null

    private val _status = MutableStateFlow<VpnStatus>(VpnStatus.Disconnected)
    val status: StateFlow<VpnStatus> = _status.asStateFlow()

    private val _adsBlockedCount = MutableStateFlow(0L)
    val adsBlockedCount: StateFlow<Long> = _adsBlockedCount.asStateFlow()

    private val _lastWasActive = MutableStateFlow(false)
    val lastWasActive: StateFlow<Boolean> = _lastWasActive.asStateFlow()

    private val _lastBlockPulseMs = MutableStateFlow(0L)
    val lastBlockPulseMs: StateFlow<Long> = _lastBlockPulseMs.asStateFlow()

    fun init(context: Context) {
        if (initialized.compareAndSet(false, true)) {
            val applicationContext = context.applicationContext
            appContext = applicationContext
            val sharedPrefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sharedPrefs
            _adsBlockedCount.value = sharedPrefs.getLong(KEY_ADS_BLOCKED, 0L).coerceAtLeast(0L)
            _lastWasActive.value = sharedPrefs.getBoolean(KEY_LAST_ACTIVE, false)
        }
    }

    fun setStatus(newStatus: VpnStatus) {
        _status.value = newStatus
        when (newStatus) {
            VpnStatus.Connected -> {
                _lastWasActive.value = true
                prefs?.edit()?.putBoolean(KEY_LAST_ACTIVE, true)?.apply()
            }
            VpnStatus.Disconnected, is VpnStatus.Error -> {
                _lastWasActive.value = false
                prefs?.edit()?.putBoolean(KEY_LAST_ACTIVE, false)?.apply()
            }
            VpnStatus.Connecting -> Unit
        }
        requestTileRefresh()
    }

    fun incrementAdsBlocked(): Long {
        var updated = 0L
        _adsBlockedCount.update { current ->
            updated = current + 1L
            updated
        }
        _lastBlockPulseMs.value = System.currentTimeMillis()
        prefs?.edit()?.putLong(KEY_ADS_BLOCKED, updated)?.apply()
        return updated
    }

    fun resetAdsBlocked() {
        _adsBlockedCount.value = 0L
        prefs?.edit()?.putLong(KEY_ADS_BLOCKED, 0L)?.apply()
    }

    fun requestTileRefresh() {
        val ctx = appContext ?: return
        try {
            TileService.requestListeningState(
                ctx,
                ComponentName(ctx, AdBlockTileService::class.java),
            )
        } catch (_: Throwable) {
            // Safely ignore if tile service is unavailable or not yet added by the user.
        }
    }
}
