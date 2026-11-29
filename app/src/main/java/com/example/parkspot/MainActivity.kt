package com.example.parkspot

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.parkspot.data.DisconnectRecord
import com.example.parkspot.data.HistoryDb
import com.example.parkspot.data.SettingsStore
import com.example.parkspot.ui.HomeScreen
import com.example.parkspot.ui.MapFocus
import com.example.parkspot.ui.MyLocation
import com.example.parkspot.ui.ParkSpotTheme
import com.example.parkspot.util.CurrentLocation
import com.example.parkspot.util.Formatting
import com.example.parkspot.util.Permissions
import com.example.parkspot.work.Monitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ParkSpotTheme { ParkSpotRoot() }
        }
    }
}

@Composable
private fun ParkSpotRoot() {
    val context = LocalContext.current
    val db = remember { HistoryDb.get(context) }
    val settingsStore = remember { SettingsStore(context) }

    var settings by remember { mutableStateOf(settingsStore.load()) }
    var records by remember { mutableStateOf<List<DisconnectRecord>>(emptyList()) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var focus by remember { mutableStateOf<MapFocus?>(null) }
    var focusToken by remember { mutableIntStateOf(0) }
    var myLocation by remember { mutableStateOf<MyLocation?>(null) }
    var permissionsOk by remember { mutableStateOf(Permissions.allGranted(context)) }
    var locateTick by remember { mutableIntStateOf(1) }

    fun moveTo(lat: Double, lng: Double) {
        focusToken++
        focus = MapFocus(lat, lng, focusToken)
    }

    suspend fun reloadRecords() {
        records = withContext(Dispatchers.IO) { db.latest() }
    }

    // 서비스가 기록을 쓰면(같은 프로세스) 목록을 다시 읽는다.
    val changes by HistoryDb.changes.collectAsState()
    LaunchedEffect(changes) { reloadRecords() }

    // 처음 열 때 한 번 필요한 권한을 묻는다. 거부해도 앱은 쓸 수 있다(감지만 제한).
    val requestPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionsOk = Permissions.allGranted(context)
        locateTick++
        Monitor.sync(context)
    }
    LaunchedEffect(Unit) {
        val missing = Permissions.basicPermissions().filter {
            androidx.core.content.ContextCompat.checkSelfPermission(context, it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            requestPermissions.launch(missing.toTypedArray())
        }
    }

    // 설정 화면을 다녀오면 설정이 바뀌어 있을 수 있고, 권한도 시스템 설정을 거쳐 바뀔 수 있다.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                settings = settingsStore.load()
                permissionsOk = Permissions.allGranted(context)
                Monitor.sync(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 현재 위치. 처음 한 번 + `내 위치` 버튼을 누를 때마다 구한다.
    LaunchedEffect(locateTick) {
        val fix = CurrentLocation.get(context, timeoutMs = 15_000) ?: return@LaunchedEffect
        myLocation = MyLocation(fix.location.latitude, fix.location.longitude)
        // 앱을 켜면 항상 내 위치로 이동한다. 기록을 선택해 둔 상태에서는 지도가 튀지 않게 건너뛴다.
        if (selectedId == null) {
            moveTo(fix.location.latitude, fix.location.longitude)
        }
    }

    // 화면이 보이는 동안만 실시간 좌표·고도를 받는다(권한이 바뀌면 다시 시작).
    var liveText by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(permissionsOk, locateTick) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            CurrentLocation.updates(context).collect { loc ->
                liveText = "위도 ${Formatting.coordinate(loc.latitude)} 경도 ${Formatting.coordinate(loc.longitude)}" +
                    if (loc.hasAltitude()) " 고도${Formatting.altitude(loc.altitude)}" else ""
            }
        }
    }

    // 설정 화면의 '이전 저장 기록'에서 고른 기록을 선택하고 지도를 그 위치로 옮긴다.
    val openSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = result.data?.getLongExtra(EXTRA_RECORD_ID, -1L) ?: -1L
        if (id < 0) return@rememberLauncherForActivityResult
        val record = db.latest().firstOrNull { it.id == id } ?: return@rememberLauncherForActivityResult
        records = db.latest()
        selectedId = record.id
        if (record.hasPosition) {
            moveTo(record.latitude!!, record.longitude!!)
        }
    }

    HomeScreen(
        liveText = liveText,
        settings = settings,
        records = records,
        myLocation = myLocation,
        focus = focus,
        selectedId = selectedId,
        permissionsOk = permissionsOk,
        onSelect = { record ->
            selectedId = record.id
            if (record.hasPosition) {
                moveTo(record.latitude!!, record.longitude!!)
            }
        },
        onLocate = {
            selectedId = null
            if (Permissions.hasAnyLocation(context)) {
                locateTick++
                myLocation?.let { moveTo(it.latitude, it.longitude) }
            }
            else {
                requestPermissions.launch(Permissions.locationPermissions())
            }
        },
        onOpenNaver = { record ->
            if (!Formatting.openNaverMap(context, record)) {
                Toast.makeText(context, "네이버 지도를 열 수 없습니다", Toast.LENGTH_SHORT).show()
            }
        },
        onShare = { record ->
            // 클립보드 복사가 아니라 안드로이드 공유창으로 다른 앱에 전달한다.
            val url = Formatting.naverMapUrl(record)
            if (url != null) {
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "공유 위치\n$url")
                // Activity 컨텍스트로 띄우므로 NEW_TASK 를 쓰지 않는다(상태바가 사라지는 문제 방지).
                context.startActivity(Intent.createChooser(send, "공유"))
            }
        },
        onOpenSettings = { openSettings.launch(Intent(context, SettingsActivity::class.java)) },
    )
}
