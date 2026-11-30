package com.example.parkspot.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow

/** `disconnect_history` 한 행. 위치를 못 구한 값은 null. */
data class DisconnectRecord(
    val id: Long,
    val type: RecordType,
    val deviceName: String?,
    val wifiSsid: String?,
    /** 연결 해제 이벤트가 일어난 시각(epoch ms) */
    val disconnectTime: Long,
    /** 실제로 위치를 확보한 시각(epoch ms). 못 구했으면 null */
    val locationFixTime: Long?,
    val latitude: Double?,
    val longitude: Double?,
    val altitude: Double?,
    val address: String?,
) {
    /** 위도·경도가 둘 다 있어야 위치를 알 수 있다. 고도만 없는 건 위치 있음으로 본다. */
    val hasPosition: Boolean
        get() = latitude != null && longitude != null

    /** 목록에 보여줄 대상 이름 */
    val label: String
        get() = when (type) {
            RecordType.BLUETOOTH -> deviceName?.takeIf { it.isNotBlank() } ?: "블루투스 기기"
            RecordType.WIFI -> wifiSsid?.takeIf { it.isNotBlank() } ?: "Wi-Fi"
            RecordType.AUTO -> deviceName?.takeIf { it.isNotBlank() } ?: "안드로이드 오토"
            RecordType.MANUAL -> "수동 저장"
        }
}

/**
 * 연결 해제 기록 저장소(SQLite). 최신 [MAX_HISTORY]개만 남긴다.
 *
 * 위치는 구하는 데 시간이 걸리므로 이벤트를 먼저 [insert] 하고, 위치를 구하면 [updateLocation] 으로 채운다.
 * 이렇게 해야 위치를 못 구하거나 프로세스가 죽어도 연결 해제 기록 자체는 남는다.
 */
class HistoryDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "park_history.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE disconnect_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                connection_type TEXT NOT NULL,
                device_name TEXT,
                wifi_ssid TEXT,
                disconnect_time INTEGER NOT NULL,
                location_fix_time INTEGER,
                latitude REAL,
                longitude REAL,
                altitude REAL,
                address TEXT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_history_time ON disconnect_history(disconnect_time DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** 새 이벤트를 넣고 10개를 넘으면 오래된 것부터 지운다. 새 행의 id 를 돌려준다. */
    fun insert(type: RecordType, deviceName: String?, wifiSsid: String?, disconnectTime: Long): Long {
        val db = writableDatabase
        var id = -1L
        db.beginTransaction()
        try {
            id = db.insertOrThrow(
                TABLE,
                null,
                ContentValues().apply {
                    put("connection_type", type.name)
                    put("device_name", deviceName)
                    put("wifi_ssid", wifiSsid)
                    put("disconnect_time", disconnectTime)
                },
            )
            db.execSQL(
                "DELETE FROM $TABLE WHERE id NOT IN " +
                    "(SELECT id FROM $TABLE ORDER BY disconnect_time DESC, id DESC LIMIT $MAX_HISTORY)",
            )
            db.setTransactionSuccessful()
        }
        finally {
            db.endTransaction()
        }
        notifyChanged()
        return id
    }

    /** 위치를 구한 뒤 좌표·고도·확보 시각을 채운다. 못 구한 값(null)은 그대로 둔다. */
    fun updateLocation(id: Long, fixTime: Long, latitude: Double?, longitude: Double?, altitude: Double?) {
        writableDatabase.update(
            TABLE,
            ContentValues().apply {
                put("location_fix_time", fixTime)
                put("latitude", latitude)
                put("longitude", longitude)
                put("altitude", altitude)
            },
            "id = ?",
            arrayOf(id.toString()),
        )
        notifyChanged()
    }

    fun updateAddress(id: Long, address: String) {
        writableDatabase.update(TABLE, ContentValues().apply { put("address", address) }, "id = ?", arrayOf(id.toString()))
        notifyChanged()
    }

    /** 최신순 최대 10개 */
    fun latest(): List<DisconnectRecord> {
        val list = mutableListOf<DisconnectRecord>()
        readableDatabase.query(
            TABLE, null, null, null, null, null, "disconnect_time DESC, id DESC", MAX_HISTORY.toString(),
        ).use { c ->
            while (c.moveToNext()) {
                list += c.toRecord()
            }
        }
        return list
    }

    private fun Cursor.toRecord() = DisconnectRecord(
        id = getLong(getColumnIndexOrThrow("id")),
        type = runCatching { RecordType.valueOf(getString(getColumnIndexOrThrow("connection_type"))) }
            .getOrDefault(RecordType.MANUAL),
        deviceName = stringOrNull("device_name"),
        wifiSsid = stringOrNull("wifi_ssid"),
        disconnectTime = getLong(getColumnIndexOrThrow("disconnect_time")),
        locationFixTime = longOrNull("location_fix_time"),
        latitude = doubleOrNull("latitude"),
        longitude = doubleOrNull("longitude"),
        altitude = doubleOrNull("altitude"),
        address = stringOrNull("address"),
    )

    private fun Cursor.stringOrNull(name: String): String? =
        getColumnIndexOrThrow(name).let { if (isNull(it)) null else getString(it) }

    private fun Cursor.longOrNull(name: String): Long? =
        getColumnIndexOrThrow(name).let { if (isNull(it)) null else getLong(it) }

    private fun Cursor.doubleOrNull(name: String): Double? =
        getColumnIndexOrThrow(name).let { if (isNull(it)) null else getDouble(it) }

    companion object {
        private const val TABLE = "disconnect_history"

        @Volatile
        private var instance: HistoryDb? = null

        fun get(context: Context): HistoryDb =
            instance ?: synchronized(this) {
                instance ?: HistoryDb(context).also { instance = it }
            }

        /** 기록이 바뀔 때마다 올라가는 값. 화면이 이걸 보고 목록을 다시 읽는다(서비스와 화면은 같은 프로세스). */
        val changes = MutableStateFlow(0)

        private fun notifyChanged() {
            changes.value = changes.value + 1
        }
    }
}
