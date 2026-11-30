package com.example.parkspot.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.parkspot.MainActivity
import com.example.parkspot.R

object Notifications {
    private const val CHANNEL_RECORD = "record"
    private const val CHANNEL_WATCH = "watch"

    const val ID_RECORD = 1001
    const val ID_WATCH = 1002
    /** 블루투스 감시와 오토 감시가 동시에 떠도 알림이 서로 덮어쓰지 않게 따로 둔다. */
    const val ID_WATCH_AUTO = 1003

    private fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RECORD, "위치 기록", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "연결이 끊긴 위치를 기록하는 동안 표시됩니다." },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_WATCH, "연결 감시", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "연결 해제를 감시하는 동안 표시됩니다." },
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun recording(context: Context): Notification {
        ensureChannels(context)
        return Notification.Builder(context, CHANNEL_RECORD)
            .setSmallIcon(R.drawable.ic_stat_pin)
            .setContentTitle("연결 해제 위치를 기록하는 중")
            .setContentText("현재 위치를 확인하고 있습니다.")
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .build()
    }

    fun watchingBluetooth(context: Context, name: String): Notification {
        ensureChannels(context)
        return Notification.Builder(context, CHANNEL_WATCH)
            .setSmallIcon(R.drawable.ic_stat_pin)
            .setContentTitle("블루투스 연결 해제 감시 중")
            .setContentText("'$name' 연결이 끊기면 위치를 기록합니다.")
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .build()
    }

    fun watchingAuto(context: Context): Notification {
        ensureChannels(context)
        return Notification.Builder(context, CHANNEL_WATCH)
            .setSmallIcon(R.drawable.ic_stat_pin)
            .setContentTitle("안드로이드 오토 연결 해제 감시 중")
            .setContentText("안드로이드 오토 연결이 끊기면 위치를 기록합니다.")
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .build()
    }
}
