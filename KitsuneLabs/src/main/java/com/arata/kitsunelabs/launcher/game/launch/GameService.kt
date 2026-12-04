package com.arata.kitsunelabs.launcher.game.launch

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.notification.NOTIFICATION_ID_GAME_SERVICE
import com.arata.kitsunelabs.launcher.notification.NotificationChannelData
import com.arata.kitsunelabs.launcher.recorder.GameRecorder
import com.arata.kitsunelabs.launcher.setting.RecorderSettings
import com.arata.kitsunelabs.launcher.utils.logging.Logger

private const val TAG = "GameService"
private const val ACTION_START_RECORD = "com.arata.kitsunelabs.launcher.action.START_RECORD"
private const val ACTION_STOP_RECORD = "com.arata.kitsunelabs.launcher.action.STOP_RECORD"
private const val REQUEST_CODE_RECORD_ACTION = 1101

class GameService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_RECORD -> {
                if (!GameRecorder.isStopping.value) GameRecorder.stopAsync()
            }
            ACTION_START_RECORD -> {
                if (!GameRecorder.isRecording.value && !GameRecorder.isStopping.value) {
                    val error = GameRecorder.start(applicationContext, RecorderSettings.saveVideo.getValue())
                    if (error != null) Logger.warning(TAG, error)
                }
            }
        }
        // 通知を出し直して Start/Stop ボタンを現在の録画状態に合わせる。
        // ゲーム内メニューから操作したときもここを通る。
        startForegroundNotification()
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val data = NotificationChannelData.GAME_SERVICE_CHANNEL
        val recording = GameRecorder.isRecording.value

        val toggleIntent = Intent(this, GameService::class.java).apply {
            action = if (recording) ACTION_STOP_RECORD else ACTION_START_RECORD
        }
        val togglePendingIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_RECORD_ACTION,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, data.channelId)
            .setContentTitle(getString(R.string.notification_jvm_running_name))
            .setContentText(
                if (recording) getString(R.string.recorder_notification_recording) else null
            )
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSmallIcon(R.mipmap.ic_launcher)
            .addAction(
                if (recording) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                getString(if (recording) R.string.recorder_action_stop else R.string.recorder_action_start),
                togglePendingIntent
            )
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID_GAME_SERVICE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID_GAME_SERVICE, notification)
            }
        } catch (e: Exception) {
            //提升期间应用退至后台时系统会拒绝前台身份，此时保活已无意义
            Logger.error(TAG, "Failed to start foreground notification", e)
        }
    }
}
