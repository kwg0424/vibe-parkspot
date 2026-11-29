package com.example.parkspot.ui

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.view.ViewTreeObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.parkspot.data.CARTO_TILE_URL
import com.example.parkspot.data.OSM_TILE_URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import com.example.parkspot.data.DisconnectRecord
import com.example.parkspot.util.Formatting
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.infowindow.InfoWindow

/** 위치를 전혀 모를 때 지도를 처음 여는 곳(서울시청). */
private const val FALLBACK_LAT = 37.5665
private const val FALLBACK_LNG = 126.9780

private const val OSM_COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"

/** 지도를 특정 위치로 옮기라는 요청. [token] 이 바뀌면 같은 좌표여도 다시 이동한다. */
data class MapFocus(val latitude: Double, val longitude: Double, val token: Int)

/** 지도에 찍을 현재 위치 */
data class MyLocation(val latitude: Double, val longitude: Double)

/**
 * OpenStreetMap(osmdroid) 지도. 연결 해제 기록 마커와 현재 위치 마커를 보여준다.
 * [selectedId] 기록은 크게 강조하고 시각·좌표 말풍선을 띄운다.
 *
 * 구글 지도와 달리 API 키는 필요 없지만, OSM 타일 사용 정책상 앱 식별 User-Agent 와
 * 저작자 표시("© OpenStreetMap")가 필요해서 [ensureOsmConfigured] 와 지도 위 링크로 처리한다.
 */
@Composable
fun RecordMap(
    records: List<DisconnectRecord>,
    selectedId: Long?,
    myLocation: MyLocation?,
    tileUrl: String,
    zoom: Int,
    focus: MapFocus?,
    onMarkerClick: (DisconnectRecord) -> Unit,
    onLocateClick: () -> Unit,
    liveText: String? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var mapView by remember { mutableStateOf<MapView?>(null) }

    // OSM 공식 서버가 403 등으로 막혀 있으면 CARTO 로 바꿔서 보여준다.
    var activeTileUrl by remember { mutableStateOf(tileUrl) }
    LaunchedEffect(tileUrl) {
        activeTileUrl = if (tileUrl == OSM_TILE_URL && isOsmBlocked(context)) {
            CARTO_TILE_URL
        }
        else {
            tileUrl
        }
    }

    // 요청이 오면 그 위치로 부드럽게 이동한다. 확대는 설정한 기본 확대 수준 이상으로 맞춘다.
    LaunchedEffect(focus, mapView) {
        val map = mapView
        if (focus != null && map != null) {
            map.controller.animateTo(GeoPoint(focus.latitude, focus.longitude), zoom.toDouble(), 600L)
        }
    }
    // 설정에서 확대 수준을 바꾸고 돌아오면 바로 반영한다.
    LaunchedEffect(zoom, mapView) {
        mapView?.controller?.setZoom(zoom.toDouble())
    }

    // MapView 는 Compose 가 아니라 직접 onResume/onPause/onDetach 를 받아야 타일 스레드가 새지 않는다.
    // 키에 mapView 를 넣으면 안 된다 — factory 에서 mapView 가 채워지는 순간 이펙트가 재시작되며
    // onDispose 가 방금 만든 MapView 에 onDetach() 를 걸어 타일 캐시 writer 를 닫아버린다.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView?.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView?.onDetach()
        }
    }

    val firstWithPosition = records.firstOrNull { it.hasPosition }

    Box(modifier = modifier.clip(RoundedCornerShape(18.dp)).clipToBounds()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                // MapView 를 만들기 전에 끝내야 한다 — 첫 타일 요청이 바로 나가기 때문.
                ensureOsmConfigured(ctx)
                val startLat = firstWithPosition?.latitude ?: myLocation?.latitude ?: FALLBACK_LAT
                val startLng = firstWithPosition?.longitude ?: myLocation?.longitude ?: FALLBACK_LNG
                MapView(ctx).apply {
                    setTileSource(TemplateTileSource(activeTileUrl))
                    tag = activeTileUrl
                    setMultiTouchControls(true)
                    zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                    controller.setZoom(zoom.toDouble())
                    controller.setCenter(GeoPoint(startLat, startLng))
                    // 뷰 크기가 0 일 때 setZoom 은 조용히 무시된다 — 첫 레이아웃 통과 때 한 번 더 확정한다.
                    viewTreeObserver.addOnGlobalLayoutListener(
                        object : ViewTreeObserver.OnGlobalLayoutListener {
                            override fun onGlobalLayout() {
                                if (width > 0 && height > 0) {
                                    controller.setZoom(zoom.toDouble())
                                    controller.setCenter(GeoPoint(startLat, startLng))
                                    viewTreeObserver.removeOnGlobalLayoutListener(this)
                                }
                            }
                        },
                    )
                    onResume()
                    mapView = this
                }
            },
            update = { map ->
                // 설정에서 타일 URL 을 바꾸고 돌아온 경우
                if (map.tag != activeTileUrl) {
                    map.setTileSource(TemplateTileSource(activeTileUrl))
                    map.tag = activeTileUrl
                }

                InfoWindow.closeAllInfoWindowsOn(map)
                map.overlays.removeAll { it is Marker }

                // 선택된 마커가 맨 위에 그려지도록 마지막에 추가한다.
                var selectedMarker: Marker? = null
                records.filter { it.hasPosition }.sortedBy { it.id == selectedId }.forEach { record ->
                    val selected = record.id == selectedId
                    val marker = Marker(map).apply {
                        position = GeoPoint(record.latitude!!, record.longitude!!)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = dot(map.context, if (selected) 0xFF1D9E75.toInt() else 0xFFE2B44F.toInt(), if (selected) 22 else 16)
                        title = record.label
                        snippet = Formatting.exactTime(record.disconnectTime)
                        setOnMarkerClickListener { _, _ ->
                            onMarkerClick(record)
                            true
                        }
                    }
                    map.overlays.add(marker)
                    if (selected) {
                        selectedMarker = marker
                    }
                }

                myLocation?.let { me ->
                    map.overlays.add(
                        Marker(map).apply {
                            position = GeoPoint(me.latitude, me.longitude)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            icon = dot(map.context, 0xFF3D8BFD.toInt(), 14)
                            title = "현재 위치"
                            setOnMarkerClickListener { _, _ -> true }
                        },
                    )
                }
                // 선택한 기록의 시각·위치 말풍선
                selectedMarker?.showInfoWindow()
                map.invalidate()
            },
        )

        // OSM 타일 사용 조건 — 저작자 표시는 지도 위에 항상 보여야 한다.
        Text(
            "© OpenStreetMap",
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
                .background(Surface1.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                .clickable { uriHandler.openUri(OSM_COPYRIGHT_URL) }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            textDecoration = TextDecoration.Underline,
        )

        // 실시간 현재 좌표·고도
        Text(
            liveText ?: "현재 위치 확인 중…",
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .background(Surface1.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary,
            maxLines = 1,
        )

        OutlinedButton(
            onClick = onLocateClick,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = Surface1.copy(alpha = 0.55f), contentColor = TextPrimary),
        ) { Text("내 위치") }
    }
}

