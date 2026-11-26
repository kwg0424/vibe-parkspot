package com.example.parkspot.work

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import com.example.parkspot.data.HistoryDb
import com.example.parkspot.data.RecordType
import com.example.parkspot.util.CurrentLocation

/** 연결 해제(또는 수동 저장) 이벤트 하나. 서비스로 넘길 때 Intent extra 로 옮긴다. */
data class RecordEvent(
    val type: RecordType,
    val deviceName: String?,
    val wifiSsid: String?,
    val time: Long,
) {
    fun toIntent(context: Context): Intent = Intent(context, RecordService::class.java)
        .putExtra(EXTRA_TYPE, type.name)
        .putExtra(EXTRA_NAME, deviceName)
        .putExtra(EXTRA_SSID, wifiSsid)
        .putExtra(EXTRA_TIME, time)

    companion object {
        private const val EXTRA_TYPE = "type"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_SSID = "ssid"
        private const val EXTRA_TIME = "time"

        fun from(intent: Intent?): RecordEvent? {
            val extras: Bundle = intent?.extras ?: return null
            val type = runCatching { RecordType.valueOf(extras.getString(EXTRA_TYPE).orEmpty()) }.getOrNull() ?: return null
            return RecordEvent(
                type = type,
                deviceName = extras.getString(EXTRA_NAME),
                wifiSsid = extras.getString(EXTRA_SSID),
                time = extras.getLong(EXTRA_TIME, System.currentTimeMillis()),
            )
        }
    }
}

/** 이벤트를 저장하고 위치를 채우는 공통 처리. */
object Recorder {

    /**
     * 이벤트를 먼저 저장한 뒤 위치를 구해 채운다. 위치를 못 구해도 이벤트는 남는다.
     * 연결 해제 시각([RecordEvent.time])과 위치 확보 시각은 따로 저장한다.
     */
    suspend fun record(
        context: Context,
        event: RecordEvent,
        withLocation: Boolean = true,
        locationTimeoutMs: Long = 30_000,
    ) {
        val app = context.applicationContext
        val db = HistoryDb.get(app)
        val id = db.insert(event.type, event.deviceName, event.wifiSsid, event.time)
        if (!withLocation) {
            return
        }

        val fix = CurrentLocation.get(app, locationTimeoutMs) ?: return
        val loc = fix.location
        db.updateLocation(
            id = id,
            fixTime = fix.fixTime,
            latitude = loc.latitude,
            longitude = loc.longitude,
            altitude = if (loc.hasAltitude()) loc.altitude else null,
        )
        // 주소 변환은 선택 기능 — 좌표는 이미 저장됐으니 실패해도 무시한다.
        CurrentLocation.address(app, loc.latitude, loc.longitude)?.let { db.updateAddress(id, it) }
    }
}

/**
 * 시스템이 보낸 블루투스 ACL 연결/해제를 모든 기기에 대해 기록해 둔다.
 * 설정 화면에서 "지금 연결된 기기" 를 프로파일(오디오·키보드 등)에 상관없이 보여주는 데 쓴다.
 */
object AclTracker {
    private const val PREFS = "acl_state"
    private const val KEY = "connected"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun set(context: Context, address: String, connected: Boolean) {
        val p = prefs(context)
        val current = p.getStringSet(KEY, emptySet()).orEmpty().toMutableSet()
        if (if (connected) current.add(address.uppercase()) else current.remove(address.uppercase())) {
            p.edit().putStringSet(KEY, current).apply()
        }
    }

    fun connected(context: Context): Set<String> =
        prefs(context).getStringSet(KEY, emptySet()).orEmpty().toSet()

    /** 부팅 후에는 연결이 모두 끊겨 있으므로 비운다. */
    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}

/**
 * 연결 상태 추적 — 같은 연결 해제가 여러 번 전달돼도 한 번만 기록하기 위한 장치.
 * 연결 해제를 기록하면 "해제됨" 으로 두고, 재연결이 확인돼야 다음 해제를 새 이벤트로 본다.
 * 아직 한 번도 못 본 대상은 연결돼 있던 것으로 간주한다.
 */
object ConnState {
    private const val PREFS = "conn_state"
    private const val KEY_LAST_MANUAL = "last_manual"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun onConnected(context: Context, key: String) {
        prefs(context).edit().putBoolean(key, true).apply()
    }

    /** 이 해제를 기록해야 하면 true 를 주고 상태를 "해제됨" 으로 바꾼다. 이미 해제 상태면 false. */
    @Synchronized
    fun shouldRecordDisconnect(context: Context, key: String): Boolean {
        val p = prefs(context)
        if (!p.getBoolean(key, true)) {
            return false
        }
        p.edit().putBoolean(key, false).commit()
        return true
    }

    /** 감시 설정이 바뀌었을 때 이전 상태를 버린다. */
    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /** 수동 저장 호출 간격 제한 — 루틴이 짧은 시간에 반복 호출해도 한 번만 기록한다. */
    @Synchronized
    fun allowManual(context: Context, minIntervalMs: Long = 5_000): Boolean {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        if (now - p.getLong(KEY_LAST_MANUAL, 0) < minIntervalMs) {
            return false
        }
        p.edit().putLong(KEY_LAST_MANUAL, now).commit()
        return true
    }
}
