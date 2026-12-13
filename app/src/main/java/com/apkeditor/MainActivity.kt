package com.apkeditor

import android.content.Intent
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
import kotlinx.coroutines.flow.first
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
    val openApk = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val file = copyUri(context, uri)
            nav.navigate("quick?path=${Uri.encode(file.absolutePath)}")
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
                    onChoose = { openApk.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "application/octet-stream", "*/*")) },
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
                EditorScreen(entry.arguments?.getString("id").orEmpty(), Uri.decode(entry.arguments?.getString("path").orEmpty()), settings)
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
                ChatScreen(project, Uri.decode(entry.arguments?.getString("file").orEmpty())) { nav.navigate("job/$it") }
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
    val name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "imported.apk" } ?: "imported.apk"
    val dest = File(context.graph().importDir, "${System.currentTimeMillis()}-$name")
    context.contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { input.copyTo(it) } }
    return dest
}

@Composable
private fun JobScreen(entryId: String, onProject: (String) -> Unit) {
    com.apkeditor.ui.screens.JobScreen(entryId, onProject)
}
