package com.apkeditor.ui.screens

import android.Manifest
import android.provider.CallLog
import android.provider.Telephony
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.apkeditor.core.Access
import com.apkeditor.core.graph
import com.apkeditor.recovery.CallRow
import com.apkeditor.recovery.SmsRow
import com.apkeditor.recovery.TelephonyBackup
import com.apkeditor.ui.Choice
import com.apkeditor.ui.OnResume
import com.apkeditor.ui.Panel
import com.apkeditor.ui.PrimaryButton
import com.apkeditor.ui.QuietButton
import com.apkeditor.ui.QuietRow
import com.apkeditor.ui.ScreenHeader
import com.apkeditor.ui.SectionLabel
import com.apkeditor.ui.ToggleRow
import com.apkeditor.ui.pageGutter
import com.apkeditor.ui.theme.Space
import com.apkeditor.work.TelephonyBackupWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LogPreview(val title: String, val detail: String, val body: String = "")

@Composable
fun CallsBody(
    status: ScanStatus,
    scanning: Boolean,
    busy: Boolean,
    missingReadAccess: Boolean,
    canScan: Boolean,
    calls: List<LogPreview>,
    messages: List<LogPreview>,
    fragments: List<LogPreview>,
    daily: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onPreview: (LogPreview) -> Unit,
    onExport: () -> Unit,
    onRestoreCalls: () -> Unit,
    onRestoreSms: () -> Unit,
    onPermissions: () -> Unit,
    onCarve: () -> Unit,
    onDaily: (Boolean) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val gutter = pageGutter()
    var tab by remember { mutableStateOf("Calls") }
    var backupExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(fragments) {
        if (fragments.isNotEmpty()) tab = "Fragments"
    }
    val currentTab = if (tab == "Fragments" && fragments.isEmpty()) "Calls" else tab
    val rows = when (currentTab) {
        "Messages" -> messages
        "Fragments" -> fragments
        else -> calls
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Calls and messages", "Scan, preview, and back up records", onBack = onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = gutter, end = gutter, top = Space.x3, bottom = Space.x8),
            verticalArrangement = Arrangement.spacedBy(Space.x2),
        ) {
            item {
                ScanPanel(status, scanning || busy) {
                    if (missingReadAccess && !scanning && !busy) {
                        QuietButton("Grant read access", onClick = onPermissions)
                    }
                    if (scanning) QuietButton("Stop scan", onClick = onStop)
                    else if (!busy && canScan) PrimaryButton("Start scan", onClick = onStart)
                }
            }
            item {
                Panel {
                    QuietRow("Backup and recovery",
                        trailing = if (backupExpanded) "Hide" else "Show",
                        onClick = { backupExpanded = !backupExpanded })
                    if (backupExpanded && !scanning && !busy) {
                        if (calls.isNotEmpty() || messages.isNotEmpty()) QuietRow("Export backup", onClick = onExport)
                        QuietRow("Restore calls", onClick = onRestoreCalls)
                        QuietRow("Restore messages", onClick = onRestoreSms)
                        if (canScan || daily) ToggleRow("Daily backup", daily, onDaily)
                        QuietRow("Scan database fragments", "Uses Shizuku or root to look for leftover text", onClick = {
                            backupExpanded = false
                            onCarve()
                        })
                    }
                }
            }
            if (calls.isNotEmpty() || messages.isNotEmpty() || fragments.isNotEmpty()) {
                item {
                    SectionLabel("Results")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                        Choice("Calls", currentTab == "Calls") { tab = "Calls" }
                        Choice("Messages", currentTab == "Messages") { tab = "Messages" }
                        if (fragments.isNotEmpty()) {
                            Choice("Fragments", currentTab == "Fragments") { tab = "Fragments" }
                        }
                    }
                }
                if (rows.isEmpty()) {
                    item { Text("No ${currentTab.lowercase()} in these results.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(rows) { row ->
                    Panel {
                        QuietRow(row.title, row.detail, onClick = { onPreview(row) })
                    }
                }
            }

        }
    }
}

