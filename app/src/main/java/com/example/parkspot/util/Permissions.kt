package com.example.parkspot.util

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat

object Permissions {

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** 정확한 위치. Wi-Fi SSID 확인과 고도 취득에도 필요하다. */
    fun hasFineLocation(context: Context) = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasAnyLocation(context: Context) =
        hasFineLocation(context) || granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)

    /** 앱이 꺼져 있을 때도 위치를 구하려면 "항상 허용" 이 필요하다. */
    fun hasBackgroundLocation(context: Context) = granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun hasBluetoothConnect(context: Context) = granted(context, Manifest.permission.BLUETOOTH_CONNECT)

    fun hasBluetoothScan(context: Context) = granted(context, Manifest.permission.BLUETOOTH_SCAN)

    fun hasNotification(context: Context) = granted(context, Manifest.permission.POST_NOTIFICATIONS)

    /** 한 번에 요청할 수 있는 런타임 권한. 백그라운드 위치는 이것들이 허용된 뒤 따로 요청해야 한다. */
    fun basicPermissions(): Array<String> = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.POST_NOTIFICATIONS,
    )

    fun locationPermissions(): Array<String> = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    /** 모든 권한이 갖춰져 감지가 제한 없이 동작하는지. */
    fun allGranted(context: Context) =
        hasFineLocation(context) && hasBackgroundLocation(context) &&
            hasBluetoothConnect(context) && hasNotification(context)

    fun appSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
}
