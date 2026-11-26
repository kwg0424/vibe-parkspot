package com.example.parkspot.work

import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.example.parkspot.data.DetectionType
import com.example.parkspot.data.RecordType
import com.example.parkspot.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 블루투스 감시 서비스. 매니페스트 리시버만으로는 기기에 따라(키보드·마우스 등) 연결 해제 알림이
 * 오지 않거나 늦을 수 있어서, 감시하는 동안 계속 떠서 두 가지로 한 번 더 확인한다.
 *  1) 이 서비스가 직접 등록한 리시버로 ACL 연결/해제를 받는다.
 *  2) 몇 초마다 지정한 기기의 연결 상태를 읽어, 연결돼 있다가 끊어진 걸 발견하면 기록한다.
 * 같은 해제가 여러 경로로 와도 [ConnState] 때문에 한 번만 기록된다.
 */
class BluetoothWatchService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var receiver: BroadcastReceiver? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val settings = SettingsStore(this).load()
        if (settings.detectionType != DetectionType.BLUETOOTH || settings.bluetoothAddress.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(
            Notifications.ID_WATCH,
            Notifications.watchingBluetooth(this, settings.bluetoothName),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        // 설정이 바뀌어 다시 시작될 수 있으니 기존 것을 걷고 새로 건다.
        stopWatching()
        startWatching()
        return START_STICKY
    }

    private fun startWatching() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val device = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
                BluetoothEvents.handle(c, i.action, device.address, null)
            }
        }
        receiver = r
        registerReceiver(
            r,
            IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            },
            Context.RECEIVER_NOT_EXPORTED,
        )

        pollJob = scope.launch {
            var wasConnected = false
            var missCount = 0
            while (isActive) {
                val settings = SettingsStore(applicationContext).load()
                val address = settings.bluetoothAddress
                // 연결 상태를 알 수 없으면(null) 이 보조 확인은 건너뛴다.
                val connected = if (address.isBlank()) null else BluetoothState.isConnected(applicationContext, address)
                if (connected == true) {
                    wasConnected = true
                    missCount = 0
                    ConnState.onConnected(applicationContext, BluetoothEvents.key(address))
                }
                else if (connected == false && wasConnected) {
                    // 한 번 안 보인 걸로 끊김으로 보지 않고 연속 두 번 확인한다.
                    missCount++
                    if (missCount >= 2) {
                        wasConnected = false
                        missCount = 0
                        BluetoothEvents.handle(applicationContext, BluetoothDevice.ACTION_ACL_DISCONNECTED, address, null)
                    }
                }
                delay(POLL_MS)
            }
        }
    }

    private fun stopWatching() {
        pollJob?.cancel()
        pollJob = null
        receiver?.let { runCatching { unregisterReceiver(it) } }
        receiver = null
    }

    override fun onDestroy() {
        stopWatching()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val POLL_MS = 4_000L
    }
}

/** 지정한 기기가 지금 연결돼 있는지 읽는다. 알 수 없으면 null. */
object BluetoothState {
    @android.annotation.SuppressLint("MissingPermission")
    fun isConnected(context: Context, address: String): Boolean? {
        val manager = context.getSystemService(android.bluetooth.BluetoothManager::class.java) ?: return null
        val adapter = manager.adapter ?: return null
        if (!adapter.isEnabled) {
            return false
        }
        val device = runCatching { adapter.getRemoteDevice(address.uppercase()) }.getOrNull() ?: return null
        // 숨은 isConnected() — 막혀 있으면 null 이라 이 보조 확인은 동작하지 않는다.
        return runCatching { BluetoothDevice::class.java.getMethod("isConnected").invoke(device) as? Boolean }.getOrNull()
    }
}