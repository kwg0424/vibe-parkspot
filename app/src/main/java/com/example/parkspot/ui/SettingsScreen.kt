package com.example.parkspot.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.parkspot.data.CARTO_TILE_URL
import com.example.parkspot.data.DisconnectRecord
import com.example.parkspot.util.Formatting
import com.example.parkspot.data.MAX_ZOOM
import com.example.parkspot.data.MIN_ZOOM
import com.example.parkspot.data.OSM_TILE_URL
import com.example.parkspot.data.ParkSettings
import com.example.parkspot.util.Permissions
import com.example.parkspot.work.DiagLog

/**
 * 설정 화면. 값은 화면 안에서만 바꾸다가 `완료` 를 누르면 한 번에 저장하고 첫 화면으로 돌아간다.
 * 저장에 실패하면 오류를 보여주고 이 화면에 남는다. 뒤로가기·`닫기` 는 저장하지 않는다.
 */
/** 진단 기록 카드를 설정 화면에 보일지. 기록은 항상 남기고, 화면에서만 숨긴다. 확인이 필요하면 true 로 바꿔 빌드한다. */
private const val SHOW_DIAG = false

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    initial: ParkSettings,
    records: List<DisconnectRecord>,
    onPickRecord: (DisconnectRecord) -> Unit,
    onSave: (ParkSettings) -> Boolean,
    isLinked: (String) -> Boolean,
    onLink: (String) -> Unit,
    onClose: () -> Unit,
) {
    var showHistory by remember { mutableStateOf(false) }
    var showDiag by remember { mutableStateOf(false) }
    var diagLines by remember { mutableStateOf<List<String>>(emptyList()) }
    val context = LocalContext.current

    var btEnabled by remember { mutableStateOf(initial.bluetoothEnabled) }
    var wifiEnabled by remember { mutableStateOf(initial.wifiEnabled) }
    var autoEnabled by remember { mutableStateOf(initial.autoEnabled) }
    var btAddress by remember { mutableStateOf(initial.bluetoothAddress) }
    var btName by remember { mutableStateOf(initial.bluetoothName) }
    var wifiSsid by remember { mutableStateOf(initial.wifiSsid) }
    var zoom by remember { mutableIntStateOf(initial.zoom) }
    var externalEnabled by remember { mutableStateOf(initial.externalEnabled) }
    var autoSaveEnabled by remember { mutableStateOf(initial.autoSaveEnabled) }
    var error by remember { mutableStateOf<String?>(null) }
    var showBtList by remember { mutableStateOf(false) }
    var showWifiList by remember { mutableStateOf(false) }
    // 목록은 버튼을 눌렀을 때만 펼치고, 한 번에 하나만 보인다. 설정에 다시 들어오면 둘 다 접혀 있다.
    val btListVisible = showBtList
    val wifiListVisible = showWifiList

    // 권한은 시스템 설정 화면을 거쳐 바뀔 수 있어 화면이 다시 보일 때마다 새로 읽는다.
    var permTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permissionsOk = permTick.let { Permissions.allGranted(context) }

    // 백그라운드 위치("항상 허용")는 다른 위치 권한이 허용된 뒤에 따로 요청해야 한다.
    val requestBackground = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++ }
    val requestBasic = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permTick++
        if (Permissions.hasFineLocation(context) && !Permissions.hasBackgroundLocation(context)) {
            requestBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    val btPicker = rememberBluetoothPicker()
    val wifiPicker = rememberWifiPicker()
    LaunchedEffect(btEnabled, btListVisible) {
        if (btEnabled && btListVisible) btPicker.refresh()
    }

    // 바꾸는 즉시 저장한다(슬라이더를 끌 때 매번 쓰지 않도록 잠깐 멈추면 저장).
    val current = ParkSettings(
        bluetoothEnabled = btEnabled,
        wifiEnabled = wifiEnabled,
        autoEnabled = autoEnabled,
        bluetoothAddress = btAddress,
        bluetoothName = btName,
        wifiSsid = wifiSsid,
        tileUrl = OSM_TILE_URL,
        zoom = zoom,
        externalEnabled = externalEnabled,
        autoSaveEnabled = autoSaveEnabled,
    )
    var lastSaved by remember { mutableStateOf(initial) }
    val latest by rememberUpdatedState(current)

    fun persist(value: ParkSettings) {
        if (value == lastSaved) {
            return
        }
        if (onSave(value)) {
            lastSaved = value
            error = null
        }
        else {
            error = "설정을 저장하지 못했습니다. 저장 공간을 확인하고 다시 시도해 주세요."
        }
    }
    LaunchedEffect(current) {
        delay(250)
        persist(current)
    }
    // 대기 중에 화면을 닫거나 뒤로 가도 마지막 변경이 사라지지 않게 한다.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                persist(latest)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 목록을 펼친 상태에서 뒤로가면 목록만 접는다. 예측형 뒤로가기는 이 핸들러가 켜져 있을 때만 가로챈다.
    BackHandler(enabled = showBtList || showWifiList) {
        showBtList = false
        showWifiList = false
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Text("설정", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge) },
                actions = { TextButton(onClick = onClose) { Text("닫기") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink, titleContentColor = TextPrimary),
            )
        },
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 권한 — 최상단. 모두 허용되면 숨긴다.
            if (!permissionsOk) {
                SectionCard {
                    Text("권한이 더 필요합니다", style = MaterialTheme.typography.titleSmall, color = Amber)
                    Text(
                        "위치(항상 허용), 근처 기기, 알림 권한이 있어야 화면이 꺼져 있을 때도 연결 해제를 감지하고 위치를 기록합니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { requestBasic.launch(Permissions.basicPermissions()) }) { Text("권한 허용") }
                        OutlinedButton(onClick = { context.startActivity(Permissions.appSettingsIntent(context)) }) {
                            Text("앱 설정 열기")
                        }
                    }
                }
            }

            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Danger) }

            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("자동 저장", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            "끄면 연결이 끊겨도 위치를 자동으로 저장하지 않음",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                    Switch(checked = autoSaveEnabled, onCheckedChange = { autoSaveEnabled = it })
                }
            }

            // ── 감지 방식(블루투스·Wi-Fi·안드로이드 오토를 각각 켜고 끔) + 켠 방식의 대상 ──
            // 자동 저장이 꺼져 있으면 회색으로 비활성화한다.
            Box {
            SectionCard(modifier = Modifier.alpha(if (autoSaveEnabled) 1f else 0.4f), spacing = 4.dp) {
                Text("연결 감지 방식", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    "켠 방식은 동시에 감지 · 끄면 선택이 지워집니다",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                // 블루투스 해제 감지는 기기를 시스템에 "연동"해 두어야 상시 서비스 없이 받을 수 있다.
                // 연동 상태 안내를 설명 바로 아래 줄에 보여준다.
                if (btEnabled && btAddress.isNotBlank()) {
                    if (isLinked(btAddress)) {
                        Text(
                            "기기 연동됨 · 연결이 끊기면 시스템이 앱을 깨워 기록합니다",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                    else {
                        // 안내 문구와 `기기 연동` 버튼을 같은 줄에 둔다(문구는 한 줄에 들어가게 짧게).
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "해제 감지에 기기 연동 필요",
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = Amber,
                            )
                            OutlinedButton(onClick = { onLink(btAddress) }) { Text("기기 연동") }
                        }
                    }
                }
                HorizontalDivider(color = Surface2)
                // 선택한 기기가 지금 연결돼 있는지(연결 상태는 아래에서 3초마다 다시 읽는다).
                val selectedConnected = btEnabled && btAddress.isNotBlank() &&
                    btPicker.devices.any { it.address == btAddress && it.connected }
                ModeToggleRow(
                    title = "블루투스",
                    checked = btEnabled,
                    // 선택한 기기는 이름만 보여준다(주소는 목록에서만). 없으면 "없음".
                    detail = when {
                        btAddress.isBlank() -> "없음"
                        selectedConnected -> "$btName · 연결됨"
                        else -> btName
                    },
                    detailMissing = btAddress.isBlank(),
                    expanded = showBtList,
                    onToggleExpand = {
                        showBtList = !showBtList
                        if (showBtList) {
                            showWifiList = false
                            btPicker.refresh()
                        }
                    },
                ) {
                    btEnabled = it
                    showBtList = false
                    if (!it) {
                        // 끄면 저장된 기기도 지운다.
                        btAddress = ""
                        btName = ""
                    }
                }
                if (btEnabled) {
                    // 선택한 기기가 지금 연결돼 있는지(연결 상태는 3초마다 다시 읽는다).
                    LaunchedEffect(Unit) {
                        while (true) {
                            delay(3_000)
                            btPicker.refresh()
                        }
                    }
                    if (!btPicker.available) {
                        Text("이 기기는 블루투스를 지원하지 않습니다.", style = MaterialTheme.typography.bodySmall, color = Danger)
                    }
                    else if (!Permissions.hasBluetoothConnect(context)) {
                        Text(
                            "근처 기기 권한을 허용하면 기기를 고를 수 있습니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Amber,
                        )
                    }
                    if (btListVisible) ListPanel {
                        if (btPicker.devices.isEmpty()) {
                            Text(
                                "표시할 기기가 없습니다. 블루투스 설정에서 먼저 기기를 페어링해 주세요.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                        }
                        btPicker.devices.forEachIndexed { index, device ->
                            if (index > 0) {
                                HorizontalDivider(color = Surface1)
                            }
                            PickRow(
                                title = "${device.name} (${device.address})",
                                // 페어링된 기기는 따로 표시하지 않고, 연결 상태는 오른쪽 끝에 둔다.
                                subtitle = if (device.bonded) "" else "주변 기기",
                                status = if (device.connected) "연결됨" else null,
                                selected = device.address == btAddress,
                                onClick = {
                                    btAddress = device.address
                                    btName = device.name
                                    showBtList = false
                                    // 고르는 즉시 시스템 연동 승인 화면을 띄운다(이미 연동돼 있으면 건너뜀).
                                    if (!isLinked(device.address)) onLink(device.address)
                                },
                            )
                        }
                    }
                }
                HorizontalDivider(color = Surface2)
                ModeToggleRow(
                    title = "Wi-Fi",
                    checked = wifiEnabled,
                    // 선택한 네트워크. 없으면 "없음".
                    detail = if (wifiSsid.isBlank()) "없음" else wifiSsid,
                    detailMissing = wifiSsid.isBlank(),
                    expanded = showWifiList,
                    onToggleExpand = {
                        showWifiList = !showWifiList
                        if (showWifiList) {
                            showBtList = false
                            wifiPicker.rescan()
                        }
                    },
                ) {
                    wifiEnabled = it
                    showWifiList = false
                    if (!it) {
                        // 끄면 저장된 네트워크도 지운다.
                        wifiSsid = ""
                    }
                }
                if (wifiEnabled) {
                    if (!Permissions.hasFineLocation(context)) {
                        Text(
                            "Wi-Fi 이름(SSID)을 읽으려면 위치 권한이 필요합니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Amber,
                        )
                    }
                    if (wifiListVisible) ListPanel {
                        wifiPicker.current?.let { current ->
                            PickRow(
                                title = current,
                                subtitle = "",
                                status = "현재 연결됨",
                                selected = current == wifiSsid,
                                onClick = { wifiSsid = current; showWifiList = false },
                            )
                        }
                        wifiPicker.networks.filter { it != wifiPicker.current }.forEachIndexed { index, ssid ->
                            // 박스 맨 위 항목 앞에는 구분선을 두지 않는다(현재 연결된 네트워크가 있을 때만 그 아래에 둔다).
                            if (index > 0 || wifiPicker.current != null) {
                                HorizontalDivider(color = Surface1)
                            }
                            PickRow(
                                title = ssid,
                                subtitle = "",
                                selected = ssid == wifiSsid,
                                onClick = { wifiSsid = ssid; showWifiList = false },
                            )
                        }
                    }
                }
                HorizontalDivider(color = Surface2)
                ModeToggleRow("안드로이드 오토", autoEnabled) { autoEnabled = it }
            }
            if (!autoSaveEnabled) {
                Box(
                    Modifier
                        .matchParentSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        },
                )
            }
            }

            // ── 이전 저장 기록(최근 10개) ──
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "이전 저장 기록",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    OutlinedButton(onClick = { showHistory = true }) { Text("보기") }
                }
            }

            // 기록은 팝업으로 보여준다. 항목을 누르면 지금처럼 그 기록을 골라 첫 화면으로 돌아간다.
            if (showHistory) {
                AlertDialog(
                    onDismissRequest = { showHistory = false },
                    containerColor = Surface1,
                    title = { Text("이전 저장 기록", style = MaterialTheme.typography.titleMedium, color = TextPrimary) },
                    text = {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 420.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            if (records.isEmpty()) {
                                Text("저장된 기록이 없습니다", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            }
                            records.forEachIndexed { index, record ->
                                if (index > 0) {
                                    HorizontalDivider(color = Surface2)
                                }
                                PickRow(
                                    title = record.label,
                                    subtitle = Formatting.exactTime(record.disconnectTime) +
                                        (record.address?.takeIf { it.isNotBlank() }?.let { "\n$it" } ?: ""),
                                    selected = false,
                                    onClick = {
                                        showHistory = false
                                        onPickRecord(record)
                                    },
                                )
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showHistory = false }) { Text("닫기") } },
                )
            }

            // ── 루틴 연동 ──
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("외부 앱 제어", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            "다른 앱이 현재 위치 저장을 실행하도록 허용",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                    Switch(checked = externalEnabled, onCheckedChange = { externalEnabled = it })
                }
            }

            // ── 진단 기록 — 기록이 안 남을 때 원인을 앱 안에서 확인한다(평소엔 숨김, SHOW_DIAG 로 켠다) ──
            if (SHOW_DIAG) SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("진단 기록", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            "블루투스 알림이 앱에 도착했는지, 어디서 막혔는지 보여 줍니다",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                    OutlinedButton(onClick = { diagLines = DiagLog.all(context); showDiag = true }) { Text("보기") }
                }
            }

            if (SHOW_DIAG && showDiag) {
                AlertDialog(
                    onDismissRequest = { showDiag = false },
                    containerColor = Surface1,
                    title = { Text("진단 기록 (최신이 위)", style = MaterialTheme.typography.titleMedium, color = TextPrimary) },
                    text = {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 420.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            if (diagLines.isEmpty()) {
                                Text(
                                    "아직 기록이 없습니다. 블루투스를 연결했다 끊은 뒤 다시 열어 보세요.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted,
                                )
                            }
                            diagLines.forEach { line ->
                                Text(line, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                                HorizontalDivider(color = Surface2)
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { DiagLog.clear(context); diagLines = emptyList() }) { Text("지우기") }
                    },
                    confirmButton = { TextButton(onClick = { showDiag = false }) { Text("닫기") } },
                )
            }
        }
    }
}

