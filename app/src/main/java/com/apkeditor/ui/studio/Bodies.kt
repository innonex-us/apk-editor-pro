package com.apkeditor.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.movableContentOf
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.apkeditor.ui.BarChart
import com.apkeditor.ui.Choice
import com.apkeditor.ui.EmptyState
import com.apkeditor.ui.ErrorNote
import com.apkeditor.ui.Field
import com.apkeditor.ui.Hairline
import com.apkeditor.ui.LoadingLine
import com.apkeditor.ui.Monogram
import com.apkeditor.ui.MonoBlock
import com.apkeditor.ui.Panel
import com.apkeditor.ui.PrimaryButton
import com.apkeditor.ui.QuietButton
import com.apkeditor.ui.QuietRow
import com.apkeditor.ui.ScreenHeader
import com.apkeditor.ui.SectionLabel
import com.apkeditor.ui.Segmented
import com.apkeditor.ui.ToggleRow
import com.apkeditor.ui.Wordmark
import com.apkeditor.ui.pageGutter
import com.apkeditor.ui.rememberWidthClass
import com.apkeditor.ui.theme.CodeStyle
import com.apkeditor.ui.theme.LocalEditorPalette
import com.apkeditor.ui.theme.Mono
import com.apkeditor.ui.theme.Space
import com.apkeditor.ui.theme.ThemeMode
import com.apkeditor.ui.WidthClass

data class HomeProject(val id: String, val name: String, val packageName: String)

data class HomeUi(
    val version: String,
    val projects: List<HomeProject>,
    val notice: String?,
)

data class AppRowUi(val label: String, val packageName: String, val version: String, val size: String, val system: Boolean)

data class TreeFile(
    val name: String,
    val path: String,
    val depth: Int,
    val directory: Boolean,
    val hint: String = "",
    val expanded: Boolean = true,
)

data class QuickUi(
    val fileName: String,
    val summary: String,
    val error: String?,
    val label: String,
    val packageName: String,
    val versionName: String,
    val versionCode: String,
    val minSdk: String,
    val targetSdk: String,
    val debuggable: Boolean,
    val backup: Boolean,
    val extract: Boolean,
    val addPermission: String,
    val removePermission: String,
    val activityFilter: String,
    val permissions: String,
    val deviceNote: String,
)

data class JobUi(
    val state: String,
    val stage: String,
    val running: Boolean,
    val log: String,
    val error: String?,
    val hasApk: Boolean,
    val hasProject: Boolean,
)

data class StringRowUi(val name: String, val value: String)

data class AnalyzerUi(
    val title: String,
    val risk: Int,
    val schemes: String,
    val cert: String,
    val permissions: List<Pair<String, Float>>,
    val abis: List<String>,
    val trackers: String,
    val secrets: String,
    val network: String,
    val components: String,
)

data class PatchRow(val name: String, val detail: String)

data class ChatMessage(val role: String, val text: String)

data class ProposalUi(val title: String, val diff: String)

