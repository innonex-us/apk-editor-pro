package com.apkeditor.ui

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.apkeditor.recovery.CarveHit
import com.apkeditor.ui.screens.CallsBody
import com.apkeditor.ui.screens.DeepScanBody
import com.apkeditor.ui.screens.LogPreview
import com.apkeditor.ui.screens.ScanStatus
import com.apkeditor.ui.studio.AnalyzerBody
import com.apkeditor.ui.studio.AnalyzerUi
import com.apkeditor.ui.studio.AppDetail
import com.apkeditor.ui.studio.AppRowUi
import com.apkeditor.ui.studio.AppsBody
import com.apkeditor.ui.studio.ChatBody
import com.apkeditor.ui.studio.ChatMessage
import com.apkeditor.ui.studio.EditorBody
import com.apkeditor.ui.studio.HomeBody
import com.apkeditor.ui.studio.HomeProject
import com.apkeditor.ui.studio.HomeUi
import com.apkeditor.ui.studio.ImportBody
import com.apkeditor.ui.studio.JobBody
import com.apkeditor.ui.studio.JobUi
import com.apkeditor.ui.studio.ManifestBody
import com.apkeditor.ui.studio.PatchBody
import com.apkeditor.ui.studio.PatchRow
import com.apkeditor.ui.studio.ProjectBody
import com.apkeditor.ui.studio.ProposalUi
import com.apkeditor.ui.studio.QuickBody
import com.apkeditor.ui.studio.QuickUi
import com.apkeditor.ui.studio.SettingsBody
import com.apkeditor.ui.studio.StringRowUi
import com.apkeditor.ui.studio.StringsBody
import com.apkeditor.ui.studio.TreeFile
import com.apkeditor.ui.studio.UpdateOverlay
import com.apkeditor.ui.theme.ApkEditorTheme
import com.apkeditor.ui.theme.ThemeMode
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test

class ScreenGalleryTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = phone, theme = "android:Theme.Material.Light.NoActionBar")

    @Test
    fun gallery() {
        val devices = listOf(
            "light-phone" to phone.copy(nightMode = NightMode.NOTNIGHT),
            "dark-phone" to phone.copy(nightMode = NightMode.NIGHT),
            "light-expanded" to expanded.copy(nightMode = NightMode.NOTNIGHT, orientation = ScreenOrientation.LANDSCAPE),
            "dark-expanded" to expanded.copy(nightMode = NightMode.NIGHT, orientation = ScreenOrientation.LANDSCAPE),
        )
        val screens = listOf(
            "home", "import", "apps", "projects", "project", "quick", "build", "decode",
            "editor-xml", "editor-smali", "strings", "manifest",
            "analyzer", "patches", "chat-empty", "chat-thread", "settings", "settings-saved", "update",
            "monitor", "trash", "calls", "deep-scan", "editor-ai", "tools", "terminal", "key-dialog",
        )
        for ((label, device) in devices) {
            val dark = label.startsWith("dark")
            for (screen in screens) {
                paparazzi.unsafeUpdateConfig(deviceConfig = device)
                paparazzi.snapshot(name = "$screen-$label") {
                    ApkEditorTheme(if (dark) ThemeMode.Dark else ThemeMode.Light, dynamicColor = false) {
                        Frame(screen, dark)
                    }
                }
            }
        }
    }
}

