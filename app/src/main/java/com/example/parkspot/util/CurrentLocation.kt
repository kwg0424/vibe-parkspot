package com.example.parkspot.util

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** 구한 위치와, 그 위치를 실제로 확보한 시각(epoch ms). */
data class Fix(val location: Location, val fixTime: Long)

/**
 * Google Play Services 없이 플랫폼 LocationManager 의 FUSED_PROVIDER 로 위치를 구한다(busnowbar 와 같은 방식).
 * 호출 전에 [Permissions.hasAnyLocation] 로 권한을 확인해야 한다.
 */
object CurrentLocation {

    /** 새 측위를 [timeoutMs] 동안 기다리고, 못 구하면 마지막으로 알려진 위치를 쓴다. 둘 다 없으면 null. */
    @SuppressLint("MissingPermission")
    suspend fun get(context: Context, timeoutMs: Long = 30_000): Fix? {
        if (!Permissions.hasAnyLocation(context)) {
            return null
        }
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        if (!manager.isLocationEnabled) {
            return null
        }

        val fresh = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                // QUALITY_HIGH_ACCURACY 로 요청해야 새 측위를 적극적으로 시도한다.
                val request = LocationRequest.Builder(0)
                    .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                    .setMaxUpdates(1)
                    .build()
                manager.getCurrentLocation(
                    LocationManager.FUSED_PROVIDER,
                    request,
                    signal,
                    ContextCompat.getMainExecutor(context),
                ) { location -> if (continuation.isActive) continuation.resume(location) }
            }
        }
        if (fresh != null) {
            return Fix(fresh, System.currentTimeMillis())
        }

        // 새 측위 실패 — 오래된 값이라도 좌표를 남긴다. 확보 시각은 그 위치가 만들어진 시각으로 기록한다.
        val last = runCatching { manager.getLastKnownLocation(LocationManager.FUSED_PROVIDER) }.getOrNull()
        return last?.let { Fix(it, it.time) }
    }

    /** 화면을 보는 동안 위치를 계속 받는 흐름(약 2초 간격). 수집을 멈추면 갱신도 멈춘다. */
    @SuppressLint("MissingPermission")
    fun updates(context: Context): kotlinx.coroutines.flow.Flow<Location> = kotlinx.coroutines.flow.callbackFlow {
        val manager = context.getSystemService(LocationManager::class.java)
        if (manager == null || !Permissions.hasAnyLocation(context) || !manager.isLocationEnabled) {
            close()
            return@callbackFlow
        }
        val listener = android.location.LocationListener { location -> trySend(location) }
        val request = LocationRequest.Builder(2_000)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .build()
        manager.requestLocationUpdates(
            LocationManager.FUSED_PROVIDER, request, ContextCompat.getMainExecutor(context), listener,
        )
        awaitClose { manager.removeUpdates(listener) }
    }

    /** 좌표 → 주소. 선택 기능이라 실패하거나 느리면 null. */
    suspend fun address(context: Context, latitude: Double, longitude: Double): String? {
        if (!Geocoder.isPresent()) {
            return null
        }
        val geocoder = Geocoder(context, Locale.KOREA)
        return withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine<String?> { continuation ->
                runCatching {
                    geocoder.getFromLocation(latitude, longitude, 1) { addresses ->
                        val line = addresses.firstOrNull()?.getAddressLine(0)
                        if (continuation.isActive) continuation.resume(line)
                    }
                }.onFailure { if (continuation.isActive) continuation.resume(null) }
            }
        }
    }
}
