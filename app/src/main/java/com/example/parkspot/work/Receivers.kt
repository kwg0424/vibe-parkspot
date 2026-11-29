package com.example.parkspot.work

import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.example.parkspot.data.DetectionType
import com.example.parkspot.data.RecordType
import com.example.parkspot.data.SettingsStore

/**
 * 블루투스 연결/해제 처리 공통 로직. 매니페스트 리시버([BluetoothReceiver])와 감시 서비스
 * ([BluetoothWatchService])가 같은 이벤트를 받아도 [ConnState] 로 한 번만 기록된다.
 */
object BluetoothEvents {
    /** 설정에서 지정한 기기(주소 기준) 하나만 처리하고 나머지는 무시한다. 기록을 맡겼으면 true. */
    fun handle(context: Context, action: String?, address: String, pending: BroadcastReceiver.PendingResult?): Boolean {
        // 어떤 기기든 연결/해제를 기록해 둔다(설정 화면의 "연결됨" 표시용).
        when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> AclTracker.set(context, address, true)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> AclTracker.set(context, address, false)
        }

        val settings = SettingsStore(context).load()
        if (settings.detectionType != DetectionType.BLUETOOTH || settings.bluetoothAddress.isBlank()) {
            return false
        }
        // 이름이 아니라 주소로 식별한다.
        if (!address.equals(settings.bluetoothAddress, ignoreCase = true)) {
            return false
        }

        val key = key(settings.bluetoothAddress)
        when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> ConnState.onConnected(context, key)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                if (!settings.autoSaveEnabled) {
                    return false
                }
                if (!ConnState.shouldRecordDisconnect(context, key)) {
                    return false
                }
                val event = RecordEvent(RecordType.BLUETOOTH, settings.bluetoothName, null, System.currentTimeMillis())
                RecordLauncher.launch(context, event, pending)
                return true
            }
        }
        return false
    }

    fun key(address: String) = "bt:${address.uppercase()}"
}

/** 매니페스트로 받는 블루투스 연결/해제. 앱 프로세스가 없을 때도 깨워 준다. */
class BluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        val pending = goAsync()
        if (!BluetoothEvents.handle(context, intent.action, device.address, pending)) {
            // 기록을 맡기지 않았으면 비동기 대기를 바로 끝낸다.
            pending.finish()
        }
    }
}
/**
 * 삼성 모드 및 루틴 같은 외부 자동화가 보내는 `com.example.parkspot.SAVE_LOCATION` 을 받아
 * 현재 위치를 저장한다. 앱 화면은 열리지 않는다.
 *
 * exported=true 여야 다른 앱이 보낼 수 있으므로 무단 호출은 여기서 막는다.
 *  - 설정의 "외부 호출 허용" 이 켜져 있어야 한다(기본 꺼짐).
 *  - 정해진 action 만 처리하고, 5초 안의 반복 호출은 무시한다.
 *  - 입력값(extra)은 받지 않는다 — 위치와 시각은 항상 앱이 직접 구한다.
 */
class SaveLocationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SAVE_LOCATION) {
            return
        }
        if (!SettingsStore(context).load().externalEnabled) {
            Log.w(TAG, "거부: 외부 호출 허용이 꺼져 있음")
            return
        }
        if (!ConnState.allowManual(context)) {
            Log.w(TAG, "거부: 호출 간격이 너무 짧음")
            return
        }
        val event = RecordEvent(RecordType.MANUAL, null, null, System.currentTimeMillis())
        RecordLauncher.launch(context, event, goAsync())
    }

    companion object {
        private const val TAG = "SaveLocationReceiver"
        const val ACTION_SAVE_LOCATION = "com.example.parkspot.SAVE_LOCATION"
    }
}

/**
 * 런처 바로가기 / 루틴의 "바로가기 실행" 용 화면 없는 Activity. 앱 안에서 만든 바로가기만 쓰므로
 * exported=false 이고 외부 호출 허용 설정과 무관하게 동작한다(대신 호출 간격은 제한한다).
 */
class SaveLocationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (ConnState.allowManual(this)) {
            val event = RecordEvent(RecordType.MANUAL, null, null, System.currentTimeMillis())
            RecordLauncher.launch(this, event, null)
        }
        finish()
    }
}

/** 부팅·앱 업데이트 후 감시를 다시 켠다. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            AclTracker.clear(context)
        }
        Monitor.sync(context)
    }
}