/** 지도 마커용 동그란 점(흰 테두리). */
private fun dot(context: Context, color: Int, sizeDp: Int): GradientDrawable {
    val px = (sizeDp * context.resources.displayMetrics.density).toInt()
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke((2 * context.resources.displayMetrics.density).toInt(), 0xFFFFFFFF.toInt())
        setSize(px, px)
    }
}

/** `{z}/{x}/{y}` 자리표시자를 쓰는 아무 타일 서버. 설정에서 입력한 URL 을 그대로 쓸 수 있게 한다. */
private class TemplateTileSource(private val template: String) : OnlineTileSourceBase(
    // 타일 서버마다 캐시가 섞이지 않도록 URL 로 이름을 구분한다.
    "Tiles-${template.hashCode()}", 0, 19, 256, ".png", arrayOf(template),
) {
    override fun getTileURLString(pMapTileIndex: Long): String = template
        .replace("{z}", MapTileIndex.getZoom(pMapTileIndex).toString())
        .replace("{x}", MapTileIndex.getX(pMapTileIndex).toString())
        .replace("{y}", MapTileIndex.getY(pMapTileIndex).toString())
}

/**
 * osmdroid 전역 설정. OSM 타일 정책을 어기면 타일 대신 "Access blocked" 이미지가 내려오므로
 * 앱을 식별할 수 있는 User-Agent 와 보수적인 다운로드 설정을 맞춘다.
 */
private fun ensureOsmConfigured(context: Context) {
    val app = context.applicationContext
    Configuration.getInstance().apply {
        load(app, app.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        // 받아둔 타일을 오래 재사용해 같은 타일을 다시 받지 않게 한다.
        expirationExtendedDuration = 7L * 24 * 60 * 60 * 1000
        tileDownloadThreads = 2
        tileDownloadMaxQueueSize = 8
        cacheMapTileOvershoot = 0
    }
    applyUserAgent(app)
}

/** MapView 생성 중 osmdroid 가 UA 를 패키지명으로 되돌리는 경우가 있어 타일 요청 직전에 한 번 더 확정한다. */
private fun applyUserAgent(context: Context) {
    val version = runCatching {
        context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0)).versionName
    }.getOrNull().orEmpty().ifBlank { "1.0" }
    Configuration.getInstance().userAgentValue = "ParkSpot/$version (+https://github.com/kwg0424/vibe-parkspot)"
}


@Volatile
private var osmBlockedCache: Boolean? = null

/** OSM 공식 타일 서버가 이 앱을 막고 있는지 타일 한 장으로 확인한다(403/429 등 4xx 면 막힘). 네트워크 오류는 막힘으로 보지 않는다. */
private suspend fun isOsmBlocked(context: Context): Boolean {
    osmBlockedCache?.let { return it }
    applyUserAgent(context.applicationContext)
    val blocked = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL("https://tile.openstreetmap.org/0/0/0.png").openConnection() as HttpURLConnection
            try {
                conn.setRequestProperty("User-Agent", Configuration.getInstance().userAgentValue)
                conn.connectTimeout = 5_000
                conn.readTimeout = 5_000
                conn.responseCode in 400..499
            }
            finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
    // 오류(null)는 캐시하지 않아 다음에 다시 확인한다.
    if (blocked != null) {
        osmBlockedCache = blocked
    }
    return blocked ?: false
}
