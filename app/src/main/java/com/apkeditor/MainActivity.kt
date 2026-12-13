package com.apkeditor

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.apkeditor.core.SettingsSnapshot
import com.apkeditor.core.graph
import com.apkeditor.ui.AppScaffold
import com.apkeditor.ui.CommandPalette
import com.apkeditor.ui.rememberWidthClass
import com.apkeditor.ui.screens.AppsScreen
import com.apkeditor.ui.screens.ChatScreen
import com.apkeditor.ui.screens.EditorScreen
import com.apkeditor.ui.screens.HomeScreen
import com.apkeditor.ui.screens.ImportScreen
import com.apkeditor.ui.screens.ProjectScreen
import com.apkeditor.ui.screens.ProjectsScreen
import com.apkeditor.ui.screens.QuickScreen
import com.apkeditor.ui.screens.SettingsScreen
import com.apkeditor.ui.screens.ToolsScreen
import com.apkeditor.ui.theme.ApkEditorTheme
import com.apkeditor.work.UpdateCenter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            val context = LocalContext.current
            var settings by remember { mutableStateOf(SettingsSnapshot()) }
            LaunchedEffect(Unit) {
                context.graph().settings.flow.collect { settings = it }
            }
            LaunchedEffect(settings.periodicUpdates) {
                UpdateCenter.schedule(context, settings.periodicUpdates)
            }
            ApkEditorTheme(settings.theme, settings.dynamicColor) {
                AppRoot(settings)
            }
        }
    }
}

@Composable
private fun AppRoot(settings: SettingsSnapshot) {
    val nav = rememberNavController()
    val wide = rememberWidthClass() != com.apkeditor.ui.WidthClass.Compact
    val backStack by nav.currentBackStackEntryAsState()
    val pattern = backStack?.destination?.route.orEmpty()
    val route = when {
        pattern.startsWith("edit") || pattern.startsWith("project/") || pattern.startsWith("project{") -> "projects"
        pattern.startsWith("projects") -> "projects"
        pattern.startsWith("quick") || pattern.startsWith("apps") || pattern.startsWith("import") -> "apps"
        pattern.startsWith("tools") -> "tools"
        pattern.startsWith("settings") -> "settings"
        else -> "home"
    }
    var palette by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    val openApk = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            scope.launch {
                try {
                    val file = withContext(Dispatchers.IO) { copyUri(context, uri) }
                    nav.navigate("quick?path=${Uri.encode(file.absolutePath)}")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    context.graph().ui.show(failure.message ?: "Could not open this file.")
                } finally {
                    importing = false
                }
            }
        }
    }
    val fade = tween<Float>(180)
    val snacks = androidx.compose.runtime.remember { SnackbarHostState() }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(Unit) {
        val missing = com.apkeditor.core.Access.missing(context, com.apkeditor.core.Access.notificationPermissions())
        if (missing.isNotEmpty()) notify.launch(missing)
        context.graph().ui.messages.collect { snacks.showSnackbar(it) }
    }
    AppScaffold(selected = route, onNavigate = { dest -> nav.navigate(dest) { launchSingleTop = true } }, snackbarHostState = snacks) {
        NavHost(
            navController = nav,
            startDestination = "home",
            enterTransition = { fadeIn(fade) + slideInHorizontally(tween(220)) { it / 24 } },
            exitTransition = { fadeOut(tween(120)) },
            popEnterTransition = { fadeIn(fade) },
            popExitTransition = { fadeOut(tween(120)) + slideOutHorizontally(tween(220)) { it / 24 } },
        ) {
            composable("home") {
                HomeScreen(wide, onOpenApps = { nav.navigate("apps") }, onOpenFile = { nav.navigate("import") }, onProject = { nav.navigate("project/$it") }, onSettings = { nav.navigate("settings") }, onPalette = { palette = true }, onTools = { nav.navigate("tools") }, onAssistant = { nav.navigate("assistant?project=&file=") })
            }
            composable("import") {
                ImportScreen(
                    onChoose = { if (!importing) openApk.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "application/octet-stream", "*/*")) },
                    busy = importing,
                    onApps = { nav.navigate("apps") },
                    onOpen = { path -> nav.navigate("quick?path=${Uri.encode(path)}") },
                )
            }
            composable("apps") { AppsScreen(wide) { path -> nav.navigate("quick?path=${Uri.encode(path)}") } }
            composable("projects") { ProjectsScreen(wide) { nav.navigate("project/$it") } }
            composable("project/{id}") { entry ->
                ProjectScreen(entry.arguments?.getString("id").orEmpty(), wide, onEdit = { id, path ->
                    nav.navigate("edit/$id?path=${Uri.encode(path)}")
                }, onJob = { nav.navigate("job/$it") }, onAssistant = {
                    nav.navigate("assistant?project=${entry.arguments?.getString("id").orEmpty()}")
                })
            }
            composable(
                "edit/{id}?path={path}",
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType },
                    navArgument("path") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                EditorScreen(entry.arguments?.getString("id").orEmpty(), Uri.decode(entry.arguments?.getString("path").orEmpty()), settings, onBack = { nav.popBackStack() })
            }
            composable(
                "quick?path={path}",
                arguments = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "" }),
            ) { entry ->
                QuickScreen(Uri.decode(entry.arguments?.getString("path").orEmpty()), wide) { nav.navigate("job/$it") }
            }
            composable("tools") { ToolsScreen(wide) }
            composable(
                "assistant?project={project}&file={file}",
                arguments = listOf(
                    navArgument("project") { type = NavType.StringType; defaultValue = "" },
                    navArgument("file") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                val project = entry.arguments?.getString("project").orEmpty().ifBlank { null }
                ChatScreen(project, Uri.decode(entry.arguments?.getString("file").orEmpty()), onBack = { nav.popBackStack() }) { nav.navigate("job/$it") }
            }
            composable("settings") { SettingsScreen(settings) }
            composable("job/{id}") { com.apkeditor.ui.screens.JobScreen(entryId = it.arguments?.getString("id").orEmpty()) { id -> nav.navigate("project/$id") } }
        }
    }
    if (palette) {
        CommandPalette(onDismiss = { palette = false }) { target ->
            palette = false
            when (target) {
                "file" -> nav.navigate("import")
                "settings" -> nav.navigate("settings")
                else -> nav.navigate(target)
            }
        }
    }
}

private fun copyUri(context: android.content.Context, uri: Uri): File {
    val displayName = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()
    val name = displayName.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("[\\p{Cntrl}]"), "").ifBlank { "imported.apk" }.takeLast(120)
    val dir = context.graph().importDir
    val dest = File(dir, "${java.util.UUID.randomUUID().toString().take(8)}-$name")
    val temporary = File.createTempFile(".import-", ".tmp", dir)
    try {
        val input = context.contentResolver.openInputStream(uri) ?: error("The selected file could not be opened.")
        input.use { source -> temporary.outputStream().use { source.copyTo(it) } }
        check(temporary.length() > 0 && temporary.renameTo(dest)) { "Could not save the selected file." }
        return dest
    } finally {
        temporary.delete()
    }
}

@Composable
private fun JobScreen(entryId: String, onProject: (String) -> Unit) {
    com.apkeditor.ui.screens.JobScreen(entryId, onProject)
}