@Composable
fun HomeBody(
    ui: HomeUi,
    onOpenApps: () -> Unit,
    onOpenFile: () -> Unit,
    onProject: (String) -> Unit,
    onSettings: () -> Unit,
    onPalette: () -> Unit,
    onTools: () -> Unit,
    onAssistant: () -> Unit,
) {
    val gutter = pageGutter()
    val wide = rememberWidthClass() != WidthClass.Compact
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = gutter).padding(top = Space.x3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Wordmark(Modifier.weight(1f))
            IconButton(onClick = onPalette) { Icon(Icons.Outlined.Search, contentDescription = "Command palette") }
            if (!wide) IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, contentDescription = "Settings") }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = gutter)
                .padding(bottom = Space.x8),
        ) {
            Text(
                "On-device package workbench",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Space.x2),
            )
            Text(
                ui.version,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!ui.notice.isNullOrBlank()) {
                SpacerBlock()
                Panel {
                    QuietRow("Notice", ui.notice, Icons.Outlined.Inventory2)
                }
            }
            SectionLabel("Start")
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
                    StartCard("Installed applications", "Search and open a package", Icons.Outlined.Android, Modifier.weight(1f), onOpenApps)
                    StartCard("Open a file", "APK, APKS, XAPK, APKM", Icons.Outlined.FolderOpen, Modifier.weight(1f), onOpenFile)
                }
                SpacerBlock()
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
                    StartCard("Tools", "Analyze, compare, patch", Icons.Outlined.AccountTree, Modifier.weight(1f), onTools)
                    StartCard("Assistant", "Model with project tools", Icons.Outlined.Code, Modifier.weight(1f), onAssistant)
                }
            } else {
                Panel {
                    QuietRow("Installed applications", "Search and open a package", Icons.Outlined.Android, onClick = onOpenApps)
                    Hairline()
                    QuietRow("Open a file", "APK, APKS, XAPK, APKM", Icons.Outlined.FolderOpen, onClick = onOpenFile)
                    Hairline()
                    QuietRow("Tools", "Analyze, compare, patch", Icons.Outlined.AccountTree, onClick = onTools)
                    Hairline()
                    QuietRow("Assistant", "Model with project tools", Icons.Outlined.Code, onClick = onAssistant)
                }
            }
            SectionLabel("Recent projects")
            if (ui.projects.isEmpty()) {
                Panel {
                    EmptyState(
                        "No projects yet",
                        "Decompile a package and the workspace stays on this device.",
                        Icons.Outlined.Folder,
                        "Open a file",
                        onOpenFile,
                    )
                }
            } else {
                Panel {
                    ui.projects.forEachIndexed { index, project ->
                        if (index > 0) Hairline()
                        QuietRow(project.name, project.packageName.ifBlank { "Package unknown" }, Icons.Outlined.Folder, onClick = { onProject(project.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun StartCard(title: String, subtitle: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Panel(modifier) {
        QuietRow(title, subtitle, icon, onClick = onClick)
    }
}

@Composable
private fun SpacerBlock() {
    androidx.compose.foundation.layout.Spacer(Modifier.padding(top = Space.x3))
}

@Composable
fun ImportBody(recent: List<Pair<String, String>>, onChoose: () -> Unit, onApps: () -> Unit, onRecent: (String) -> Unit, busy: Boolean = false) {
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Open a package", "APK, split APK, XAPK, or APKM")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            SectionLabel("Source")
            Panel {
                if (busy) LoadingLine("Copying package")
            else QuietRow("Choose from storage", "A single archive or a split set", Icons.Outlined.FolderOpen, onClick = onChoose)
                Hairline()
                QuietRow("Installed applications", "User and system packages on this device", Icons.Outlined.Android, onClick = onApps)
            }
            SectionLabel("Recent files")
            if (recent.isEmpty()) {
                Panel {
                    EmptyState("Nothing imported yet", "Chosen files are copied into app storage before they are edited.", Icons.Outlined.Inventory2)
                }
            } else {
                Panel {
                    recent.forEachIndexed { index, (name, size) ->
                        if (index > 0) Hairline()
                        QuietRow(name, size, Icons.Outlined.Description, onClick = { onRecent(name) })
                    }
                }
            }
        }
    }
}

@Composable
fun AppsBody(
    query: String,
    onQuery: (String) -> Unit,
    system: Boolean,
    onSystem: (Boolean) -> Unit,
    busy: Boolean,
    apps: List<AppRowUi>,
    selected: String?,
    onSelect: (String) -> Unit,
    appIcon: @Composable (AppRowUi) -> Unit = { Monogram(it.label) },
    detail: @Composable () -> Unit,
) {
    val wide = rememberWidthClass() != WidthClass.Compact
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Applications", if (busy) "Reading packages" else if (apps.size == 1) "1 package" else "${apps.size} packages")
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(0.42f).fillMaxHeight().padding(horizontal = gutter, vertical = Space.x4)) {
                    AppFilters(query, onQuery, system, onSystem, busy)
                    AppList(apps, selected, onSelect, Modifier.weight(1f), appIcon)
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                Column(Modifier.weight(0.58f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = gutter, vertical = Space.x4)) {
                    detail()
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(horizontal = gutter)) {
                AppFilters(query, onQuery, system, onSystem, busy)
                AppList(apps, selected, onSelect, Modifier.weight(1f), appIcon)
            }
        }
    }
}

@Composable
private fun AppFilters(query: String, onQuery: (String) -> Unit, system: Boolean, onSystem: (Boolean) -> Unit, busy: Boolean) {
    Field(query, onQuery, "Search", placeholder = "Name or package", clearable = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onSubmit = {})
    androidx.compose.foundation.layout.Spacer(Modifier.padding(top = Space.x3))
    Segmented(
        listOf("User" to !system, "Include system" to system),
        onSelect = { onSystem(it != "User") },
    )
    if (busy) LoadingLine("Reading installed packages")
}

@Composable
private fun AppList(
    apps: List<AppRowUi>, selected: String?, onSelect: (String) -> Unit, modifier: Modifier,
    appIcon: @Composable (AppRowUi) -> Unit,
) {
    if (apps.isEmpty()) {
        EmptyState("No packages match", "Try another name, or include system packages.", Icons.Outlined.Android)
        return
    }
    Box(modifier.padding(top = Space.x3)) {
        Panel {
            LazyColumn {
                items(apps, key = { it.packageName }) { app ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (app.packageName == selected) MaterialTheme.colorScheme.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { onSelect(app.packageName) }
                            .padding(horizontal = Space.x3, vertical = Space.x3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        appIcon(app)
                        Column(Modifier.weight(1f).padding(horizontal = Space.x3)) {
                            Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(app.packageName, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(app.size, style = MaterialTheme.typography.labelMedium.copy(fontFamily = Mono), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (app != apps.last()) Hairline()
                }
            }
        }
    }
}

@Composable
fun AppDetail(
    app: AppRowUi?,
    note: String,
    onOpen: () -> Unit,
    onAction: (String) -> Unit,
    appIcon: @Composable (AppRowUi) -> Unit = { Monogram(it.label) },
) {
    if (app == null) {
        EmptyState("Select a package", "The list on the left is every package this profile can see.", Icons.Outlined.Android)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(end = Space.x4)) { appIcon(app) }
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.titleLarge)
            Text(app.packageName, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Text("${app.version}   ·   ${app.size}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Space.x4))
    Row(Modifier.padding(top = Space.x4), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
        PrimaryButton("Open for edit", onClick = onOpen)
    }
    SectionLabel("On this device")
    Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Panel(Modifier.padding(top = Space.x3)) {
        listOf("Force stop", "Disable", "Enable", "Clear data", "App ops").forEachIndexed { index, label ->
            if (index > 0) Hairline()
            QuietRow(label, onClick = { onAction(label) })
        }
    }
}

@Composable
fun ProjectBody(
    title: String,
    query: String,
    onQuery: (String) -> Unit,
    note: String,
    onNote: (String) -> Unit,
    files: List<TreeFile>,
    selected: String?,
    onOpen: (String) -> Unit,
    onRebuild: () -> Unit,
    onSnapshot: () -> Unit,
    onKind: (String) -> Unit,
    onAssistant: () -> Unit,
    snapshots: List<String>,
    onRestore: (String) -> Unit,
    onToggle: (String) -> Unit = {},
    crumb: String = "Decoded workspace",
    onBack: (() -> Unit)? = null,
    snapshotsBusy: Boolean = false,
    wideLayout: Boolean = rememberWidthClass() != WidthClass.Compact,
) {
    val wide = wideLayout
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(title, crumb, onBack = onBack) {
            PrimaryButton("Rebuild", enabled = !snapshotsBusy, onClick = onRebuild)
        }
        FlowRow(
            Modifier.padding(horizontal = gutter, vertical = Space.x3),
            horizontalArrangement = Arrangement.spacedBy(Space.x2),
            verticalArrangement = Arrangement.spacedBy(Space.x1),
        ) {
            Choice("Files", true) { onKind("files") }
            Choice("Strings", false) { onKind("strings") }
            Choice("Colors", false) { onKind("colors") }
            Choice("Manifest", false) { onKind("manifest") }
            Choice("Assistant", false, onClick = onAssistant)
            if (!wide) Choice("Snapshots", false) { onKind("snapshots") }
        }
        if (wide) {
            Row(Modifier.weight(1f)) {
                Column(Modifier.weight(0.38f).padding(horizontal = gutter)) {
                    Field(query, onQuery, "Filter files", clearable = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onSubmit = {})
                    FileTree(files, selected, onOpen, Modifier.weight(1f).padding(top = Space.x3), onToggle)
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                Column(Modifier.weight(0.62f).padding(horizontal = gutter)) {
                    selected?.let {
                        Text(it.substringAfterLast('/'), style = MaterialTheme.typography.titleMedium)
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    ProjectSnapshots(note, onNote, snapshots, onSnapshot, onRestore, snapshotsBusy)
                }
            }
        } else {
            Column(Modifier.weight(1f).padding(horizontal = gutter)) {
                Field(query, onQuery, "Filter files", clearable = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onSubmit = {})
                FileTree(files, selected, onOpen, Modifier.weight(1f).padding(top = Space.x3), onToggle)
            }
        }
    }
}

@Composable
internal fun ProjectSnapshots(
    note: String,
    onNote: (String) -> Unit,
    snapshots: List<String>,
    onSnapshot: () -> Unit,
    onRestore: (String) -> Unit,
    busy: Boolean = false,
) {
    LazyColumn(contentPadding = PaddingValues(bottom = Space.x8), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        item {
            SectionLabel("Snapshots")
            Panel {
                Column(Modifier.padding(Space.x3), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                    Field(note, onNote, "Snapshot note", placeholder = "Optional")
                    PrimaryButton("Take snapshot", enabled = !busy, onClick = onSnapshot)
                    if (busy) LoadingLine("Updating snapshots")
                }
            }
        }
        if (snapshots.isEmpty()) item {
            Text("No snapshots yet.", style = MaterialTheme.typography.bodyMedium)
        }
        items(snapshots, key = { it }) { name ->
            val date = name.toLongOrNull()?.let {
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(it))
            } ?: name
            Panel { QuietRow(date, trailing = "Restore", onClick = if (busy) null else ({ onRestore(name) })) }
        }
    }
}

@Composable
fun FileTree(
    files: List<TreeFile>,
    selected: String?,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    onToggle: (String) -> Unit = {},
) {
    if (files.isEmpty()) {
        EmptyState("No files", "Decode a package to fill this tree.", Icons.Outlined.AccountTree)
        return
    }
    LazyColumn(modifier) {
        items(files, key = { it.path }) { file ->
            val active = file.path == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (active) MaterialTheme.colorScheme.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { if (file.directory) onToggle(file.path) else onOpen(file.path) }
                    .padding(start = (8 + file.depth.coerceAtMost(6) * 14).dp, end = Space.x2, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (file.directory) {
                    Icon(
                        if (file.expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
                        contentDescription = if (file.expanded) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(16.dp),
                    )
                } else {
                    androidx.compose.foundation.layout.Spacer(Modifier.width(16.dp))
                }
                Icon(
                    fileIcon(file),
                    contentDescription = null,
                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp).width(18.dp),
                )
                Text(
                    file.name,
                    modifier = Modifier.weight(1f).padding(start = Space.x2),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (file.hint.isNotBlank()) {
                    Text(file.hint, style = MaterialTheme.typography.labelSmall.copy(fontFamily = Mono), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun fileIcon(file: TreeFile) = when {
    file.directory -> if (file.expanded) Icons.Outlined.FolderOpen else Icons.Outlined.Folder
    file.name.endsWith(".xml") || file.name.endsWith(".smali") -> Icons.Outlined.Code
    file.name.endsWith(".json") -> Icons.Outlined.DataObject
    file.name.endsWith(".png") || file.name.endsWith(".webp") || file.name.endsWith(".jpg") -> Icons.Outlined.Image
    file.name.endsWith(".so") || file.name.endsWith(".dex") || file.name.endsWith(".arsc") -> Icons.Outlined.Memory
    else -> Icons.Outlined.Description
}

@Composable
fun QuickBody(
    ui: QuickUi,
    onLabel: (String) -> Unit,
    onPackage: (String) -> Unit,
    onVersionName: (String) -> Unit,
    onVersionCode: (String) -> Unit,
    onMin: (String) -> Unit,
    onTarget: (String) -> Unit,
    onDebuggable: (Boolean) -> Unit,
    onBackup: (Boolean) -> Unit,
    onExtract: (Boolean) -> Unit,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onFilter: (String) -> Unit,
    onApply: () -> Unit,
    onDecompile: () -> Unit,
    canApply: Boolean = true,
    iconContent: (@Composable () -> Unit)? = null,
    extra: @Composable () -> Unit = {},
) {
    val gutter = pageGutter()
    val wide = rememberWidthClass() == WidthClass.Expanded
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(ui.fileName, ui.summary) {
            PrimaryButton("Apply and sign", enabled = canApply, onClick = onApply)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            ui.error?.let {
                androidx.compose.foundation.layout.Spacer(Modifier.padding(top = Space.x4))
                ErrorNote(it)
            }
            if (iconContent != null) {
                SectionLabel("Launcher icon")
                Panel { Column(Modifier.padding(Space.x3)) { iconContent() } }
            }
            if (wide) {
                Row(Modifier.padding(top = Space.x2), horizontalArrangement = Arrangement.spacedBy(Space.x6)) {
                    Column(Modifier.weight(1f)) { IdentityFields(ui, onLabel, onPackage, onVersionName, onVersionCode, onMin, onTarget) }
                    Column(Modifier.weight(1f)) { FlagFields(ui, onDebuggable, onBackup, onExtract, onAdd, onRemove, onFilter) }
                }
            } else {
                IdentityFields(ui, onLabel, onPackage, onVersionName, onVersionCode, onMin, onTarget)
                FlagFields(ui, onDebuggable, onBackup, onExtract, onAdd, onRemove, onFilter)
            }
            Row(Modifier.padding(top = Space.x5), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                if (canApply) QuietButton("Decompile project", onClick = onDecompile)
            }
            if (ui.permissions.isNotBlank()) {
                SectionLabel("Declared permissions")
                Text(ui.permissions, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SectionLabel("On this device")
            Text(ui.deviceNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            extra()
        }
    }
}

@Composable
private fun IdentityFields(
    ui: QuickUi,
    onLabel: (String) -> Unit,
    onPackage: (String) -> Unit,
    onVersionName: (String) -> Unit,
    onVersionCode: (String) -> Unit,
    onMin: (String) -> Unit,
    onTarget: (String) -> Unit,
) {
    SectionLabel("Identity")
    Field(ui.label, onLabel, "Application label")
    Field(ui.packageName, onPackage, "Package name", Modifier.padding(top = Space.x3),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next))
    Field(ui.versionName, onVersionName, "Version name", Modifier.padding(top = Space.x3))
    Field(ui.versionCode, onVersionCode, "Version code", Modifier.padding(top = Space.x3),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next))
    Row(Modifier.padding(top = Space.x3), horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
        Field(ui.minSdk, onMin, "Min SDK", Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next))
        Field(ui.targetSdk, onTarget, "Target SDK", Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next))
    }
}

@Composable
private fun FlagFields(
    ui: QuickUi,
    onDebuggable: (Boolean) -> Unit,
    onBackup: (Boolean) -> Unit,
    onExtract: (Boolean) -> Unit,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onFilter: (String) -> Unit,
) {
    SectionLabel("Flags")
    Panel {
        ToggleRow("Debuggable", ui.debuggable, onDebuggable)
        Hairline()
        ToggleRow("Allow backup", ui.backup, onBackup)
        Hairline()
        ToggleRow("Extract native libraries", ui.extract, onExtract)
    }
    SectionLabel("Permissions and components")
    Field(ui.addPermission, onAdd, "Add permission")
    Field(ui.removePermission, onRemove, "Remove permission", Modifier.padding(top = Space.x3))
    Field(ui.activityFilter, onFilter, "Remove activities whose name contains", Modifier.padding(top = Space.x3))
}

@Composable
fun JobBody(
    ui: JobUi, onInstall: () -> Unit, onShare: () -> Unit, onProject: () -> Unit, onCopy: () -> Unit,
    decoding: Boolean = false, onBack: (() -> Unit)? = null, onCancel: (() -> Unit)? = null,
) {
    val gutter = pageGutter()
    val stages = if (decoding) listOf("Decode resources", "Save project") else listOf("Decode", "Smali", "Resources", "Align", "Sign")
    val active = if (decoding) {
        if (ui.stage.startsWith("Saving") || ui.hasProject) 1 else 0
    } else {
        stages.indexOfFirst { ui.stage.contains(it, true) }.let { if (it < 0) if (ui.running) 1 else stages.lastIndex else it }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (decoding) "Decode package" else "Build", ui.state, onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            Text(ui.stage.ifBlank { "Waiting for the worker" }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = Space.x5))
            if (ui.running) LoadingLine("Working")
            if (onCancel != null) QuietButton("Cancel decoding", Modifier.padding(top = Space.x2), onCancel)
            SectionLabel("Stages")
            Panel {
                stages.forEachIndexed { index, stage ->
                    if (index > 0) Hairline()
                    val mark = when {
                        index < active && ui.state != "CANCELLED" -> "Done"
                        index == active && ui.running -> "Now"
                        index == active && !ui.running && ui.error == null && ui.state == "SUCCEEDED" -> "Done"
                        else -> ""
                    }
                    QuietRow(stage, if (index == active) ui.stage else null, trailing = mark)
                }
            }
            ui.error?.let {
                androidx.compose.foundation.layout.Spacer(Modifier.padding(top = Space.x4))
                ErrorNote(it)
            }
            Row(Modifier.padding(top = Space.x5), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                if (ui.hasApk) {
                    PrimaryButton("Install", onClick = onInstall)
                    QuietButton("Share", onClick = onShare)
                }
                if (ui.hasProject) QuietButton("Open project", onClick = onProject)
            }
            SectionLabel("Log")
            MonoBlock(ui.log.ifBlank { "The log appears here as the worker reports stages." })
            QuietButton("Copy log", Modifier.padding(top = Space.x3), onCopy)
        }
    }
}

@Composable
fun EditorBody(
    tabs: List<String>,
    selectedTab: Int,
    path: String,
    find: String,
    onFind: (String) -> Unit,
    replace: String,
    onReplace: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    onNext: () -> Unit,
    onReplaceAll: () -> Unit,
    javaToggle: String?,
    onJava: () -> Unit,
    code: String,
    language: String,
    wrap: Boolean = false,
    onToggleWrap: () -> Unit = {},
    dirty: Boolean = false,
    onTab: (Int) -> Unit = {},
    onAsk: (() -> Unit)? = null,
    assistant: (@Composable () -> Unit)? = null,
    codeSlot: (@Composable () -> Unit)? = null,
    showSearch: Boolean = true,
    onToggleSearch: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.x2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab ->
                val active = index == selectedTab
                Column(Modifier.clickable { onTab(index) }.padding(horizontal = Space.x3, vertical = Space.x3)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (active && dirty) {
                            Box(
                                Modifier
                                    .padding(end = 6.dp)
                                    .width(6.dp)
                                    .height(6.dp)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                        Text(
                            tab.substringAfterLast('/'),
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = Mono),
                            color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 170.dp),
                        )
                    }
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .height(2.dp)
                            .width(if (active) 24.dp else 8.dp)
                            .background(if (active) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.x2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
            }
            TextButtonQuiet("Save", onSave)
            if (onAsk != null) TextButtonQuiet(if (assistant == null) "Assistant" else "Close assistant", onAsk)
            TextButtonQuiet("Undo", onUndo)
            TextButtonQuiet("Redo", onRedo)
            if (onToggleSearch != null) TextButtonQuiet(if (showSearch) "Hide find" else "Find", onToggleSearch)
            TextButtonQuiet(if (wrap) "Wrap on" else "Wrap", onToggleWrap)
            if (javaToggle != null) TextButtonQuiet(javaToggle, onJava)
        }
        Hairline()
        Text(
            path,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Space.x4, vertical = Space.x2),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (showSearch) {
            Row(
                Modifier.padding(horizontal = Space.x4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.x2),
            ) {
                Field(find, onFind, "Find", Modifier.weight(1f), clearable = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onSubmit = onNext)
                Field(replace, onReplace, "Replace", Modifier.weight(1f))
            }
            FlowRow(Modifier.padding(horizontal = Space.x4, vertical = Space.x2), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                QuietButton("Next", onClick = onNext)
                QuietButton("Replace all", onClick = onReplaceAll)
            }
        }
        val editor: @Composable () -> Unit = {
            if (codeSlot != null) codeSlot() else CodeView(code, language, Modifier.fillMaxSize(), wrap)
        }
        val currentEditor = rememberUpdatedState(editor)
        val currentAssistant = rememberUpdatedState(assistant)
        val editorContent = remember { movableContentOf { currentEditor.value() } }
        val assistantContent = remember { movableContentOf { currentAssistant.value?.invoke() } }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compactHeight = maxHeight < 270.dp
            when {
                assistant == null -> editorContent()
                maxWidth >= 700.dp -> Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(0.58f).fillMaxHeight()) { editorContent() }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                    Box(Modifier.weight(0.42f).fillMaxHeight().background(MaterialTheme.colorScheme.surface)) { assistantContent() }
                }
                else -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(if (compactHeight) 0.02f else 0.48f).fillMaxWidth()) { editorContent() }
                    Hairline()
                    Box(Modifier.weight(0.52f).fillMaxWidth().background(MaterialTheme.colorScheme.surface)) { assistantContent() }
                }
            }
        }
    }
}

@Composable
private fun TextButtonQuiet(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = Space.x2, vertical = Space.x2),
    )
}

@Composable
fun CodeView(text: String, language: String, modifier: Modifier = Modifier, wrap: Boolean = false) {
    val palette = LocalEditorPalette.current
    val vertical = rememberScrollState()
    val horizontal = rememberScrollState()
    Column(
        modifier
            .background(MaterialTheme.colorScheme.surface)
            .then(if (wrap) Modifier else Modifier.horizontalScroll(horizontal))
            .verticalScroll(vertical)
            .padding(top = Space.x2, bottom = Space.x2, end = Space.x4),
    ) {
        text.lines().forEachIndexed { index, line ->
            Row(Modifier.padding(horizontal = Space.x3, vertical = 1.dp)) {
                Text(
                    (index + 1).toString().padStart(3, ' '),
                    style = CodeStyle.copy(color = palette.gutter),
                    softWrap = false,
                    modifier = Modifier.width(40.dp),
                )
                Text(
                    colorize(line, language, palette),
                    style = CodeStyle,
                    softWrap = wrap,
                    maxLines = if (wrap) Int.MAX_VALUE else 1,
                )
            }
        }
    }
}

private fun colorize(line: String, language: String, palette: com.apkeditor.ui.theme.EditorPalette): AnnotatedString {
    val keywords = if (language == "xml") emptySet() else setOf(
        ".method", ".end", ".class", ".super", ".field", "invoke-virtual", "invoke-static", "invoke-direct",
        "const-string", "return-void", "return", "if-eqz", "iget", "iput", "move-result",
    )
    if (line.trimStart().startsWith("#") || line.trimStart().startsWith("//") || line.contains("<!--")) {
        return AnnotatedString(line, SpanStyle(color = palette.comment))
    }
    return buildAnnotatedString {
        var i = 0
        val chars = line
        while (i < chars.length) {
            if (chars[i] == '"') {
                val end = chars.indexOf('"', i + 1).let { if (it < 0) chars.length - 1 else it }
                withStyle(SpanStyle(color = palette.string)) { append(chars.substring(i, (end + 1).coerceAtMost(chars.length))) }
                i = end + 1
                continue
            }
            if (language == "xml" && chars[i] == '<') {
                val end = chars.indexOf('>', i).let { if (it < 0) chars.length - 1 else it }
                withStyle(SpanStyle(color = palette.keyword)) { append(chars.substring(i, (end + 1).coerceAtMost(chars.length))) }
                i = end + 1
                continue
            }
            val word = chars.drop(i).takeWhile { it.isLetter() || it == '-' || it == '.' || it == '_' }
            if (word.isNotEmpty() && (word in keywords || (language == "xml" && word.startsWith("android:")))) {
                withStyle(SpanStyle(color = palette.keyword)) { append(word) }
                i += word.length
            } else {
                append(chars[i])
                i++
            }
        }
    }
}

@Composable
fun StringsBody(
    locales: List<String>,
    locale: String,
    rows: List<StringRowUi>,
    newLocale: String,
    onLocale: (String) -> Unit,
    onValue: (Int, String) -> Unit,
    onNewLocale: (String) -> Unit,
    onAddLocale: () -> Unit,
    onSave: () -> Unit,
    embedded: Boolean = false,
) {
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        if (!embedded) ScreenHeader("Strings", locale) { PrimaryButton("Save", onClick = onSave) }
        else Row(Modifier.padding(horizontal = gutter, vertical = Space.x2), horizontalArrangement = Arrangement.End) { PrimaryButton("Save", onClick = onSave) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            Row(Modifier.padding(top = Space.x4), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                locales.forEach { key -> Choice(key, key == locale) { onLocale(key) } }
            }
            if (rows.isEmpty()) {
                EmptyState("No strings in this locale", "Add a locale or open a decoded project.", Icons.Outlined.Description)
            } else {
                rows.forEachIndexed { index, row ->
                    Text(row.name, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Space.x4))
                    Field(row.value, { onValue(index, it) }, "Value", Modifier.padding(top = Space.x1), singleLine = false)
                }
            }
            SectionLabel("Locale")
            Field(newLocale, onNewLocale, "New locale, such as fr")
            QuietButton("Add locale", Modifier.padding(top = Space.x3), onAddLocale)
        }
    }
}

