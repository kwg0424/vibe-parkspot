package com.example.parkspot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.parkspot.data.HistoryDb
import com.example.parkspot.data.ParkSettings
import com.example.parkspot.data.SettingsStore
import com.example.parkspot.ui.ParkSpotTheme
import com.example.parkspot.ui.SettingsScreen
import com.example.parkspot.work.CompanionLink
import com.example.parkspot.work.ConnState
import com.example.parkspot.work.Monitor

/**
 * 설정 화면. 첫 화면에서 별도 Activity 로 열어, 열고 닫는 전환 애니메이션과 예측형 뒤로가기를
 * 직접 구현하지 않고 안드로이드 시스템에 맡긴다(매니페스트의 enableOnBackInvokedCallback=true).
 * 바꾸는 즉시 저장된다.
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

    // 연동 상태가 바뀌면 화면을 다시 그리기 위한 신호.
    var linkTick by remember { mutableIntStateOf(0) }
    // 시스템 연동 승인 화면의 결과. 어떤 결과든 연동 상태를 다시 읽고 감시를 맞춘다.
    val approve = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        linkTick++
        Monitor.sync(context)
    }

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
        isLinked = { address ->
            @Suppress("UNUSED_VARIABLE") val observe = linkTick // 연동 상태가 바뀌면 다시 읽는다
            CompanionLink.isLinked(context, address)
        },
        onLink = { address ->
            CompanionLink.associate(
                context,
                address,
                onPending = { approve.launch(IntentSenderRequest.Builder(it).build()) },
                onResult = { linkTick++ },
            )
        },
        onClose = onClose,
    )
}
