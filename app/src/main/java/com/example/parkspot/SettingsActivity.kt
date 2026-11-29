package com.example.parkspot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.example.parkspot.data.HistoryDb
import com.example.parkspot.data.ParkSettings
import com.example.parkspot.data.SettingsStore
import com.example.parkspot.ui.ParkSpotTheme
import com.example.parkspot.ui.SettingsScreen
import com.example.parkspot.work.ConnState
import com.example.parkspot.work.Monitor

/**
 * 설정 화면. 첫 화면에서 별도 Activity 로 열어, 열고 닫는 전환 애니메이션과 예측형 뒤로가기를
 * 직접 구현하지 않고 안드로이드 시스템에 맡긴다(매니페스트의 enableOnBackInvokedCallback=true).
 * `완료` 를 눌러야 저장되고, 뒤로가기·닫기는 저장하지 않고 닫는다.
 */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ParkSpotTheme { SettingsRoot(onClose = { finish() }) }
        }
    }
}

const val EXTRA_RECORD_ID = "record_id"

@Composable
private fun SettingsRoot(onClose: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    val initial = remember { store.load() }

    val records = remember { HistoryDb.get(context).latest() }
    val activity = context as? android.app.Activity

    SettingsScreen(
        initial = initial,
        records = records,
        onPickRecord = { record ->
            activity?.setResult(
                android.app.Activity.RESULT_OK,
                android.content.Intent().putExtra(EXTRA_RECORD_ID, record.id),
            )
            onClose()
        },
        onSave = { updated: ParkSettings ->
            val ok = store.save(updated)
            if (ok) {
                // 감시 대상이 바뀌었을 수 있으니 이전 연결 상태를 버리고 서비스를 새 설정에 맞춘다.
                ConnState.reset(context)
                Monitor.sync(context)
            }
            ok
        },
        onClose = onClose,
    )
}