@Composable
private fun sampleSettings(notice: String?) {
    SettingsBody(
        version = "Version 1.0.3 (4)",
        theme = ThemeMode.Dark,
        onTheme = themeFn,
        dynamic = false,
        onDynamic = bool,
        lineNumbers = true,
        onLines = bool,
        wrap = false,
        onWrap = bool,
        fontSize = 14f,
        onFont = {},
        keyStatus = "Signing key: apkeditor",
        onGenerate = {},
        onImport = {},
        releaseSource = "innonex-us/apk-editor-pro",
        periodic = true,
        onPeriodic = bool,
        onCheck = {},
        accessStatus = "Shizuku not granted. Root not granted.",
        onShizuku = {},
        onRoot = {},
        keySet = notice != null,
        apiKey = "",
        onApiKey = str,
        onSaveKey = {},
        onClearKey = {},
        models = listOf(
            "meta/llama-3.3-70b-instruct",
            "nvidia/llama-3.3-nemotron-super-49b-v1",
            "meta/llama-3.1-8b-instruct",
            "qwen/qwen2.5-coder-32b-instruct",
            "deepseek-ai/deepseek-r1",
        ),
        model = "meta/llama-3.3-70b-instruct",
        onModel = str,
        temperature = 0.2f,
        onTemperature = {},
        maxTokens = 2048,
        onMaxTokens = intFn,
        crash = true,
        onCrash = bool,
        analytics = false,
        onAnalytics = bool,
        firebaseNote = "Firebase is not configured. Crash reports stay on this device.",
        notice = notice,
    )
}

private val str: (String) -> Unit = {}
private val bool: (Boolean) -> Unit = {}
private val intStr: (Int, String) -> Unit = { _, _ -> }
private val twoStr: (String, String) -> Unit = { _, _ -> }
private val intFn: (Int) -> Unit = {}
private val themeFn: (ThemeMode) -> Unit = {}

private val phone = DeviceConfig(
    screenWidth = 1080,
    screenHeight = 2400,
    xdpi = 440,
    ydpi = 440,
)
private val expanded = DeviceConfig(
    screenWidth = 2560,
    screenHeight = 1600,
    xdpi = 320,
    ydpi = 320,
)