@Composable
fun CallsTool(onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val progress = remember { MutableStateFlow(ScanStatus("Ready to scan", "Scan the latest calls and text messages available on this device.")) }
    val status by progress.collectAsState()
    var callRows by remember { mutableStateOf(emptyList<CallRow>()) }
    var smsRows by remember { mutableStateOf(emptyList<SmsRow>()) }
    var fragments by remember { mutableStateOf(emptyList<LogPreview>()) }
    var selected by remember { mutableStateOf<LogPreview?>(null) }
    var readCalls by remember { mutableStateOf(TelephonyBackup.canReadCalls(context)) }
    var readSms by remember { mutableStateOf(TelephonyBackup.canReadSms(context)) }
    var scan by remember { mutableStateOf<Job?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val dailyFlow = remember(context) { TelephonyBackupWorker.scheduled(context) }
    val daily by dailyFlow.collectAsState(initial = false)

    fun refreshAccess() {
        readCalls = TelephonyBackup.canReadCalls(context)
        readSms = TelephonyBackup.canReadSms(context)
        if (!readCalls) callRows = emptyList()
        if (!readSms) smsRows = emptyList()
    }
    fun runAction(title: String, action: suspend () -> ScanStatus) {
        if (scanning || busy) return
        busy = true
        progress.value = ScanStatus(title)
        scope.launch {
            try {
                progress.value = action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                progress.value = ScanStatus("Action failed", failure.message ?: "Please try again.")
            } finally {
                busy = false
            }
        }
    }
    fun restoreCalls() = runAction("Restoring calls") {
        val detail = withContext(Dispatchers.IO) {
            val file = TelephonyBackup.latestBackup(context) ?: return@withContext "Create a backup before restoring."
            "Restored ${TelephonyBackup.restoreCalls(context, file)} calls. Scan again to refresh the results."
        }
        ScanStatus("Call restore", detail)
    }

    val readPermissions = remember { arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_SMS) }
    val askRead = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshAccess() }
    val askWrite = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) restoreCalls()
        else progress.value = ScanStatus("Call log write access needed", "Android requires this access to restore calls.")
    }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    OnResume { refreshAccess() }

    val calls = remember(callRows, context) {
        callRows.map { row ->
            val direction = when (row.type) {
                CallLog.Calls.INCOMING_TYPE -> "Incoming"
                CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
                CallLog.Calls.MISSED_TYPE -> "Missed"
                CallLog.Calls.REJECTED_TYPE -> "Rejected"
                CallLog.Calls.BLOCKED_TYPE -> "Blocked"
                else -> "Call"
            }
            val number = row.number.ifBlank { "Unknown number" }
            LogPreview(
                row.name.ifBlank { number },
                "$direction  ·  ${recordDate(context, row.date)}",
                "$number\nDuration ${android.text.format.DateUtils.formatElapsedTime(row.duration)}",
            )
        }
    }
    val messages = remember(smsRows, context) {
        smsRows.map { row ->
            val direction = when (row.type) {
                Telephony.Sms.MESSAGE_TYPE_INBOX -> "Received"
                Telephony.Sms.MESSAGE_TYPE_SENT -> "Sent"
                Telephony.Sms.MESSAGE_TYPE_DRAFT -> "Draft"
                else -> "SMS"
            }
            LogPreview(row.address.ifBlank { "Unknown sender" }, "$direction  ·  ${recordDate(context, row.date)}", row.body)
        }
    }

    CallsBody(status, scanning, busy, !readCalls || !readSms, readCalls || readSms, calls, messages, fragments, daily,
        onStart = start@{
            if (scanning || busy) return@start
            refreshAccess()
            val scanCalls = readCalls
            val scanSms = readSms
            if (!scanCalls && !scanSms) return@start
            scanning = true
            progress.value = ScanStatus("Starting scan")
            scan = scope.launch {
                try {
                    val issues = mutableListOf<String>()
                    val (foundCalls, foundSms) = withContext(Dispatchers.IO) {
                        fun <T> read(label: String, query: ((Int, Int) -> Unit) -> List<T>): List<T> {
                            progress.value = ScanStatus("Reading $label")
                            return try {
                                query { done, total ->
                                    ensureActive()
                                    if (total > 0 && (done % 10 == 0 || done == total)) {
                                        progress.value = ScanStatus("Reading $label", "$done of $total records",
                                            (done.toFloat() / total).coerceIn(0f, 1f))
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                issues += "Could not read $label."
                                emptyList()
                            }
                        }
                        val scannedCalls = if (scanCalls) read("call log") { TelephonyBackup.readCalls(context, it) } else emptyList()
                        val scannedSms = if (scanSms) read("SMS") { TelephonyBackup.readSms(context, it) } else emptyList()
                        scannedCalls to scannedSms
                    }
                    callRows = foundCalls
                    smsRows = foundSms
                    val title = when {
                        issues.size == listOf(scanCalls, scanSms).count { it } -> "Scan failed"
                        issues.isNotEmpty() || !scanCalls || !scanSms -> "Scan complete with limited results"
                        else -> "Scan complete"
                    }
                    val detail = when {
                        issues.isNotEmpty() -> "Found ${callRows.size} calls and ${smsRows.size} messages. " + issues.joinToString(" ")
                        !scanCalls -> "Found ${smsRows.size} messages. Call log access is off."
                        !scanSms -> "Found ${callRows.size} calls. SMS access is off."
                        else -> "Found ${callRows.size} calls and ${smsRows.size} messages."
                    }
                    progress.value = ScanStatus(title, detail)
                } catch (cancelled: CancellationException) {
                    progress.value = ScanStatus("Scan stopped")
                    throw cancelled
                } finally {
                    scanning = false
                }
            }
        },
        onStop = { scan?.cancel() },
        onPreview = { selected = it },
        onExport = {
            val scannedCalls = callRows
            val scannedSms = smsRows
            runAction("Saving backup") {
                val file = withContext(Dispatchers.IO) { TelephonyBackup.export(context, scannedCalls, scannedSms) }
                ScanStatus("Backup saved", file.name)
            }
        },
        onRestoreCalls = {
            if (TelephonyBackup.canWriteCalls(context)) restoreCalls()
            else askWrite.launch(Manifest.permission.WRITE_CALL_LOG)
        },
        onRestoreSms = {
            runAction("Restoring messages") {
                val detail = withContext(Dispatchers.IO) {
                    val file = TelephonyBackup.latestBackup(context) ?: return@withContext "Create a backup before restoring."
                    TelephonyBackup.restoreSms(context, file)
                }
                ScanStatus("Message restore", detail)
            }
        },
        onPermissions = {
            val missing = Access.missing(context, readPermissions)
            if (missing.isNotEmpty()) askRead.launch(missing)
        },
        onCarve = {
            val elevation = context.graph().elevation
            if (!elevation.shizukuGranted() && !elevation.rootCached()) {
                progress.value = ScanStatus("Elevated access needed", "Grant Shizuku or root in Settings to scan database fragments.")
            } else {
                runAction("Scanning database fragments") {
                    val result = withContext(Dispatchers.IO) { TelephonyBackup.carve(context, elevation) }
                    fragments = result.map { LogPreview("Text fragment", it.source, it.text) }
                    ScanStatus("Fragment scan complete", if (fragments.isEmpty()) "No readable text fragments found." else "${fragments.size} text fragments found. Some may be incomplete or unrelated to deleted records.")
                }
            }
        },
        onDaily = { enabled ->
            if (enabled) {
                val missing = Access.missing(context, Access.notificationPermissions())
                if (missing.isNotEmpty()) notify.launch(missing)
            }
            TelephonyBackupWorker.schedule(context, enabled)
        },
        onBack = onBack,
    )

    selected?.let { row ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(row.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(
                    Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Space.x2),
                ) {
                    Text(row.detail, style = MaterialTheme.typography.labelMedium)
                    Text(row.body.ifBlank { "No message text" }, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { QuietButton("Close", onClick = { selected = null }) },
        )
    }
}
