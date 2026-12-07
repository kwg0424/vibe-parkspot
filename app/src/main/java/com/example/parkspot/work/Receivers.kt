package com.example.parkspot.work

import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.example.parkspot.data.RecordType
import com.example.parkspot.data.SettingsStore

/**
 * 블루투스 연결/해제 처리. 상시 백그라운드 서비스 없이 매니페스트 리시버([BluetoothReceiver])만으로 받는다.
 * (감시 서비스가 있던 버전은 태그 bt-service-baseline 에 있다.)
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
        if (!settings.bluetoothActive) {
            DiagLog.add(context, "무시: 블루투스 감지가 꺼져 있거나 기기를 안 골랐음 (토글=${settings.bluetoothEnabled}, 기기=${settings.bluetoothAddress.isNotBlank()})")
            return false
        }
        // 이름이 아니라 주소로 식별한다.
        if (!address.equals(settings.bluetoothAddress, ignoreCase = true)) {
            DiagLog.add(context, "무시: 고른 기기가 아님 (온 것=${DiagLog.mask(address)}, 고른 것=${DiagLog.mask(settings.bluetoothAddress)})")
            return false
        }

        if (action != BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            DiagLog.add(context, "고른 기기 연결됨 (${DiagLog.mask(address)})")
            return false
        }
        if (!settings.autoSaveEnabled) {
            DiagLog.add(context, "무시: 자동 저장이 꺼져 있음")
            return false
        }
        DiagLog.add(context, "고른 기기 해제 감지 (${DiagLog.mask(address)}) → 기록 시도")
        // 시스템이 보낸 해제는 그대로 기록한다. "연결을 본 적이 있어야 한다" 같은 상태 검사는 두지 않는다 —
        // 상시 서비스가 없어 연결 알림을 한 번이라도 놓치면 이후 해제가 계속 버려질 수 있다.
        // 같은 해제가 연달아 오는 중복은 [RecordLauncher] 의 10초 방지가 막는다.
        val event = RecordEvent(RecordType.BLUETOOTH, settings.bluetoothName, null, System.currentTimeMillis())
        RecordLauncher.launch(context, event, pending)
        return true
    }
}

/** 매니페스트로 받는 블루투스 연결/해제. 앱 프로세스가 없을 때도 깨워 준다. */
class BluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        // 어떤 기기든 알림이 앱에 도착하는지부터 남긴다. 이 줄이 안 보이면 시스템이 앱에 알림을 안 보낸 것이다.
        DiagLog.add(context, "수신 ${intent.action?.substringAfterLast('.')} (${DiagLog.mask(device?.address)})")
        if (device == null) return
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