@Composable
private fun Frame(screen: String, dark: Boolean) {
    val selected = when (screen) {
        "apps", "import", "quick" -> "apps"
        "projects", "project", "editor-xml", "editor-smali", "strings", "manifest" -> "projects"
        "analyzer", "patches", "build", "decode", "monitor", "trash", "calls", "deep-scan", "tools", "terminal" -> "tools"
        "editor-ai" -> "projects"
        "settings", "settings-saved" -> "settings"
        "chat-empty", "chat-thread" -> "home"
        else -> "home"
    }
    Box(Modifier.fillMaxSize()) {
        AppScaffold(selected = selected, onNavigate = {}) {
            when (screen) {
                "home" -> HomeBody(sampleHome, {}, {}, {}, {}, {}, {}, {})
                "import" -> ImportBody(listOf("notes-2.4.0.apk" to "18.4 MB", "maps.xapk" to "64.1 MB"), {}, {}, {})
                "apps" -> AppsBody("notes", str, false, bool, false, sampleApps, "com.example.notes", str) {
                    AppDetail(sampleApps[1], "PackageInstaller handles installs. Device actions need Shizuku or root.", {}, str)
                }
                "projects" -> com.apkeditor.ui.screens.ProjectsBody(
                    listOf(com.apkeditor.core.ProjectRecord("notes", "Field Notes", "com.example.notes", 0)),
                    listOf(java.util.UUID(0, 1) to "Field Notes.apk"), com.apkeditor.ui.rememberWidthClass() != com.apkeditor.ui.WidthClass.Compact,
                    str, {}, onRemove = {},
                )
                "project" -> ProjectBody("notes", "", str, "", str, sampleTree, "smali/com/example/notes/MainActivity.smali", str, {}, {}, str, {}, listOf("2026-12-12 18:04"), str, crumb = "smali  /  com  /  example  /  notes  /  MainActivity.smali")
                "quick" -> QuickBody(sampleQuick, str, str, str, str, str, str, bool, bool, bool, str, str, str, {}, {})
                "build" -> JobBody(sampleJob, {}, {}, {}, {})
                "decode" -> JobBody(sampleJob.copy(state = "RUNNING", stage = "Decoding resources", running = true, hasApk = false, hasProject = false),
                    {}, {}, {}, {}, decoding = true, onCancel = {})
                "editor-xml" -> EditorBody(listOf("AndroidManifest.xml", "MainActivity.smali"), 0, "AndroidManifest.xml", "", str, "", str, {}, {}, {}, {}, {}, null, {}, xmlSample, "xml")
                "editor-smali" -> EditorBody(listOf("AndroidManifest.xml", "MainActivity.smali"), 1, "smali/com/example/notes/MainActivity.smali", "setContentView", str, "", str, {}, {}, {}, {}, {}, "Java", {}, smaliSample, "smali")
                "strings" -> StringsBody(listOf("values", "values-fr"), "values", sampleStrings, "", str, intStr, str, {}, {})
                "manifest" -> ManifestBody(listOf("activity" to listOf("com.example.notes.MainActivity", "com.example.notes.EditActivity"), "service" to listOf("com.example.notes.SyncService")), 6, "", str, twoStr, {}, onRecover = {}, onOpenXml = {})
                "analyzer" -> AnalyzerBody(sampleAnalyzer, {})
                "patches" -> PatchBody(listOf(PatchRow("Rename log tag", "*.smali   const-string \"Notes\""), PatchRow("Clear backup flag", "AndroidManifest.xml")), "", str, "*.smali", str, "", str, "", str, "Recipes run only on the open project, and only when you choose Run.", {}, intFn)
                "chat-empty" -> ChatBody(false, "llama-3.1-8b-instruct", false, false, null, emptyList(), null, "", str, {}, str, {}, {},
                    onSettings = {})
                "chat-thread" -> ChatBody(true, "llama-3.1-8b-instruct", true, false, null, sampleChat, sampleProposal, "", str, {}, str, {}, {},
                    proposalCount = 2, onOpenProposal = {}, extra = {
                        androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 16.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                            com.apkeditor.ui.QuietButton("Model") {}
                            com.apkeditor.ui.QuietButton("AndroidManifest.xml") {}
                        }
                    })
                "settings" -> sampleSettings(null)
                "settings-saved" -> sampleSettings("Key saved")
                "update" -> HomeBody(sampleHome, {}, {}, {}, {}, {}, {}, {})
                "monitor" -> com.apkeditor.ui.screens.MonitorBody(
                    listOf(
                        com.apkeditor.ui.screens.MonitorUi("Notes", "com.example.notes", "128.4 MB", "42m", "86 MB", "3.1"),
                        com.apkeditor.ui.screens.MonitorUi("Maps", "com.example.maps", "890.0 MB", "3h", "210 MB", "11"),
                        com.apkeditor.ui.screens.MonitorUi("APK Editor", "com.apkeditor", "4.2 MB", "8m", "96 MB", "0.4"),
                    ),
                    "Data",
                    "Data and screen time cover 30 days. Memory of other apps needs Shizuku or root.",
                    false, str, {}, {},
                    accessGranted = false,
                )
                "trash" -> com.apkeditor.ui.screens.TrashBody(
                    listOf(com.apkeditor.recovery.TrashItem("1", "notes", "/data/projects/notes", 1L, 4_200_000L, "Project notes")),
                    listOf(com.apkeditor.recovery.ScanHit("/sdcard/Download/cache.tmp", 12000L, "temp file", "storage")),
                    "Deleting a project in this app moves it here. A scan cannot promise older deletions.",
                    str, str, {}, {}, str,
                    accessState = "All files access is off. A full scan needs that setting.",
                    needsGrant = true,
                )
                "calls" -> CallsBody(
                    status = ScanStatus("Reading SMS", "20 of 42 records", 20f / 42f),
                    scanning = true,
                    busy = false,
                    missingReadAccess = false,
                    canScan = true,
                    calls = listOf(LogPreview("Morgan", "Incoming  ·  Dec 1", "01:21")),
                    messages = emptyList(),
                    fragments = emptyList(),
                    daily = false,
                    onStart = {},
                    onStop = {},
                    onPreview = {},
                    onExport = {},
                    onRestoreCalls = {},
                    onRestoreSms = {},
                    onPermissions = {},
                    onCarve = {},
                    onDaily = bool,
                )
                "deep-scan" -> DeepScanBody(
                    status = ScanStatus("Checking storage candidates", "9 of 20 checked · 3 found", 0.45f),
                    filter = "All",
                    hits = listOf(
                        CarveHit("1", "/sdcard/LOST.DIR/photo.jpg", "JPEG", "jpg", 245760, 1796083200000, "Lost file"),
                        CarveHit("2", "/sdcard/Download/.hidden/notes.pdf", "PDF", "pdf", 90112, 1793664000000, "Hidden"),
                        CarveHit("3", "/sdcard/DCIM/.trashed-123-photo.png", "PNG", "png", 10390, 1796083200000, "Trash"),
                    ),
                    running = true,
                    needsGrant = false,
                    onFilter = str,
                    onStart = {},
                    onStop = {},
                    onSelect = {},
                    onGrant = {},
                )
                "tools" -> com.apkeditor.ui.screens.ToolsDirectory("", str, setOf("deep"), str)
                "terminal" -> Column(Modifier.fillMaxSize()) {
                    com.apkeditor.ui.ScreenHeader("Terminal", "Shizuku or root")
                    Column(Modifier.padding(16.dp)) {
                        com.apkeditor.ui.Field("logcat -d -t 200", str, "Command")
                        com.apkeditor.ui.PrimaryButton("Run", Modifier.padding(top = 8.dp)) {}
                        com.apkeditor.ui.MonoBlock("Nothing here is sent off the device.", Modifier.padding(top = 8.dp))
                    }
                }
                "key-dialog" -> com.apkeditor.ui.OverlayCard(
                    "Generate key",
                    "The key stays in app-private storage.",
                    "Generate",
                    {},
                    {},
                ) {
                    com.apkeditor.ui.Field("apkeditor", str, "Alias")
                    com.apkeditor.ui.Field("", str, "Password", Modifier.padding(top = 12.dp), masked = true)
                }
                "editor-ai" -> EditorBody(
                    listOf("MainActivity.smali"), 0, "smali  /  MainActivity.smali", "", str, "", str, {}, {}, {}, {}, {}, null, {},
                    smaliSample, "smali", onAsk = {},
                    assistant = {
                        Column(Modifier.padding(12.dp)) {
                            Text("Assistant", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                            Text("The method sets the activity title to Notes. android:debuggable is unchanged.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                            Text("Proposed edit", style = androidx.compose.material3.MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                            Text("const-string v0, \"Field notes\"", style = com.apkeditor.ui.theme.CodeStyle)
                        }
                    },
                )
            }
        }
        if (screen == "update") {
            UpdateOverlay("v1.1.0", "Signing now keeps v3 alignment, and the editor uses the new workbench theme.", {}, {})
        }
    }
}

