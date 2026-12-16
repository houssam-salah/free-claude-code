package com.freeclaudecode.proxy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.chaquo.python.PyException
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

/**
 * Foreground service hosting the Python proxy so it keeps serving while the app is in the
 * background. The server runs on its own thread; Python's `run` blocks until shutdown.
 */
class ProxyService : Service() {
    @Volatile
    private var serverThread: Thread? = null

    @Volatile
    private var stopRequested = false

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> if (serverThread?.isAlive == true) requestStop() else stopSelf()
            else -> startServer()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        requestStop()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun startServer() {
        if (serverThread?.isAlive == true) return
        val address = EnvConfig(this).listenAddress()
        startInForeground(getString(R.string.notification_running, address.localUrl))
        acquireWakeLock()
        stopRequested = false
        ProxyState.update(ProxyStatus.Starting)

        val envPath = EnvConfig(this).file.absolutePath
        serverThread = Thread({ runServer(envPath, address) }, "fcc-proxy").also { it.start() }
    }

    private fun runServer(envPath: String, address: ListenAddress) {
        val outcome: ProxyStatus = try {
            // First launch unpacks the Python packages: keep it off the main thread.
            val module = bridge(this)
            if (!stopRequested) {
                Thread({ awaitStarted(module, address) }, "fcc-proxy-watch").start()
                module.callAttr("run", filesDir.absolutePath, envPath)
            }
            if (stopRequested) {
                ProxyStatus.Stopped
            } else {
                ProxyStatus.Failed(getString(R.string.error_exited, address.localUrl))
            }
        } catch (e: PyException) {
            ProxyStatus.Failed(describe(e))
        }
        ProxyState.update(outcome)
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Flip to Running once uvicorn has bound its socket. */
    private fun awaitStarted(module: PyObject, address: ListenAddress) {
        while (serverThread?.isAlive == true && !stopRequested) {
            if (module.callAttr("is_started").toBoolean()) {
                ProxyState.update(ProxyStatus.Running(address.localUrl))
                return
            }
            Thread.sleep(POLL_INTERVAL_MS)
        }
    }

    private fun requestStop() {
        if (serverThread?.isAlive != true) return
        stopRequested = true
        ProxyState.update(ProxyStatus.Stopping)
        if (Python.isStarted()) bridge(this).callAttr("stop")
    }

    private fun describe(e: PyException): String {
        val text = e.message.orEmpty().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        // uvicorn reports bind failures as SystemExit(1) after logging the real reason.
        return if (text.startsWith("SystemExit")) getString(R.string.error_startup) else text
    }

    private fun startInForeground(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, ProxyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(null, getString(R.string.action_stop), stop).build(),
            )
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FreeClaudeCode::proxy").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    companion object {
        const val ACTION_START = "com.freeclaudecode.proxy.START"
        const val ACTION_STOP = "com.freeclaudecode.proxy.STOP"
        private const val CHANNEL_ID = "proxy"
        private const val NOTIFICATION_ID = 1
        private const val POLL_INTERVAL_MS = 250L

        /** Starts the embedded Python runtime once per process and returns the bridge module. */
        fun bridge(context: Context): PyObject {
            if (!Python.isStarted()) Python.start(AndroidPlatform(context.applicationContext))
            return Python.getInstance().getModule("fcc_android")
        }

        fun start(context: Context) {
            val intent = Intent(context, ProxyService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ProxyService::class.java).setAction(ACTION_STOP))
        }
    }
}