@Composable
private fun ModeToggleRow(
    title: String,
    checked: Boolean,
    detail: String? = null,
    detailMissing: Boolean = false,
    expanded: Boolean = false,
    onToggleExpand: (() -> Unit)? = null,
    onChange: (Boolean) -> Unit,
) {
    // 켜고 끄는 건 오른쪽 스위치뿐이다. 왼쪽(화살표·이름·지정된 기기)은 목록을 펼치고 접는다.
    val expandable = checked && onToggleExpand != null
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .then(if (expandable) Modifier.clickable { onToggleExpand?.invoke() } else Modifier)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onToggleExpand != null) {
                // 펼칠 수 있는 항목이라는 표시. 꺼져 있으면 흐리게 둔다.
                Text(
                    if (expanded) "▾" else "▸",
                    modifier = Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (expandable) TextPrimary else TextMuted,
                )
            }
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            if (checked && detail != null) {
                Text(
                    detail,
                    modifier = Modifier.padding(start = 10.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (detailMissing) Amber else TealSoft,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun PickRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit, status: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            // 목록 글자는 작게, 보조 줄은 있을 때만 보여준다.
            Text(title, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }
        // 오른쪽 끝: 연결 상태(연결됨·현재 연결됨)와 선택 표시
        if (status != null) {
            Text(status, modifier = Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
        if (selected) {
            Text("선택됨", modifier = Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = TealSoft)
        }
    }
}

/**
 * 블루투스·Wi-Fi 기기 목록을 감싸는 박스. 카드보다 한 단계 밝은 색의 둥근 영역이라
 * 펼친 목록이 카드의 다른 줄(토글·설명)과 구분돼 보인다. 안쪽 구분선은 박스보다 어두운 색을 쓴다.
 */
@Composable
private fun ListPanel(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Surface2, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 2.dp),
        content = content,
    )
}