private val sampleHome = HomeUi(
    "Version 1.0.3",
    listOf(
        HomeProject("1", "Notes", "com.example.notes"),
        HomeProject("2", "Field Notes", "com.example.fieldnotes"),
        HomeProject("3", "Meter", "com.example.meter"),
    ),
    null,
)

private val sampleApps = listOf(
    AppRowUi("Calculator", "com.android.calculator2", "14", "2.1 MB", true),
    AppRowUi("Notes", "com.example.notes", "2.4.0", "18.4 MB", false),
    AppRowUi("Field Notes", "com.example.fieldnotes", "1.8.2", "11.0 MB", false),
    AppRowUi("Meter", "com.example.meter", "0.9.4", "6.2 MB", false),
    AppRowUi("Reader", "com.example.reader", "3.0.1", "22.8 MB", false),
)

private val sampleTree = listOf(
    TreeFile("AndroidManifest.xml", "AndroidManifest.xml", 0, false),
    TreeFile("res", "res", 0, true),
    TreeFile("values", "res/values", 1, true),
    TreeFile("strings.xml", "res/values/strings.xml", 2, false),
    TreeFile("smali", "smali", 0, true),
    TreeFile("com", "smali/com", 1, true),
    TreeFile("example", "smali/com/example", 2, true),
    TreeFile("notes", "smali/com/example/notes", 3, true),
    TreeFile("MainActivity.smali", "smali/com/example/notes/MainActivity.smali", 4, false),
    TreeFile("lib", "lib", 0, true),
    TreeFile("arm64-v8a", "lib/arm64-v8a", 1, true),
    TreeFile("libnotes.so", "lib/arm64-v8a/libnotes.so", 2, false),
)