@Composable
fun ManifestBody(
    groups: List<Pair<String, List<String>>>,
    permissionCount: Int,
    draft: String,
    onDraft: (String) -> Unit,
    onRemove: (String, String) -> Unit,
    onAdd: () -> Unit,
    embedded: Boolean = false,
    onRecover: (() -> Unit)? = null,
    onOpenXml: (() -> Unit)? = null,
) {
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        if (!embedded) ScreenHeader("Manifest", "$permissionCount permissions")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            if (onRecover != null || onOpenXml != null) {
                FlowRow(Modifier.padding(top = Space.x2), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    if (onRecover != null) QuietButton("Recover manifest", onClick = onRecover)
                    if (onOpenXml != null) QuietButton("Open XML", onClick = onOpenXml)
                }
            }
            groups.forEach { (tag, items) ->
                SectionLabel(tag)
                if (items.isEmpty()) {
                    Text("None declared.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Panel {
                        items.forEachIndexed { index, item ->
                            if (index > 0) Hairline()
                            QuietRow(item.substringAfterLast('.'), item, Icons.Outlined.AccountTree, trailing = "Remove", onClick = { onRemove(tag, item) })
                        }
                    }
                }
            }
            SectionLabel("Add an activity")
            Field(draft, onDraft, "Class name")
            QuietButton("Add activity", Modifier.padding(top = Space.x3), onAdd)
        }
    }
}

