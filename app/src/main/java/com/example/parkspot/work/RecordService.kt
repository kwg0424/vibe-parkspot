package com.example.parkspot.work

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * 위치를 구하는 동안만 포그라운드로 도는 서비스. 연결 해제 이벤트마다 시작되어 기록이 끝나면 스스로 멈춘다.
 * 화면이 꺼져 있어도 위치를 구할 수 있도록 location 타입 포그라운드 서비스로 돈다.
 */
class RecordService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicInteger(0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val event = RecordEvent.from(intent)
        if (event == null) {
            // startForegroundService 로 시작됐으면 startForeground 를 안 부르면 크래시하므로 먼저 부른다.
            runCatching { startForeground(Notifications.ID_RECORD, Notifications.recording(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) }
            stopSelf(startId)
            return START_NOT_STICKY
        }

        // 위치 권한이 없으면 location 타입 포그라운드 시작이 SecurityException 이다 — 그래도 이벤트는 저장한다.
        val foreground = runCatching {
            startForeground(Notifications.ID_RECORD, Notifications.recording(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        }.isSuccess
        if (!foreground) {
            DiagLog.add(this, "위치 서비스를 포그라운드로 못 켬(위치 '항상 허용' 권한 확인) → 위치 없이 저장")
        }

        running.incrementAndGet()
        scope.launch {
            try {
                Recorder.record(this@RecordService, event, withLocation = foreground)
            }
            catch (e: Exception) {
                Log.w(TAG, "기록 실패", e)
            }
            finally {
                if (running.decrementAndGet() == 0) {
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RecordService"
    }
}

/**
 * 리시버가 기록을 맡기는 곳. 포그라운드 서비스를 시작할 수 없는 상황(백그라운드 시작 제한)이면
 * 리시버 안에서 직접 짧게 처리해서라도 이벤트 기록은 남긴다.
 */
object RecordLauncher {
    fun launch(context: Context, event: RecordEvent, pending: BroadcastReceiver.PendingResult?) {
        val app = context.applicationContext
        // 저장 후 10초 안에 온 요청은 어느 경로(블루투스·Wi-Fi·수동)든 무시한다.
        if (!ConnState.allowRecord(app)) {
            DiagLog.add(app, "무시: 직전 저장 후 10초 이내 요청 (${event.type})")
            Log.w("RecordLauncher", "무시: 직전 저장 후 10초 이내 요청 (type=${event.type})")
            pending?.finish()
            return
        }
        // 서비스를 띄우기 전에 이력부터 남긴다 — 이후 단계가 막히거나 프로세스가 죽어도 기록은 남는다.
        val saved = runCatching { Recorder.save(app, event) }
            .onFailure {
                DiagLog.add(app, "이력 저장 실패: ${it.javaClass.simpleName} ${it.message}")
                Log.w("RecordLauncher", "이력 저장 실패", it)
            }
            .getOrDefault(event)
        if (saved.recordId >= 0) {
            DiagLog.add(app, "이력 저장됨 (#${saved.recordId}, ${event.type})")
        }
        try {
            app.startForegroundService(saved.toIntent(app))
            DiagLog.add(app, "위치 서비스 시작 요청")
            pending?.finish()
        }
        catch (e: Exception) {
            DiagLog.add(app, "위치 서비스 시작 실패 → 직접 위치 확인: ${e.javaClass.simpleName}")
            Log.w("RecordLauncher", "포그라운드 서비스를 시작하지 못해 직접 위치를 구합니다", e)
            // 리시버는 길어야 10초 안팎이라 위치 대기를 짧게 줄인다.
            thread(name = "park-record") {
                try {
                    runBlocking { Recorder.record(app, saved, withLocation = true, locationTimeoutMs = 6_000) }
                }
                finally {
                    pending?.finish()
                }
            }
        }
    }
}
