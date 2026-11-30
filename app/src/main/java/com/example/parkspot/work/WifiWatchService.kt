package com.example.parkspot.work

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.util.Log
import com.example.parkspot.data.RecordType
import com.example.parkspot.data.SettingsStore
import com.example.parkspot.util.Permissions

/**
 * ★ 되돌릴 지점 [REVERT-POINT: WIFI-PENDINGINTENT] ★
 * 이 파일의 Wi-Fi 감시는 "상시 포그라운드 서비스"에서 "PendingIntent 네트워크 콜백"으로 바꾼 것이다.
 * 위치가 잘 저장되지 않으면 이전 방식으로 되돌린다:
 *   git show wifi-service-baseline:app/src/main/java/com/example/parkspot/work/WifiWatchService.kt
 * (태그 `wifi-service-baseline` = 커밋 dc265d2, 상시 서비스 방식 `WifiWatchService` 가 있던 마지막 상태.
 *  되돌릴 때는 AndroidManifest 의 `.work.WifiNetworkReceiver` 를 `.work.WifiWatchService` 선언으로 바꾸고
 *  Monitor.sync 의 Wi-Fi 분기를 서비스 시작/정지로 돌려야 한다.)
 *
 * Wi-Fi 감시. 상시 서비스 없이 `registerNetworkCallback(request, PendingIntent)` 로 등록해 두면
 * Wi-Fi 연결·끊김 때만 시스템이 [WifiNetworkReceiver] 를 깨워 준다(앱 프로세스가 없어도 전달).
 * 콜백 등록은 재부팅하면 사라지므로 부팅 후·앱 시작·설정 저장 때 [Monitor.sync] 가 다시 등록한다.
 */
object WifiWatch {
    private const val TAG = "WifiWatch"

    fun key(ssid: String) = "wifi:$ssid"

    private fun pendingIntent(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app,
        0,
        Intent(app, WifiNetworkReceiver::class.java),
        // 시스템이 네트워크 정보를 extra 로 채워 보내야 하므로 mutable 이어야 한다.
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    fun register(app: Context) {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val pi = pendingIntent(app)
        runCatching {
            // 이미 등록돼 있으면 걷고 새로 건다. 등록 직후 현재 연결 상태가 한 번 전달된다.
            runCatching { manager.unregisterNetworkCallback(pi) }
            manager.registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                pi,
            )
        }.onFailure { Log.w(TAG, "Wi-Fi 감시 등록 실패", it) }
    }

    fun unregister(app: Context) {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        runCatching { manager.unregisterNetworkCallback(pendingIntent(app)) }
    }

    /**
     * 지금 연결된 Wi-Fi 의 SSID. 연결돼 있지 않으면 빈 문자열, 연결은 됐지만 이름을 읽을 수 없으면
     * (위치 권한·위치 서비스 꺼짐 등) null — 이때는 끊김으로 오해하지 않도록 호출한 쪽이 무시해야 한다.
     */
    @Suppress("DEPRECATION")
    fun currentSsid(app: Context): String? {
        if (!Permissions.hasFineLocation(app)) {
            return null
        }
        val info = app.getSystemService(WifiManager::class.java)?.connectionInfo ?: return null
        val ssid = info.ssid?.trim('"').orEmpty()
        if (ssid.isEmpty() || ssid == WifiManager.UNKNOWN_SSID) {
            return if (info.networkId == -1) "" else null
        }
        return ssid
    }

    /** Wi-Fi 상태가 바뀐 뒤 지정한 SSID 기준으로 연결/해제를 판단한다. 기록을 맡겼으면 true. */
    fun evaluate(app: Context, pending: BroadcastReceiver.PendingResult?): Boolean {
        val settings = SettingsStore(app).load()
        val target = settings.wifiSsid
        if (!settings.wifiActive) {
            return false
        }
        val current = currentSsid(app) ?: return false
        val key = key(target)

        if (current == target) {
            ConnState.onConnected(app, key)
            return false
        }
        // 지정한 SSID 로 연결돼 있던 것을 확인한 적이 있을 때만, 거기서 벗어난 것을 해제로 본다.
        if (!settings.autoSaveEnabled || !ConnState.wasConnected(app, key) || !ConnState.shouldRecordDisconnect(app, key)) {
            return false
        }
        val event = RecordEvent(RecordType.WIFI, null, target, System.currentTimeMillis())
        RecordLauncher.launch(app, event, pending)
        return true
    }
}

/** 시스템이 Wi-Fi 네트워크 변화를 PendingIntent 로 보내는 곳. UI 없이 판단만 하고 끝낸다. */
class WifiNetworkReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        if (!WifiWatch.evaluate(context.applicationContext, pending)) {
            // 기록을 맡기지 않았으면 비동기 대기를 바로 끝낸다.
            pending.finish()
        }
    }
}

/** 설정에 맞게 감시를 켜고 끈다. 앱 시작·설정 저장·부팅 후에 부른다. */
object Monitor {
    fun sync(context: Context) {
        val app = context.applicationContext
        val settings = SettingsStore(app).load()
        val btIntent = Intent(app, BluetoothWatchService::class.java)
        val autoIntent = Intent(app, AutoWatchService::class.java)

        val wifiWatch = settings.wifiActive && Permissions.hasFineLocation(app)
        val btWatch = settings.bluetoothActive && Permissions.hasBluetoothConnect(app)
        val autoWatch = settings.autoActive

        // 켜 둔 방식은 모두 동시에 감시하고, 꺼진 방식만 멈춘다.
        if (wifiWatch) WifiWatch.register(app) else WifiWatch.unregister(app)
        toggle(app, btIntent, btWatch)
        toggle(app, autoIntent, autoWatch)
    }

    private fun toggle(app: Context, intent: Intent, on: Boolean) {
        if (on) {
            runCatching { app.startForegroundService(intent) }
                .onFailure { Log.w("Monitor", "감시 서비스를 시작하지 못했습니다", it) }
        }
        else {
            app.stopService(intent)
        }
    }
}
