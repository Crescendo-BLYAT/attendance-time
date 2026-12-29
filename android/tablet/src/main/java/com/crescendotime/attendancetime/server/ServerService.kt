package com.crescendotime.attendancetime.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.TimeZone
import kotlin.concurrent.thread

val Context.prefs: SharedPreferences get() = getSharedPreferences("app", Context.MODE_PRIVATE)
/** This is the client app, which helps with a list kept elsewhere and has no server of its own. */
val Context.isClient: Boolean get() = packageName.endsWith(".client")
val Context.dataFolder: File get() = File(filesDir, "server")

/** What the server program is doing, for the screen to show. Changed on the main thread only. */
object Status {
    var page: String? = null; private set
    var problem: String? = null; private set
    var watcher: (() -> Unit)? = null
    fun set(page: String?, problem: String? = null) { this.page = page; this.problem = problem; watcher?.invoke() }
}

/**
 * Keeps the server program running, also with the screen off, and tells it what Android hides from it.
 * In the client app the program only passes the pages along, so it is an ordinary service that
 * Android may stop while the app is away; opening the app starts it again.
 */
class ServerService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val side = HandlerThread("side").apply { start() }
    private val work by lazy { Handler(side.looper) }
    private var process: Process? = null // main thread
    private var fails = 0
    private var startedAt = 0L
    private var closing = false
    private var ips = ""
    private var held = false
    private val cpu by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "attendance:server").apply { setReferenceCounted(false) } }
    @Suppress("DEPRECATION")
    private val wifi by lazy { applicationContext.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "attendance").apply { setReferenceCounted(false) } }
    /** Without it many tablets drop the question phones send to find the server. */
    private val find by lazy { applicationContext.getSystemService(WifiManager::class.java).createMulticastLock("attendance").apply { setReferenceCounted(false) } }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) = look()
        override fun onLost(n: Network) = look()
        override fun onLinkPropertiesChanged(n: Network, p: LinkProperties) = look()
        private fun look() { main.post { tellAddresses() } }
    }
    private val zone = object : BroadcastReceiver() {
        // The program reads the time zone when it starts. It is back within a second.
        override fun onReceive(c: Context, i: Intent) { fails = 0; process?.let(::end) }
    }
    private val tick = object : Runnable {
        override fun run() {
            tellAddresses() // a hotspot on this tablet announces itself to nobody
            hold()
            main.postDelayed(this, 30_000)
        }
    }
    private val copy = object : Runnable {
        override fun run() { SecondFolder.copy(this@ServerService); work.postDelayed(this, 5 * 60_000) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!isClient) foreground()
        getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
            NetworkRequest.Builder().removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED).build(), network)
        registerReceiver(zone, IntentFilter(Intent.ACTION_TIMEZONE_CHANGED))
        runCatching { find.acquire() }
        launch()
        tick.run()
        if (!isClient) work.post(copy)
    }

    private fun foreground() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Server running", NotificationManager.IMPORTANCE_LOW).apply { description = "Shown while phones can reach this tablet"; setShowBadge(false) })
        startForeground(1, note()!!, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (isClient) return START_NOT_STICKY
        hold()
        if (intent?.action == COPY) work.post { SecondFolder.copy(this) }
        return START_STICKY
    }

    override fun onDestroy() {
        closing = true
        main.removeCallbacksAndMessages(null)
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        unregisterReceiver(zone)
        process?.let(::end)
        runCatching { cpu.release(); wifi.release(); find.release() }
        side.quitSafely()
        Status.set(null)
        super.onDestroy()
    }

    /** Closing its input tells the program to stop. The database survives that at any moment. */
    private fun end(p: Process) { runCatching { p.outputStream.close() } }

    private fun launch() {
        if (closing) return
        startedAt = System.currentTimeMillis()
        val p = try {
            dataFolder.mkdirs()
            ProcessBuilder(File(applicationInfo.nativeLibraryDir, "libattendance.so").path, "-headless", "-data", dataFolder.path).apply {
                environment().putAll(mapOf("ATT_APP" to "1", "ATT_ROLE" to if (isClient) "client" else "server", "TZ" to TimeZone.getDefault().id, "HOME" to filesDir.path, "TMPDIR" to cacheDir.path,
                    "ATT_NAME" to (Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME)?.ifBlank { null } ?: Build.MODEL).take(40)))
                if (!BuildConfig.SELF_UPDATE) environment()["ATT_PLAY"] = "1" // Google Play does the updating
                redirectError(File("/dev/null"))
            }.start()
        } catch (e: Exception) { return Status.set(null, "The server program did not start: ${e.message}") }
        process = p; ips = ""
        tellAddresses()
        thread(name = "server") {
            var said: String? = null
            runCatching {
                p.inputStream.bufferedReader().forEachLine { l ->
                    if (l.startsWith("error ")) said = l.removePrefix("error ")
                    else if (l.startsWith("http://127.0.0.1:")) main.post { if (process === p) { Status.set(l.replace("/#", "/tablet#")); note(true) } }
                }
            }
            p.waitFor()
            main.post { gone(p, said) }
        }
    }

    private fun gone(p: Process, said: String?) {
        if (process !== p) return
        process = null
        if (closing) return
        if (System.currentTimeMillis() - startedAt > 60_000) fails = 0
        fails++
        Status.set(null, if (fails > 2) said ?: "The ${if (isClient) "app" else "server"} stopped by itself. Trying again." else null)
        main.postDelayed(::launch, if (fails > 5) 30_000 else 700)
    }

    private fun tellAddresses() {
        val now = addresses().joinToString(" ")
        val p = process ?: return
        if (now == ips) return
        ips = now
        runCatching { p.outputStream.apply { write("ips $now\n".toByteArray()); flush() } }
        note(true)
    }

    private fun hold() {
        if (isClient) return // nothing has to go on with the screen off
        val want = prefs.getBoolean("awake", true)
        if (want == held) return
        held = want
        runCatching { if (want) { cpu.acquire(); wifi.acquire() } else { cpu.release(); wifi.release() } }
    }

    private fun note(show: Boolean = false): Notification? {
        if (isClient) return null
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.notice).setContentTitle("Attendance Server is running")
            .setContentText(if (ips.isEmpty()) "Not on a network, so phones cannot reach it" else "Phones can reach it at ${ips.substringBefore(' ')}")
            .setContentIntent(open).setOngoing(true).setShowWhen(false)
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return b.build().also { if (show && !closing) getSystemService(NotificationManager::class.java).notify(1, it) }
    }

    companion object {
        private const val CHANNEL = "server"
        private const val COPY = "copy"
        fun start(c: Context) {
            c.prefs.edit().putBoolean("run", true).apply()
            val i = Intent(c, ServerService::class.java)
            // Android refuses an ordinary service while the app is in the background; the next opening starts it.
            if (c.isClient) runCatching { c.startService(i) } else c.startForegroundService(i)
        }
        fun stop(c: Context) { c.prefs.edit().putBoolean("run", false).apply(); c.stopService(Intent(c, ServerService::class.java)) }
        /** Copies new backups to the second folder now instead of within five minutes. */
        fun copy(c: Context) { runCatching { c.startService(Intent(c, ServerService::class.java).setAction(COPY)) } }
        /** After a changed switch. */
        fun refresh(c: Context) { runCatching { c.startService(Intent(c, ServerService::class.java)) } }

        /** Addresses on the local network, Wi-Fi and cable first. Mobile data and VPNs are left out. */
        fun addresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !Regex("rmnet|ccmni|tun|ppp|dummy|p2p").containsMatchIn(it.name) }
                .sortedBy { if (it.name.startsWith("wlan0") || it.name.startsWith("eth")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }.filter { it is Inet4Address && it.isSiteLocalAddress }.mapNotNull { it.hostAddress }
        }.getOrDefault(emptyList())
    }
}

/** Starts the server again after the tablet restarts or the app is updated. */
class Boot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // "run" is only there once the app has been opened, and false after Stop.
        if (c.prefs.getBoolean("run", false) && (c.prefs.getBoolean("boot", true) || i.action == Intent.ACTION_MY_PACKAGE_REPLACED)) runCatching { ServerService.start(c) }
    }
}
