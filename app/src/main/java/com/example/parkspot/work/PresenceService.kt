package com.example.parkspot.work

import android.bluetooth.BluetoothDevice
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent

/**
 * 연동한 블루투스 기기가 연결되거나 끊길 때 시스템이 앱을 깨워서 알려 주는 곳([CompanionLink] 참고).
 * 앱이 상시 서비스를 돌리지 않아도 시스템이 필요할 때만 이 서비스를 묶어 준다.
 */
class PresenceService : CompanionDeviceService() {

    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        val app = applicationContext
        val address = CompanionLink.addressOf(app, event.associationId)
        val name = when (event.event) {
            DevicePresenceEvent.EVENT_BT_CONNECTED -> "BT_CONNECTED"
            DevicePresenceEvent.EVENT_BT_DISCONNECTED -> "BT_DISCONNECTED"
            DevicePresenceEvent.EVENT_BLE_APPEARED -> "BLE_APPEARED"
            DevicePresenceEvent.EVENT_BLE_DISAPPEARED -> "BLE_DISAPPEARED"
            DevicePresenceEvent.EVENT_ASSOCIATION_REMOVED -> "ASSOCIATION_REMOVED"
            else -> "EVENT_${event.event}"
        }
        // 이 줄이 보이면 시스템이 연동 기기의 연결 변화를 앱에 알려 준 것이다.
        DiagLog.add(app, "연동 기기 이벤트 $name (${DiagLog.mask(address)})")
        if (address == null) return

        when (event.event) {
            DevicePresenceEvent.EVENT_BT_DISCONNECTED, DevicePresenceEvent.EVENT_BLE_DISAPPEARED ->
                BluetoothEvents.handle(app, BluetoothDevice.ACTION_ACL_DISCONNECTED, address, null)
            DevicePresenceEvent.EVENT_BT_CONNECTED, DevicePresenceEvent.EVENT_BLE_APPEARED ->
                BluetoothEvents.handle(app, BluetoothDevice.ACTION_ACL_CONNECTED, address, null)
        }
    }
}
