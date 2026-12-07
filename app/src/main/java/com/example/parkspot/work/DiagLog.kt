package com.example.parkspot.work

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 진단 기록. 기기를 컴퓨터에 연결하지 못해도 "블루투스 알림이 앱에 도착했는지, 도착했다면 어느 단계에서
 * 기록이 막혔는지"를 앱 안(설정 → 진단 기록)에서 볼 수 있게 최근 [MAX] 줄만 남긴다.
 * 기기 주소는 뒤 5글자만 적는다. 앱 전용 저장소에만 있고 밖으로 보내지 않는다.
 */
object DiagLog {
    private const val PREFS = "diag_log"
    private const val KEY = "lines"
    private const val MAX = 60

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun add(context: Context, message: String) {
        runCatching {
            val p = prefs(context)
            val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA).format(Date())
            val lines = p.getString(KEY, "").orEmpty().split("\n").filter { it.isNotBlank() } + "$time  $message"
            p.edit().putString(KEY, lines.takeLast(MAX).joinToString("\n")).commit()
        }
    }

    /** 최신이 맨 위. */
    fun all(context: Context): List<String> =
        prefs(context).getString(KEY, "").orEmpty().split("\n").filter { it.isNotBlank() }.reversed()

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).commit()
    }

    /** 주소는 뒤 5글자만(예: ..:EE:FF). */
    fun mask(address: String?): String = if (address.isNullOrBlank()) "?" else "..:" + address.takeLast(5)
}
