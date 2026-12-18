package com.example

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Local-only DNS VpnService that intercepts only UDP port 53 queries directed to the
 * virtual DNS IP (10.111.222.2) and resolves them securely over AdGuard DNS-over-HTTPS.
 *
 * All regular internet traffic bypasses the TUN interface completely for maximum speed
 * and minimal battery consumption.
 */
class AdBlockVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var dnsClient: AdGuardDnsClient? = null
    private var serviceScope: CoroutineScope? = null
    private var packetLoopJob: Job? = null

    private val isRunning = AtomicBoolean(false)
    private val tunWriteLock = Any()
    private val lastNotificationUpdateMs = AtomicLong(0L)

    override fun onCreate() {
        super.onCreate()
        VpnStateHolder.init(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        VpnStateHolder.init(applicationContext)

        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn(preserveErrorState = false)
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                if (isRunning.get()) {
                    return START_STICKY
                }
                startVpn()
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun startVpn() {
        if (!isRunning.compareAndSet(false, true)) return

        VpnStateHolder.setStatus(VpnStatus.Connecting)

        // Immediately promote to foreground to satisfy Android 8–17 startForeground timeouts.
        promoteToForeground(isConnected = false)

        val tunPfd = try {
            val builder = Builder()
                .setSession(getString(R.string.app_name))
                .addAddress(VIRTUAL_IPV4_ADDRESS, 32)
                .addDnsServer(VIRTUAL_DNS_SERVER)
                .addRoute(VIRTUAL_DNS_SERVER, 32)
                .setMtu(VPN_MTU)
                .setBlocking(true)

            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                // ProtectedSocketFactory also protects all upstream DoH sockets.
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }

            builder.establish()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to establish local VPN TUN interface", t)
            null
        }

        if (tunPfd == null) {
            VpnStateHolder.setStatus(
                VpnStatus.Error(getString(R.string.error_vpn_establish_failed)),
            )
            stopVpn(preserveErrorState = true)
            return
        }

        vpnInterface = tunPfd
        val client = AdGuardDnsClient(this)
        dnsClient = client

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serviceScope = scope

        VpnStateHolder.setStatus(VpnStatus.Connected)
        promoteToForeground(isConnected = true)

        packetLoopJob = scope.launch {
            runPacketLoop(tunPfd, client, this)
        }
    }

    private suspend fun runPacketLoop(
        tunPfd: ParcelFileDescriptor,
        client: AdGuardDnsClient,
        scope: CoroutineScope,
    ) {
        val semaphore = Semaphore(MAX_CONCURRENT_DNS_REQUESTS)
        val input = FileInputStream(tunPfd.fileDescriptor)
        val output = FileOutputStream(tunPfd.fileDescriptor)
        val buffer = ByteArray(PACKET_BUFFER_SIZE)

        try {
            while (scope.isActive && isRunning.get()) {
                val bytesRead = try {
                    input.read(buffer)
                } catch (e: IOException) {
                    if (isRunning.get()) {
                        Log.d(TAG, "TUN read stream closed: ${e.message}")
                    }
                    break
                }

                if (bytesRead <= 0) {
                    if (bytesRead < 0) break
                    continue
                }

                val parsedQuery = DnsPacketHelper.parseIpv4UdpDnsQuery(buffer, bytesRead)
                    ?: continue

                // Bound concurrent upstream DoH queries to 32.
                semaphore.acquire()
                scope.launch {
                    try {
                        val dnsResponse = client.resolveDnsQuery(parsedQuery.dnsPayload)
                        val responsePayload = if (dnsResponse != null) {
                            if (DnsPacketHelper.isBlockedAdResponse(dnsResponse)) {
                                VpnStateHolder.incrementAdsBlocked()
                                updateNotificationIfAllowed()
                            }
                            dnsResponse
                        } else {
                            DnsPacketHelper.buildServFailPayload(parsedQuery.dnsPayload)
                        }

                        if (responsePayload != null && isRunning.get()) {
                            val responsePacket = DnsPacketHelper.buildIpv4UdpDnsResponse(
                                query = parsedQuery,
                                dnsResponsePayload = responsePayload,
                            )
                            if (responsePacket != null) {
                                synchronized(tunWriteLock) {
                                    if (isRunning.get()) {
                                        try {
                                            output.write(responsePacket)
                                        } catch (e: IOException) {
                                            Log.d(TAG, "TUN write skipped during teardown: ${e.message}")
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        semaphore.release()
                    }
                }
            }
        } catch (_: CancellationException) {
            // Expected during clean shutdown.
        } catch (t: Throwable) {
            Log.e(TAG, "Unexpected error in DNS packet loop", t)
        } finally {
            if (isRunning.get()) {
                stopVpn(preserveErrorState = false)
            }
        }
    }

    private fun promoteToForeground(isConnected: Boolean) {
        createNotificationChannelIfNeeded()
        val notification = buildNotification(isConnected = isConnected)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotificationIfAllowed() {
        val now = System.currentTimeMillis()
        val previous = lastNotificationUpdateMs.get()
        if (now - previous < NOTIFICATION_THROTTLE_MS) return
        if (!lastNotificationUpdateMs.compareAndSet(previous, now)) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.notify(NOTIFICATION_ID, buildNotification(isConnected = true))
        } catch (_: Throwable) {
            // Best-effort notification refresh.
        }
    }

    private fun createNotificationChannelIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(isConnected: Boolean): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val disconnectIntent = Intent(this, AdBlockVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val disconnectPendingIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_DISCONNECT,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val blockedCount = VpnStateHolder.adsBlockedCount.value
        val title = if (isConnected) {
            getString(R.string.notification_title_active)
        } else {
            getString(R.string.notification_title_connecting)
        }
        val text = if (isConnected) {
            getString(R.string.notification_text_active, blockedCount)
        } else {
            getString(R.string.notification_text_connecting)
        }

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                0,
                getString(R.string.notification_action_disconnect),
                disconnectPendingIntent,
            )
            .build()
    }

    private fun stopVpn(preserveErrorState: Boolean) {
        isRunning.set(false)

        packetLoopJob?.cancel()
        packetLoopJob = null

        serviceScope?.cancel()
        serviceScope = null

        val pfd = vpnInterface
        vpnInterface = null
        if (pfd != null) {
            try {
                pfd.close()
            } catch (_: IOException) {
                // Ignore close error during teardown.
            }
        }

        val client = dnsClient
        dnsClient = null
        client?.close()

        removeForegroundNotification()

        if (!preserveErrorState) {
            VpnStateHolder.setStatus(VpnStatus.Disconnected)
        }

        stopSelf()
    }

    private fun removeForegroundNotification() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Throwable) {
            // Ignore if service was not yet in foreground.
        }
    }

    override fun onRevoke() {
        stopVpn(preserveErrorState = false)
        super.onRevoke()
    }

    override fun onDestroy() {
        val preserveError = VpnStateHolder.status.value is VpnStatus.Error
        stopVpn(preserveErrorState = preserveError)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AdBlockVpnService"
        private const val VIRTUAL_IPV4_ADDRESS = "10.111.222.1"
        private const val VIRTUAL_DNS_SERVER = "10.111.222.2"
        private const val VPN_MTU = 1500
        private const val PACKET_BUFFER_SIZE = 32_768
        private const val MAX_CONCURRENT_DNS_REQUESTS = 32
        private const val NOTIFICATION_CHANNEL_ID = "volnanet_vpn_channel"
        private const val NOTIFICATION_ID = 1001
        private const val REQUEST_CODE_OPEN_APP = 2001
        private const val REQUEST_CODE_DISCONNECT = 2002
        private const val NOTIFICATION_THROTTLE_MS = 1_500L

        const val ACTION_START = "com.example.volnanet.ACTION_START"
        const val ACTION_STOP = "com.example.volnanet.ACTION_STOP"

        fun start(context: Context) {
            val intent = Intent(context, AdBlockVpnService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AdBlockVpnService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: IllegalStateException) {
                // On API 26+, if the service is already stopped while backgrounded,
                // ensure state reflects Disconnected cleanly.
                VpnStateHolder.setStatus(VpnStatus.Disconnected)
            }
        }
    }
}