@Composable
fun AnalyzerBody(ui: AnalyzerUi, onChoose: () -> Unit) {
    val gutter = pageGutter()
    val wide = rememberWidthClass() == WidthClass.Expanded
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Analyzer", "Static report") { QuietButton("Choose package", onClick = onChoose) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            Row(Modifier.padding(top = Space.x5), verticalAlignment = Alignment.Bottom) {
                Text(ui.risk.toString(), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                Text(" risk", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = Space.x2, bottom = 6.dp))
            }
            Text(ui.title, style = MaterialTheme.typography.titleMedium.copy(fontFamily = Mono), modifier = Modifier.padding(top = Space.x2))
            Text(ui.schemes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(ui.cert, style = CodeStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Space.x2))
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x6)) {
                    Column(Modifier.weight(1f)) {
                        SectionLabel("Permission weight")
                        Panel { Column(Modifier.padding(Space.x4)) { BarChart(ui.permissions) } }
                    }
                    Column(Modifier.weight(1f)) { AnalyzerNotes(ui) }
                }
            } else {
                SectionLabel("Permission weight")
                Panel { Column(Modifier.padding(Space.x4)) { BarChart(ui.permissions) } }
                AnalyzerNotes(ui)
            }
        }
    }
}

@Composable
private fun AnalyzerNotes(ui: AnalyzerUi) {
    SectionLabel("ABIs")
    ui.abis.forEach { Text(it, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono)) }
    SectionLabel("Trackers")
    Text(ui.trackers, style = MaterialTheme.typography.bodyMedium)
    SectionLabel("Secrets")
    Text(ui.secrets, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono), color = MaterialTheme.colorScheme.onSurfaceVariant)
    SectionLabel("Network")
    Text(ui.network, style = MaterialTheme.typography.bodyMedium)
    Text(ui.components, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Space.x2))
}

