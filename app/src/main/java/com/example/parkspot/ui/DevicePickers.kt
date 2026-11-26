package com.example.parkspot.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.parkspot.util.Permissions
import com.example.parkspot.work.AclTracker

/** 설정 화면에 보여줄 블루투스 기기 한 개. 식별은 이름이 아니라 [address] 로 한다. */
data class BtDevice(
    val address: String,
    val name: String,
    val bonded: Boolean,
    val connected: Boolean,
)

/** 블루투스 기기를 모은다. 실제 기기 이름만 쓰고, 이름을 알 수 없으면 주소를 대신 보여준다. */
class BluetoothPicker internal constructor(
    val devices: List<BtDevice>,
    val scanning: Boolean,
    val available: Boolean,
    val scan: () -> Unit,
    val refresh: () -> Unit,
)

@SuppressLint("MissingPermission")
@Composable
fun rememberBluetoothPicker(): BluetoothPicker {
    val context = LocalContext.current
    val adapter = remember { context.getSystemService(BluetoothManager::class.java)?.adapter }
    var found by remember { mutableStateOf<Map<String, BluetoothDevice>>(emptyMap()) }
    // 프로파일별 연결 기기. 합집합이 "연결됨" 이고, 연결이 끊기면 다음 읽기에서 사라진다.
    var connectedByProfile by remember { mutableStateOf<Map<Int, Set<String>>>(emptyMap()) }
    val connectedAddresses = connectedByProfile.values.flatten().toSet()
    var scanning by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }

    fun readConnected() {
        if (adapter == null || !Permissions.hasBluetoothConnect(context)) {
            return
        }
        // 지금 연결된 기기를 프로파일에 상관없이 모은다(이어폰·차량·헤드셋뿐 아니라 키보드·마우스·노트북 등도).
        // (1) 시스템이 알려준 ACL 연결/해제를 앱이 기록해 둔 값  (2) 숨은 isConnected()  (3) GATT(BLE) 연결.
        val direct = mutableSetOf<String>()
        direct += AclTracker.connected(context)
        runCatching {
            adapter.bondedDevices.forEach { device ->
                val connected = runCatching {
                    BluetoothDevice::class.java.getMethod("isConnected").invoke(device) as? Boolean
                }.getOrNull()
                if (connected == true) {
                    direct += device.address
                }
            }
        }
        runCatching {
            context.getSystemService(BluetoothManager::class.java)
                ?.getConnectedDevices(BluetoothProfile.GATT)
                ?.forEach { direct += it.address }
        }
        connectedByProfile = connectedByProfile + (-1 to direct)

        // (4) 프로파일별 연결 기기: 오디오·핸즈프리·입력장치(HID)·보청기·LE 오디오.
        listOf(
            BluetoothProfile.A2DP,
            BluetoothProfile.HEADSET,
            BluetoothProfile.HID_DEVICE,
            BluetoothProfile.HEARING_AID,
            BluetoothProfile.LE_AUDIO,
        ).forEach { profile ->
            adapter.getProfileProxy(
                context,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                        val addresses = runCatching { proxy.connectedDevices.map { it.address } }.getOrDefault(emptyList())
                        connectedByProfile = connectedByProfile + (p to addresses.toSet())
                        adapter.closeProfileProxy(p, proxy)
                    }

                    override fun onServiceDisconnected(p: Int) = Unit
                },
                profile,
            )
        }
    }

    // 주변 기기 검색 결과 수신
    DisposableEffect(adapter) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        if (device != null) {
                            found = found + (device.address to device)
                        }
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> scanning = false
                }
            }
        }
        context.registerReceiver(
            receiver,
            IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            },
            Context.RECEIVER_NOT_EXPORTED,
        )
        onDispose {
            runCatching { if (Permissions.hasBluetoothScan(context)) adapter?.cancelDiscovery() }
            context.unregisterReceiver(receiver)
        }
    }

    DisposableEffect(tick) {
        readConnected()
        onDispose { }
    }

    val bonded = if (adapter != null && Permissions.hasBluetoothConnect(context)) {
        runCatching { adapter.bondedDevices.toList() }.getOrDefault(emptyList())
    }
    else {
        emptyList()
    }

    val devices = buildList {
        val seen = mutableSetOf<String>()
        (bonded.map { it to true } + found.values.map { it to false }).forEach { (device, isBonded) ->
            if (seen.add(device.address)) {
                val name = runCatching { device.name }.getOrNull()
                add(
                    BtDevice(
                        address = device.address,
                        name = name?.takeIf { it.isNotBlank() } ?: device.address,
                        bonded = isBonded || device.bondState == BluetoothDevice.BOND_BONDED,
                        connected = device.address in connectedAddresses,
                    ),
                )
            }
        }
    }.sortedWith(compareByDescending<BtDevice> { it.connected }.thenByDescending { it.bonded }.thenBy { it.name })

    return BluetoothPicker(
        devices = devices,
        scanning = scanning,
        available = adapter != null,
        scan = {
            if (adapter != null && Permissions.hasBluetoothScan(context)) {
                found = emptyMap()
                scanning = runCatching { adapter.startDiscovery() }.getOrDefault(false)
            }
        },
        refresh = {
            tick++
            found = found.toMap()
        },
    )
}

/** Wi-Fi 설정 화면용 — 현재 연결된 SSID 와 주변(최근 검색) SSID 목록. */
class WifiPicker internal constructor(
    val current: String?,
    val networks: List<String>,
    val rescan: () -> Unit,
)

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
@Composable
fun rememberWifiPicker(): WifiPicker {
    val context = LocalContext.current
    val manager = remember { context.applicationContext.getSystemService(WifiManager::class.java) }
    var tick by remember { mutableStateOf(0) }

    // 검색이 끝나면 목록을 다시 읽는다.
    DisposableEffect(manager) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                tick++
            }
        }
        context.registerReceiver(receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), Context.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }

    val canRead = Permissions.hasFineLocation(context)
    // tick 이 바뀔 때마다 다시 계산한다.
    val snapshot = tick.let {
        if (manager == null || !canRead) {
            null to emptyList()
        }
        else {
            val current = runCatching { manager.connectionInfo?.ssid }.getOrNull()
                ?.trim('"')
                ?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
            val networks = runCatching { manager.scanResults.map { it.SSID } }.getOrDefault(emptyList())
                .filter { it.isNotBlank() }
                .distinct()
            current to networks
        }
    }

    return WifiPicker(
        current = snapshot.first,
        networks = snapshot.second,
        rescan = {
            // 시스템이 검색 횟수를 제한해서 바로 안 될 수 있다. 그 땐 마지막 결과를 그대로 보여준다.
            runCatching { manager?.startScan() }
            tick++
        },
    )
}

