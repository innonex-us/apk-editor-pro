package com.apkeditor.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.apkeditor.work.RecoveryResults
import com.apkeditor.work.RecoveryScan
import com.apkeditor.work.readRecoveryResults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Composable
internal fun rememberRecoveryWork(scan: RecoveryScan): State<WorkInfo?> {
    val context = LocalContext.current
    val work = remember(context, scan) {
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(scan.workName).map { entries ->
            entries.firstOrNull { !it.state.isFinished } ?: entries.firstOrNull()
        }
    }
    return work.collectAsState(initial = null)
}

@Composable
internal fun rememberRecoveryResults(work: WorkInfo?): State<RecoveryResults> {
    val context = LocalContext.current
    return produceState(RecoveryResults(), work?.id, work?.state, work?.progress?.getInt("revision", 0)) {
        if (work == null || work.state == WorkInfo.State.ENQUEUED || work.state == WorkInfo.State.BLOCKED) {
            value = RecoveryResults()
        } else {
            value = withContext(Dispatchers.IO) { readRecoveryResults(context, work.id) }
        }
    }
}

internal fun WorkInfo?.recoveryStatus(ready: ScanStatus, count: Int): ScanStatus = when (this?.state) {
    null -> ready
    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> ScanStatus("Scan queued")
    WorkInfo.State.RUNNING -> {
        val percent = progress.getInt("percent", -1)
        val details = listOfNotNull(progress.getString("detail")?.takeIf { it.isNotBlank() }, "$count found")
        ScanStatus(progress.getString("stage") ?: "Scanning storage", details.joinToString(" · "),
            percent.takeIf { it in 0..100 }?.div(100f))
    }
    WorkInfo.State.SUCCEEDED -> ScanStatus("Scan complete", outputData.getString("message").orEmpty())
    WorkInfo.State.CANCELLED -> ScanStatus("Scan stopped", if (count > 0) "$count results kept" else "")
    WorkInfo.State.FAILED -> ScanStatus("Scan failed", outputData.getString("message") ?: "Could not read storage.")
}