@Composable
fun PatchBody(
    recipes: List<PatchRow>,
    name: String,
    onName: (String) -> Unit,
    glob: String,
    onGlob: (String) -> Unit,
    find: String,
    onFind: (String) -> Unit,
    replace: String,
    onReplace: (String) -> Unit,
    message: String,
    onSave: () -> Unit,
    onApply: (Int) -> Unit,
) {
    val gutter = pageGutter()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Patch recipes", "Find and replace in the open project")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x8)) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Space.x4))
            SectionLabel("Saved")
            if (recipes.isEmpty()) {
                Panel { EmptyState("No recipes", "A recipe is a file match, a find string, and a replacement. Nothing is applied until you run it.", Icons.Outlined.Code) }
            } else {
                Panel {
                    recipes.forEachIndexed { index, recipe ->
                        if (index > 0) Hairline()
                        QuietRow(recipe.name, recipe.detail, Icons.Outlined.Code, trailing = "Run", onClick = { onApply(index) })
                    }
                }
            }
            SectionLabel("New recipe")
            Field(name, onName, "Name")
            Field(glob, onGlob, "File match", Modifier.padding(top = Space.x3))
            Field(find, onFind, "Find", Modifier.padding(top = Space.x3), singleLine = false)
            Field(replace, onReplace, "Replace", Modifier.padding(top = Space.x3), singleLine = false)
            PrimaryButton("Save recipe", Modifier.padding(top = Space.x4), onClick = onSave)
        }
    }
}

