package com.example.parkspot.work

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.IBinder
import android.util.Log
import com.example.parkspot.data.DetectionType
import com.example.parkspot.data.RecordType
import com.example.parkspot.data.SettingsStore
import com.example.parkspot.util.Permissions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Wi-Fi 감시 서비스. Wi-Fi 연결 변화는 매니페스트 리시버로 받을 수 없어서 감시하는 동안 계속 떠 있다.
 *
 * "연결 해제" 기준: 지정한 SSID 로 연결돼 있던 네트워크가 끊어질 때(onLost)만 기록한다.
 * 다른 Wi-Fi 로 갈아타도 먼저 연결돼 있던 네트워크가 사라지는 순간이 있으므로 그때 기록된다.
 */
class WifiWatchService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var callback: ConnectivityManager.NetworkCallback? = null

    /** 지정한 SSID 로 연결돼 있는 것으로 확인된 네트워크 */
    @Volatile
    private var targetNetwork: Network? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val settings = SettingsStore(this).load()
        if (settings.detectionType != DetectionType.WIFI || settings.wifiSsid.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(
            Notifications.ID_WATCH,
            Notifications.watching(this, settings.wifiSsid),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        // 설정이 바뀌어 다시 시작될 수 있으니 기존 콜백을 걷고 새로 건다.
        unregister()
        register()
        return START_STICKY
    }

    private fun register() {
        val manager = getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val target = SettingsStore(applicationContext).load().wifiSsid
                val ssid = (caps.transportInfo as? WifiInfo)?.ssid?.trim('"')
                if (target.isNotBlank() && ssid == target) {
                    targetNetwork = network
                    ConnState.onConnected(applicationContext, key(target))
                }
            }

            override fun onLost(network: Network) {
                if (network != targetNetwork) {
                    return
                }
                targetNetwork = null
                val settings = SettingsStore(applicationContext).load()
                val ssid = settings.wifiSsid
                if (settings.detectionType != DetectionType.WIFI || ssid.isBlank() || !settings.autoSaveEnabled) {
                    return
                }
                if (!ConnState.shouldRecordDisconnect(applicationContext, key(ssid))) {
                    return
                }
                val event = RecordEvent(RecordType.WIFI, null, ssid, System.currentTimeMillis())
                scope.launch {
                    try {
                        Recorder.record(applicationContext, event)
                    }
                    catch (e: Exception) {
                        Log.w(TAG, "기록 실패", e)
                    }
                }
            }
        }
        callback = cb
        manager.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
            cb,
        )
    }

    private fun unregister() {
        callback?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        callback = null
        targetNetwork = null
    }

    override fun onDestroy() {
        unregister()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "WifiWatchService"

        fun key(ssid: String) = "wifi:$ssid"
    }
}

/** 설정에 맞게 감시 서비스를 켜고 끈다. 앱 시작·설정 저장·부팅 후에 부른다. */
object Monitor {
    fun sync(context: Context) {
        val app = context.applicationContext
        val settings = SettingsStore(app).load()
        val wifiIntent = Intent(app, WifiWatchService::class.java)
        val btIntent = Intent(app, BluetoothWatchService::class.java)

        val wifiWatch = settings.detectionType == DetectionType.WIFI && settings.hasTarget && Permissions.hasFineLocation(app)
        val btWatch = settings.detectionType == DetectionType.BLUETOOTH && settings.hasTarget && Permissions.hasBluetoothConnect(app)

        // 선택한 방식만 감시하고 다른 쪽은 멈춘다.
        toggle(app, wifiIntent, wifiWatch)
        toggle(app, btIntent, btWatch)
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