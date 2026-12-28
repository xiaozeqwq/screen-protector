package com.screenprotector.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.screenprotector.MainActivity
import com.screenprotector.R
import com.screenprotector.runtime.ScreenSaverStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 倒计时 / 屏保运行期间的前台服务。
 *
 * 它不负责计时（计时在 ViewModel 里），只做两件事：
 *  1. 把进程标记为前台，避免切到后台后进程被系统回收导致倒计时丢失；
 *  2. 在通知栏展示剩余秒数 / 运行状态，状态变为空闲时自停。
 */
class ScreenSaverService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationManager: NotificationManager
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createChannel()

        scope.launch {
            ScreenSaverStatus.snapshot.collect { snapshot ->
                if (snapshot.isActive) {
                    pushNotification(snapshot)
                } else {
                    shutdown()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val snapshot = ScreenSaverStatus.snapshot.value
        if (snapshot.isActive) {
            pushNotification(snapshot)
        } else {
            shutdown()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------------------------------------------------------------- 通知

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(snapshot: ScreenSaverStatus.Snapshot): Notification {
        val text = when {
            snapshot.overlayShowing -> getString(R.string.notification_overlay_running)
            snapshot.countdownRemaining != null -> getString(
                R.string.notification_countdown,
                snapshot.countdownRemaining
            )
            else -> getString(R.string.notification_idle)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(contentIntent)
            .build()
    }

    private fun pushNotification(snapshot: ScreenSaverStatus.Snapshot) {
        val notification = buildNotification(snapshot)
        if (!foregroundStarted) {
            startForeground(NOTIFICATION_ID, notification)
            foregroundStarted = true
        } else {
            notificationManager.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun shutdown() {
        if (foregroundStarted) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        stopSelf()
    }

    companion object {
        private const val CHANNEL_ID = "screen_saver_status"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ScreenSaverService::class.java)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenSaverService::class.java))
        }
    }
}