@Composable
fun ChatBody(
    titled: Boolean,
    model: String,
    hasKey: Boolean,
    busy: Boolean,
    error: String?,
    messages: List<ChatMessage>,
    proposal: ProposalUi?,
    input: String,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onSuggest: (String) -> Unit,
    onApply: () -> Unit,
    onDismissProposal: () -> Unit,
    onStop: () -> Unit = {},
    canSend: Boolean = true,
    applying: Boolean = false,
    projectName: String? = null,
    onBack: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
    phase: String? = null,
    proposalCount: Int = if (proposal == null) 0 else 1,
    onOpenProposal: (() -> Unit)? = null,
    extra: @Composable () -> Unit = {},
) {
    val gutter = pageGutter()
    val focus = LocalFocusManager.current
    val history = rememberLazyListState()
    val showWelcome = messages.isEmpty() && proposal == null
    val hasStatus = busy || applying || error != null
    val entries = messages.size + (if (showWelcome) 1 else 0) +
        (if (proposal != null) 1 else 0) + (if (hasStatus) 1 else 0)
    LaunchedEffect(entries) {
        if (entries > 0) history.scrollToItem(entries - 1)
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Assistant", listOfNotNull(projectName, model).joinToString("  ·  "), onBack = onBack)
        extra()
        Column(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 800.dp).fillMaxWidth().weight(1f)
                .padding(horizontal = gutter),
        ) {
            LazyColumn(
                state = history, modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = Space.x3),
                verticalArrangement = Arrangement.spacedBy(Space.x3),
            ) {
                if (showWelcome) item {
                    Panel {
                        Column(Modifier.padding(Space.x4), verticalArrangement = Arrangement.spacedBy(Space.x3)) {
                            Text(if (titled) "Work on this project" else "How can I help?", style = MaterialTheme.typography.titleLarge)
                            Text(
                                if (!hasKey) "Add an NVIDIA API key in Settings to get started."
                                else if (titled) "Ask about the project or request a code edit to review."
                                else "Ask a coding question. Open a project to request edits to its files.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (!hasKey && onSettings != null) PrimaryButton("Open Settings", onClick = onSettings)
                            if (titled && hasKey && canSend) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                                    listOf("Explain this APK", "Review code", "Suggest an edit").forEach { label ->
                                        Choice(label, false) { focus.clearFocus(); onSuggest(label) }
                                    }
                                }
                            }
                        }
                    }
                }
                items(messages) { message ->
                    val user = message.role == "user"
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = if (user) Alignment.End else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(Space.x1),
                    ) {
                        Text(if (user) "You" else "Assistant", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        androidx.compose.material3.Surface(
                            modifier = Modifier.widthIn(max = 620.dp),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            color = if (user) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (user) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        ) {
                            SelectionContainer {
                                Column(Modifier.padding(Space.x3), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                                    message.text.split("```").forEachIndexed { index, part ->
                                        if (part.isNotBlank()) {
                                            if (index % 2 == 0) Text(part.trim(), style = MaterialTheme.typography.bodyMedium)
                                            else {
                                                val language = part.substringBefore('\n').trim()
                                                val code = if (language.matches(Regex("[A-Za-z0-9_+.-]{1,24}"))) part.substringAfter('\n', "") else part
                                                MonoBlock(code.trimEnd())
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                proposal?.let { edit -> item {
                    Panel {
                        Column(Modifier.padding(Space.x4), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                            Text(if (proposalCount > 1) "Review proposed change · $proposalCount pending" else "Review proposed change",
                                style = MaterialTheme.typography.titleMedium)
                            Text(edit.title, style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                                PrimaryButton("Apply change", enabled = !busy && !applying, onClick = onApply)
                                if (onOpenProposal != null && !applying) QuietButton("Open file", onClick = onOpenProposal)
                                if (!applying) QuietButton("Dismiss", onClick = onDismissProposal)
                            }
                            SelectionContainer { MonoBlock(edit.diff) }
                        }
                    }
                } }
                if (hasStatus) item {
                    if (applying || busy) LoadingLine(if (applying) "Applying change" else phase ?: "Assistant is working")
                    error?.let {
                        Panel {
                            Column(Modifier.padding(Space.x3), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                if (onRetry != null) QuietButton("Retry", onClick = onRetry)
                            }
                        }
                    }
                }
            }
            Hairline()
            Row(
                Modifier.fillMaxWidth().padding(vertical = Space.x2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.x2),
            ) {
                Field(input, onInput, "Message", Modifier.weight(1f), singleLine = false, maxLines = 4)
                if (busy) QuietButton("Stop", onClick = onStop)
                else PrimaryButton("Send", enabled = hasKey && canSend && input.isNotBlank()) {
                    focus.clearFocus()
                    onSend()
                }
            }
        }
    }
}

@Composable
fun SettingsBody(
    version: String,
    theme: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    dynamic: Boolean,
    onDynamic: (Boolean) -> Unit,
    lineNumbers: Boolean,
    onLines: (Boolean) -> Unit,
    wrap: Boolean,
    onWrap: (Boolean) -> Unit,
    fontSize: Float,
    onFont: (Float) -> Unit,
    keyStatus: String,
    onGenerate: () -> Unit,
    onImport: () -> Unit,
    releaseSource: String,
    periodic: Boolean,
    onPeriodic: (Boolean) -> Unit,
    onCheck: () -> Unit,
    accessStatus: String,
    onShizuku: () -> Unit,
    onRoot: () -> Unit,
    keySet: Boolean,
    apiKey: String,
    onApiKey: (String) -> Unit,
    onSaveKey: () -> Unit,
    onClearKey: () -> Unit,
    models: List<String>,
    model: String,
    onModel: (String) -> Unit,
    temperature: Float,
    onTemperature: (Float) -> Unit,
    maxTokens: Int,
    onMaxTokens: (Int) -> Unit,
    crash: Boolean,
    onCrash: (Boolean) -> Unit,
    analytics: Boolean,
    onAnalytics: (Boolean) -> Unit,
    firebaseNote: String,
    notice: String? = null,
) {
    val gutter = pageGutter()
    val themes = listOf(ThemeMode.System, ThemeMode.Light, ThemeMode.Dark)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("Settings", version)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = Space.x12)) {
                SectionLabel("Appearance")
                Segmented(themes.map { it.name to (theme == it) }) { name ->
                    onTheme(ThemeMode.valueOf(name))
                }
                Panel(Modifier.padding(top = Space.x3)) { ToggleRow("Dynamic color", dynamic, onDynamic) }
                SectionLabel("Editor")
                Panel {
                    ToggleRow("Line numbers", lineNumbers, onLines)
                    Hairline()
                    ToggleRow("Word wrap", wrap, onWrap)
                }
                Text("Type size ${fontSize.toInt()}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Space.x3))
                androidx.compose.material3.Slider(
                    value = fontSize,
                    onValueChange = onFont,
                    valueRange = 11f..22f,
                    steps = 10,
                )
                SectionLabel("Updates")
                Text(releaseSource, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = Space.x3), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    QuietButton("Check now", onClick = onCheck)
                }
                Panel(Modifier.padding(top = Space.x3)) { ToggleRow("Daily check", periodic, onPeriodic) }
                SectionLabel("Signing key")
                Text(keyStatus, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = Space.x3), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    QuietButton("Generate key", onClick = onGenerate)
                    QuietButton("Import key", onClick = onImport)
                }
                SectionLabel("Access")
                Text(accessStatus, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = Space.x3), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    QuietButton("Request Shizuku", onClick = onShizuku)
                    QuietButton("Request root", onClick = onRoot)
                }
                SectionLabel("NVIDIA")
                Text(
                    if (keySet) "Key saved" else "No key set",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Field(apiKey, onApiKey, "API key", Modifier.padding(top = Space.x3), masked = true)
                Row(Modifier.padding(top = Space.x3), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    PrimaryButton("Save", onClick = onSaveKey)
                    QuietButton("Clear key", onClick = onClearKey)
                }
                Text("Model", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Space.x4))
                Column(Modifier.padding(top = Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                    models.forEach { id ->
                        Choice(id.substringAfterLast('/'), model == id) { onModel(id) }
                    }
                }
                Text("Temperature ${"%.1f".format(temperature)}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Space.x4))
                androidx.compose.material3.Slider(
                    value = temperature,
                    onValueChange = onTemperature,
                    valueRange = 0f..1.5f,
                    steps = 14,
                )
                Text("Max tokens $maxTokens", style = MaterialTheme.typography.bodyMedium)
                androidx.compose.material3.Slider(
                    value = maxTokens.toFloat(),
                    onValueChange = { onMaxTokens(it.toInt()) },
                    valueRange = 256f..8192f,
                    steps = 30,
                )
                SectionLabel("Diagnostics")
                Text(firebaseNote, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Panel(Modifier.padding(top = Space.x3)) {
                    ToggleRow("Send crash reports", crash, onCrash)
                    Hairline()
                    ToggleRow("Usage analytics", analytics, onAnalytics)
                }
            }
        }
        if (!notice.isNullOrBlank()) {
            androidx.compose.material3.Snackbar(
                modifier = Modifier.align(Alignment.BottomCenter).padding(Space.x4),
            ) { Text(notice) }
        }
    }
}

@Composable
fun UpdateOverlay(tag: String, notes: String, onInstall: () -> Unit, onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        com.apkeditor.ui.OverlayCard(
            title = "Update $tag",
            body = notes,
            confirm = "Download and install",
            onConfirm = onInstall,
            onDismiss = onDismiss,
        )
    }
}
