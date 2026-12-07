package com.example.parkspot.work

import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.IntentSender
import androidx.core.content.ContextCompat
import com.example.parkspot.data.ParkSettings

/**
 * 블루투스 연결/해제를 상시 백그라운드 서비스 없이 받기 위한 "연동 기기" 등록.
 *
 * 이 기기에서는 매니페스트 리시버로 블루투스 연결/해제 알림이 앱에 오지 않았다(진단 기록에 수신 줄이 없었다).
 * 안드로이드의 CompanionDeviceManager 에 기기를 한 번 연동(시스템 승인 화면)해 두면, 연결·해제 때
 * 시스템이 [PresenceService] 를 잠깐 깨워서 알려 준다. 앱이 상시 알림을 띄우는 서비스를 돌릴 필요가 없다.
 */
object CompanionLink {

    private fun manager(context: Context): CompanionDeviceManager? =
        context.getSystemService(CompanionDeviceManager::class.java)

    private fun addressOf(info: AssociationInfo): String = info.deviceMacAddress?.toString().orEmpty()

    fun findAssociation(context: Context, address: String): AssociationInfo? = runCatching {
        manager(context)?.myAssociations?.firstOrNull { addressOf(it).equals(address, ignoreCase = true) }
    }.getOrNull()

    fun isLinked(context: Context, address: String): Boolean =
        address.isNotBlank() && findAssociation(context, address) != null

    /** 연동 id 로 기기 주소를 찾는다([PresenceService] 가 이벤트를 받았을 때). */
    fun addressOf(context: Context, associationId: Int): String? = runCatching {
        manager(context)?.myAssociations?.firstOrNull { it.id == associationId }?.let { addressOf(it) }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * 시스템 승인 화면을 띄워 [address] 기기를 연동한다. 승인 화면은 [onPending] 으로 받은 IntentSender 를
     * 화면에서 실행해 보여줘야 한다. 연동이 끝나면 곧바로 연결/해제 감시를 시작한다.
     */
    fun associate(context: Context, address: String, onPending: (IntentSender) -> Unit, onResult: (Boolean) -> Unit) {
        val app = context.applicationContext
        val manager = manager(app)
        if (manager == null) {
            DiagLog.add(app, "연동 불가: 이 기기는 연동 기기 기능을 지원하지 않음")
            onResult(false)
            return
        }
        val filter = BluetoothDeviceFilter.Builder().setAddress(address).build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter)
            .setSingleDevice(true)
            .build()
        DiagLog.add(app, "기기 연동 요청 (${DiagLog.mask(address)})")
        manager.associate(request, ContextCompat.getMainExecutor(app), object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) {
                onPending(intentSender)
            }

            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                DiagLog.add(app, "기기 연동됨 (${DiagLog.mask(addressOf(associationInfo))})")
                startObserving(app, associationInfo.id)
                onResult(true)
            }

            override fun onFailure(error: CharSequence?) {
                DiagLog.add(app, "기기 연동 실패: ${error ?: "알 수 없음"}")
                onResult(false)
            }
        })
    }

    private fun startObserving(context: Context, associationId: Int) {
        runCatching {
            manager(context)?.startObservingDevicePresence(
                ObservingDevicePresenceRequest.Builder().setAssociationId(associationId).build(),
            )
        }.onFailure { DiagLog.add(context, "연결 감시 시작 실패: ${it.javaClass.simpleName} ${it.message}") }
    }

    private fun stopObserving(context: Context, associationId: Int) {
        runCatching {
            manager(context)?.stopObservingDevicePresence(
                ObservingDevicePresenceRequest.Builder().setAssociationId(associationId).build(),
            )
        }
    }

    /**
     * 설정에 맞게 연동을 정리한다. 고른 기기(블루투스를 켠 경우)는 감시를 (다시) 시작하고,
     * 더는 쓰지 않는 기기의 연동은 해제한다. 앱 시작·설정 저장·부팅 후에 부른다.
     */
    fun sync(context: Context, settings: ParkSettings) {
        val app = context.applicationContext
        val manager = manager(app) ?: return
        runCatching {
            val target = if (settings.bluetoothActive) settings.bluetoothAddress else ""
            manager.myAssociations.forEach { info ->
                if (target.isNotBlank() && addressOf(info).equals(target, ignoreCase = true)) {
                    startObserving(app, info.id)
                }
                else {
                    stopObserving(app, info.id)
                    manager.disassociate(info.id)
                }
            }
        }
    }
}
