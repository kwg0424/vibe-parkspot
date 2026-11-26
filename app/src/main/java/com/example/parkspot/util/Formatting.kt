package com.example.parkspot.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.parkspot.data.DisconnectRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatting {

    /** 정확한 시각. 기록 시각을 눌렀을 때 보여준다. */
    fun exactTime(epochMs: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(Date(epochMs))

    /** 기본 표시용 상대 시각 — 방금 전 / 5분 전 / 2시간 15분 전 / 3일 4시간 전. */
    fun relativeTime(epochMs: Long, now: Long = System.currentTimeMillis()): String {
        val minutes = ((now - epochMs).coerceAtLeast(0) / 60_000)
        return when {
            minutes < 1 -> "방금 전"
            minutes < 60 -> "${minutes}분 전"
            minutes < 24 * 60 -> {
                val h = minutes / 60
                val m = minutes % 60
                if (m == 0L) "${h}시간 전" else "${h}시간 ${m}분 전"
            }
            else -> {
                val d = minutes / (24 * 60)
                val h = (minutes % (24 * 60)) / 60
                if (h == 0L) "${d}일 전" else "${d}일 ${h}시간 전"
            }
        }
    }

    fun coordinate(value: Double): String = "%.6f".format(Locale.US, value)

    /** 목록용 — 소수점 5자리까지만 보이고 나머지는 버린다(37.51678). */
    fun coordinateShort(value: Double): String =
        java.math.BigDecimal(value).setScale(5, java.math.RoundingMode.DOWN).toPlainString()

    fun altitude(value: Double?): String =
        if (value == null) "고도 정보 없음" else "%.1fm".format(Locale.US, value)

    /**
     * 공유·웹으로 여는 네이버 지도 주소. PC 는 `map.naver.com/p/?c=…` 로, 모바일은 `m.map.naver.com/map?lat=…&lng=…` 로
     * 좌표가 그대로 넘어가는 형식이다. (예전의 `/p/search/위도,경도` 는 모바일에서 좌표를 글자로 검색해 실패한다.)
     */
    fun naverMapUrl(record: DisconnectRecord): String? {
        val lat = record.latitude ?: return null
        val lng = record.longitude ?: return null
        return "https://map.naver.com/?lat=${coordinate(lat)}&lng=${coordinate(lng)}&zoom=17"
    }

    /** 네이버 지도 앱을 직접 열어 그 좌표에 핀을 찍는 공식 URL 스킴(`nmap://place`). */
    private fun naverAppUrl(context: Context, record: DisconnectRecord): String? {
        val lat = record.latitude ?: return null
        val lng = record.longitude ?: return null
        val name = Uri.encode(record.label)
        return "nmap://place?lat=${coordinate(lat)}&lng=${coordinate(lng)}&name=$name&appname=${context.packageName}"
    }

    /** 네이버 지도 앱이 있으면 앱으로, 없으면 웹 주소로 연다. 둘 다 안 되면 false. */
    fun openNaverMap(context: Context, record: DisconnectRecord): Boolean {
        naverAppUrl(context, record)?.let { appUrl ->
            val opened = runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(appUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (opened) {
                return true
            }
        }
        val webUrl = naverMapUrl(record) ?: return false
        return openInBrowser(context, webUrl)
    }

    /** 브라우저로 연다. 열 앱이 없으면 false. */
    fun openInBrowser(context: Context, url: String): Boolean = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess}
