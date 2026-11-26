package com.example.parkspot.ui

import androidx.compose.foundation.clickable
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.parkspot.data.DisconnectRecord
import com.example.parkspot.data.ParkSettings
import com.example.parkspot.util.Formatting
import kotlinx.coroutines.delay

/**
 * 첫 화면 — 위에 OSM 지도, 아래에 최근 기록 5개(최신순).
 * 기록 행을 누르면 지도가 그 위치로 이동하고 마커가 선택된다.
 * 별도의 '지도 보기' 버튼은 없다.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    settings: ParkSettings,
    records: List<DisconnectRecord>,
    myLocation: MyLocation?,
    focus: MapFocus?,
    selectedId: Long?,
    permissionsOk: Boolean,
    onSelect: (DisconnectRecord) -> Unit,
    onLocate: () -> Unit,
    onOpenNaver: (DisconnectRecord) -> Unit,
    onShare: (DisconnectRecord) -> Unit,
    onOpenSettings: () -> Unit,
    liveText: String? = null,
) {
    // 상대 시각('5분 전')이 화면을 보는 동안에도 갱신되도록 30초마다 현재 시각을 다시 읽는다.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    // 기록 시각을 눌러 정확한 시각으로 바꿔 둔 행들
    var exactIds by remember { mutableStateOf(setOf<Long>()) }

    // 공유창 등이 뜨며 상태바가 잠시 숨겨져도 화면이 위로 밀리지 않도록, 보이는 여부와 상관없는 고정 인셋을 쓴다.
    val stableInsets = WindowInsets.systemBarsIgnoringVisibility
    Scaffold(
        containerColor = Ink,
        contentWindowInsets = stableInsets,
        topBar = {
            TopAppBar(
                windowInsets = stableInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                title = {
                    Text("ParkSpot", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                },
                actions = { TextButton(onClick = onOpenSettings) { Text("설정") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink, titleContentColor = TextPrimary),
            )
        },
    ) { inner ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(inner)) {
            // 최근 기록이 화면에 다 들어가도록, 기록이 많을수록 지도를 줄인다(최소 160dp, 최대 360dp).
            val listHeight = if (records.isEmpty()) {
                EMPTY_CARD_HEIGHT
            }
            else {
                records.sumOf { estimateRowHeight(it) } + ROW_GAP * (records.size - 1)
            }
            val mapHeight = (maxHeight - LABEL_AND_GAPS - listHeight.dp).coerceIn(160.dp, 360.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RecordMap(
                records = records,
                selectedId = selectedId,
                myLocation = myLocation,
                tileUrl = settings.tileUrl,
                zoom = settings.zoom,
                focus = focus,
                onMarkerClick = onSelect,
                onLocateClick = onLocate,
                liveText = liveText,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(mapHeight),
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ROW_GAP.dp),
            ) {
                if (!permissionsOk) {
                    SectionCard(containerColor = Surface2) {
                        Text("권한이 더 필요합니다", style = MaterialTheme.typography.titleSmall, color = Amber)
                        Text(
                            "위치(항상 허용)·근처 기기·알림 권한이 없으면 화면이 꺼져 있을 때 감지가 제한됩니다. 설정에서 허용해 주세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                }
                if (!settings.hasTarget) {
                    Text(
                        "감시할 대상이 아직 없습니다. 설정에서 블루투스 기기나 Wi-Fi 를 골라 주세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Amber,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }

                Text(
                    "최근 기록",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    modifier = Modifier.padding(start = 4.dp),
                )
                if (records.isEmpty()) {
                    SectionCard {
                        Text("아직 기록이 없습니다", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            "지정한 기기나 Wi-Fi 연결이 끊어지면 그 위치와 시각이 여기에 쌓입니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                }
                records.forEach { record ->
                    RecordRow(
                        record = record,
                        selected = record.id == selectedId,
                        exact = record.id in exactIds,
                        now = now,
                        onClick = { onSelect(record) },
                        onToggleTime = {
                            exactIds = if (record.id in exactIds) exactIds - record.id else exactIds + record.id
                        },
                        onOpenNaver = { onOpenNaver(record) },
                        onShare = { onShare(record) },
                    )
                }
            }
        }
        }
    }
}

/** 목록 레이아웃 계산용 상수(dp). 지도 높이를 기록 수에 맞춰 줄이는 데 쓴다. */
private const val ROW_GAP = 8
private const val EMPTY_CARD_HEIGHT = 96
/** `최근 기록` 제목 + 위아래 간격 */
private val LABEL_AND_GAPS = 60.dp

/** 기록 한 칸의 대략적인 높이 — 제목줄 + (주소) + 좌표줄 + 버튼줄 + 패딩. */
private fun estimateRowHeight(record: DisconnectRecord): Int = when {
    !record.hasPosition -> 66
    record.address.isNullOrBlank() -> 68
    else -> 88
}

/** 기록 행 안에 들어가는 작은 테두리 버튼. */
@Composable
private fun RowButton(label: String, onClick: () -> Unit) {
    // 기본 터치 영역(48dp)이 행 높이를 키우므로 끈다.
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 1.dp).height(24.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            border = BorderStroke(1.dp, Teal),
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
private fun RecordRow(
    record: DisconnectRecord,
    selected: Boolean,
    exact: Boolean,
    now: Long,
    onClick: () -> Unit,
    onToggleTime: () -> Unit,
    onOpenNaver: () -> Unit,
    onShare: () -> Unit,
) {
    SectionCard(selected = selected, onClick = onClick, padding = 10.dp, spacing = 0.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                record.label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 시각을 누르면 정확한 날짜·시간 ↔ 상대 시간을 오간다.
            Text(
                if (exact) Formatting.exactTime(record.disconnectTime) else Formatting.relativeTime(record.disconnectTime, now),
                modifier = Modifier.clickable(onClick = onToggleTime),
                style = MaterialTheme.typography.bodySmall,
                color = TealSoft,
            )
        }

        if (record.hasPosition) {
            record.address?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    // 주소가 길면 글자를 줄여 한 줄에 맞춘다.
                    style = MaterialTheme.typography.bodySmall.let { s ->
                        when {
                            it.length > 40 -> s.copy(fontSize = 10.sp)
                            it.length > 30 -> s.copy(fontSize = 11.sp)
                            else -> s
                        }
                    },
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // 좌표는 왼쪽, 버튼 두 개는 같은 행의 오른쪽 끝.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "위도 ${Formatting.coordinateShort(record.latitude!!)}  경도 ${Formatting.coordinateShort(record.longitude!!)}  고도 " +
                        if (record.altitude == null) "없음" else Formatting.altitude(record.altitude),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RowButton("공유", onShare)
                    RowButton("네이버지도", onOpenNaver)
                }
            }
        }
        else {
            Text("위치 정보 없음", style = MaterialTheme.typography.bodySmall, color = Amber)
        }
    }
}