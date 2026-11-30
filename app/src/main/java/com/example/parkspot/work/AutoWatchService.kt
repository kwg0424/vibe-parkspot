package com.example.parkspot.work

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.Observer
import com.example.parkspot.data.RecordType
import com.example.parkspot.data.SettingsStore

/**
 * 안드로이드 오토 감시 서비스. 오토 연결 상태([CarConnection])는 살아 있는 프로세스에서
 * LiveData 로만 받을 수 있어서, 감시하는 동안 계속 떠 있다.
 *
 * 연결(NATIVE·PROJECTION)이 한 번 확인된 뒤 "연결 안 됨"으로 바뀌면 해제로 보고 위치를 기록한다.
 */
class AutoWatchService : Service() {

    private var connection: CarConnection? = null
    private var observer: Observer<Int>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!SettingsStore(this).load().autoActive) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(
            Notifications.ID_WATCH_AUTO,
            Notifications.watchingAuto(this),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        // 설정이 바뀌어 다시 시작될 수 있으니 기존 관찰을 걷고 새로 건다.
        stopObserving()
        startObserving()
        return START_STICKY
    }

    // LiveData 는 메인 스레드에서만 관찰할 수 있다. onStartCommand 는 메인 스레드에서 불린다.
    private fun startObserving() {
        val c = CarConnection(applicationContext)
        val o = Observer<Int> { type -> onType(type) }
        connection = c
        observer = o
        // 관찰을 시작하면 현재 연결 상태가 바로 한 번 전달된다.
        c.type.observeForever(o)
    }

    private fun stopObserving() {
        val c = connection
        val o = observer
        if (c != null && o != null) {
            c.type.removeObserver(o)
        }
        connection = null
        observer = null
    }

    private fun onType(type: Int) {
        val app = applicationContext
        if (type != CarConnection.CONNECTION_TYPE_NOT_CONNECTED) {
            ConnState.onConnected(app, KEY)
            return
        }
        val settings = SettingsStore(app).load()
        // 오토에 연결돼 있던 걸 확인한 적이 있을 때만 해제로 본다(앱을 켠 순간의 "안 연결됨"은 무시).
        if (!settings.autoActive || !settings.autoSaveEnabled ||
            !ConnState.wasConnected(app, KEY) || !ConnState.shouldRecordDisconnect(app, KEY)
        ) {
            return
        }
        RecordLauncher.launch(app, RecordEvent(RecordType.AUTO, "안드로이드 오토", null, System.currentTimeMillis()), null)
    }

    override fun onDestroy() {
        stopObserving()
        super.onDestroy()
    }

    companion object {
        const val KEY = "android_auto"
    }
}
