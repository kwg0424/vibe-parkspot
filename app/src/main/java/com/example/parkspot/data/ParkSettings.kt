package com.example.parkspot.data

import android.content.Context

enum class DetectionType { BLUETOOTH, WIFI }

/** 기록의 출처. 블루투스/Wi-Fi 연결 해제, 또는 루틴·바로가기로 수동 저장한 위치. */
enum class RecordType { BLUETOOTH, WIFI, MANUAL }

/** OSM 공식 타일 서버(계획서 기본 URL). 앱 배포 수준 트래픽은 정책상 403 으로 막힐 수 있다. */
const val OSM_TILE_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"

/** CARTO Voyager — OSM 데이터를 쓰는 별도 CDN. busnowbar 와 같은 키를 쓴다. */
const val CARTO_TILE_URL = "https://a.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}.png"

/** 기본 확대 수준. 20 을 쓰고 싶지만 OSM/CARTO 타일이 19 까지만 있어 19 로 고정한다. */
const val DEFAULT_ZOOM = 19
const val MIN_ZOOM = 3
const val MAX_ZOOM = 19
const val MAX_HISTORY = 10

/** 처음 설치했을 때 쓰는 타일 URL. CARTO 키가 있어야 쓸 수 있어서 키가 없으면 OSM 으로 둔다. */
fun defaultTileUrl(): String = OSM_TILE_URL

data class ParkSettings(
    val detectionType: DetectionType = DetectionType.BLUETOOTH,
    val bluetoothAddress: String = "",
    val bluetoothName: String = "",
    val wifiSsid: String = "",
    val tileUrl: String = defaultTileUrl(),
    val zoom: Int = DEFAULT_ZOOM,
    /** 루틴 등 다른 앱이 보내는 위치 저장 요청을 받을지. 기본은 꺼짐(무단 호출 방지). */
    val externalEnabled: Boolean = false,
    /** 연결 해제 시 위치를 자동으로 저장할지. 기본은 켜짐. */
    val autoSaveEnabled: Boolean = true,
) {
    /** 선택한 방식의 감시 대상이 정해졌는지. */
    val hasTarget: Boolean
        get() = when (detectionType) {
            DetectionType.BLUETOOTH -> bluetoothAddress.isNotBlank()
            DetectionType.WIFI -> wifiSsid.isNotBlank()
        }
}

/** 설정 저장소. 설정 화면에서 `완료` 를 눌렀을 때만 [save] 로 쓴다. */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): ParkSettings {
        val defaults = ParkSettings()
        return ParkSettings(
            detectionType = runCatching { DetectionType.valueOf(prefs.getString(KEY_TYPE, null).orEmpty()) }
                .getOrDefault(DetectionType.BLUETOOTH),
            bluetoothAddress = prefs.getString(KEY_BT_ADDRESS, "").orEmpty(),
            bluetoothName = prefs.getString(KEY_BT_NAME, "").orEmpty(),
            wifiSsid = prefs.getString(KEY_WIFI_SSID, "").orEmpty(),
            // 타일 서버는 OSM 고정(이전 버전에서 저장된 값은 무시한다).
            tileUrl = defaults.tileUrl,
            // 확대 수준은 고정(이전 버전에서 저장된 값은 무시한다).
            zoom = DEFAULT_ZOOM,
            externalEnabled = prefs.getBoolean(KEY_EXTERNAL, false),
            autoSaveEnabled = prefs.getBoolean(KEY_AUTO_SAVE, true),
        )
    }

    /** 디스크까지 쓴 결과. false 면 저장 실패다. */
    fun save(settings: ParkSettings): Boolean = prefs.edit()
        .putString(KEY_TYPE, settings.detectionType.name)
        .putString(KEY_BT_ADDRESS, settings.bluetoothAddress)
        .putString(KEY_BT_NAME, settings.bluetoothName)
        .putString(KEY_WIFI_SSID, settings.wifiSsid)
        .putString(KEY_TILE_URL, settings.tileUrl.trim())
        .putInt(KEY_ZOOM, settings.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM))
        .putBoolean(KEY_EXTERNAL, settings.externalEnabled)
        .putBoolean(KEY_AUTO_SAVE, settings.autoSaveEnabled)
        .commit()

    companion object {
        private const val PREFS = "park_settings"
        private const val KEY_TYPE = "detection_type"
        private const val KEY_BT_ADDRESS = "selected_bluetooth_id"
        private const val KEY_BT_NAME = "selected_bluetooth_name"
        private const val KEY_WIFI_SSID = "selected_wifi_ssid"
        private const val KEY_TILE_URL = "osm_tile_url"
        private const val KEY_ZOOM = "default_zoom"
        private const val KEY_EXTERNAL = "external_enabled"
        private const val KEY_AUTO_SAVE = "auto_save_enabled"
    }
}