private val sampleQuick = QuickUi(
    "notes-2.4.0.apk",
    "com.example.notes   ·   18.4 MB",
    null,
    "Notes",
    "com.example.notes",
    "2.4.0",
    "24",
    "26",
    "35",
    false,
    true,
    true,
    "",
    "",
    "",
    "INTERNET   ACCESS_NETWORK_STATE   POST_NOTIFICATIONS   READ_EXTERNAL_STORAGE",
    "Installs use the system package installer. Device actions need Shizuku or root.",
)

private val sampleJob = JobUi(
    "RUNNING",
    "Assembling classes.dex",
    true,
    """
        decode  resources decoded
        smali   2 dex files
        resources  aapt tables written
        align  waiting
    """.trimIndent(),
    null,
    false,
    true,
)

private val xmlSample = """
    <?xml version="1.0" encoding="utf-8"?>
    <manifest package="com.example.notes">
        <uses-permission android:name="android.permission.INTERNET"/>
        <application android:label="Notes" android:allowBackup="true">
            <activity android:name=".MainActivity" android:exported="true">
                <intent-filter>
                    <action android:name="android.intent.action.MAIN"/>
                </intent-filter>
            </activity>
        </application>
    </manifest>
""".trimIndent()

private val smaliSample = """
    .class public Lcom/example/notes/MainActivity;
    .super Landroid/app/Activity;
    # launcher
    .method public onCreate(Landroid/os/Bundle;)V
        invoke-super {p0, p1}, Landroid/app/Activity;->onCreate(Landroid/os/Bundle;)V
        const-string v0, "Notes"
        invoke-virtual {p0, v0}, Lcom/example/notes/MainActivity;->setTitle(Ljava/lang/CharSequence;)V
        return-void
    .end method
""".trimIndent()

private val sampleStrings = listOf(
    StringRowUi("app_name", "Notes"),
    StringRowUi("empty_title", "Nothing saved"),
    StringRowUi("empty_body", "A new note starts from the mark at the top."),
    StringRowUi("action_save", "Save"),
)

private val sampleAnalyzer = AnalyzerUi(
    "com.example.notes",
    42,
    "Schemes v2, v3  ·  verified",
    "sha256  4e8c1a09b7d2c6f0aa11e3b45d778190ccab3344ee91aa02dd10c4b8a91f2201",
    listOf("INTERNET" to 2f, "READ_EXTERNAL_STORAGE" to 6f, "POST_NOTIFICATIONS" to 3f, "ACCESS_FINE_LOCATION" to 8f),
    listOf("arm64-v8a   2 files   1.4 MB", "armeabi-v7a   2 files   1.1 MB"),
    "None of the known SDK names were found.",
    "No matched key patterns.",
    "Cleartext unset",
    "4 activities, 1 service, 2 receivers, 1 provider",
)

private val sampleChat = listOf(
    ChatMessage("user", "Explain the launcher and whether this build is debuggable."),
    ChatMessage("assistant", "The launcher is com.example.notes.MainActivity. android:debuggable is false. I can propose turning it on. Nothing is written until you apply the diff."),
)

private val sampleProposal = ProposalUi(
    "Set android:debuggable",
    """
        AndroidManifest.xml
        - android:debuggable="false"
        + android:debuggable="true"
    """.trimIndent(),
)
