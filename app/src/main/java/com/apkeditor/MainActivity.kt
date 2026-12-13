package com.apkeditor

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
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
import com.apkeditor.ui.CommandPalette
import com.apkeditor.ui.WidthClass
import com.apkeditor.ui.screens.AppsScreen
import com.apkeditor.ui.screens.ChatScreen
import com.apkeditor.ui.screens.EditorScreen
import com.apkeditor.ui.screens.HomeScreen
import com.apkeditor.ui.screens.JobScreen
import com.apkeditor.ui.screens.ProjectScreen
import com.apkeditor.ui.screens.ProjectsScreen
import com.apkeditor.ui.screens.QuickScreen
import com.apkeditor.ui.screens.SettingsScreen
import com.apkeditor.ui.screens.ToolsScreen
import com.apkeditor.ui.theme.ApkEditorTheme
import com.apkeditor.ui.widthClassOf
import com.apkeditor.work.UpdateCenter
import kotlinx.coroutines.flow.first
import java.io.File

class MainActivity : ComponentActivity() {
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 33) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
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

private data class Dest(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val dests = listOf(
    Dest("home", "Home", Icons.Outlined.Home),
    Dest("apps", "Apps", Icons.Outlined.Apps),
    Dest("projects", "Projects", Icons.Outlined.Folder),
    Dest("tools", "Tools", Icons.Outlined.Build),
)

@Composable
private fun AppRoot(settings: SettingsSnapshot) {
    val nav = rememberNavController()
    val width = widthClassOf(LocalConfiguration.current.screenWidthDp)
    val wide = width != WidthClass.Compact
    val backStack by nav.currentBackStackEntryAsState()
    val pattern = backStack?.destination?.route.orEmpty()
    val route = when {
        pattern.startsWith("edit") || pattern.startsWith("project/") || pattern.startsWith("project{") -> "projects"
        pattern.startsWith("projects") -> "projects"
        pattern.startsWith("quick") || pattern.startsWith("apps") -> "apps"
        pattern.startsWith("tools") -> "tools"
        pattern.startsWith("settings") -> "settings"
        else -> "home"
    }
    var palette by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val openApk = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val file = copyUri(context, uri)
            nav.navigate("quick?path=${Uri.encode(file.absolutePath)}")
        }
    }
    Scaffold(
        bottomBar = {
            if (!wide) {
                NavigationBar {
                    dests.forEach { dest ->
                        NavigationBarItem(
                            selected = route == dest.route,
                            onClick = { nav.navigate(dest.route) { launchSingleTop = true } },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        androidx.compose.foundation.layout.Row(Modifier.padding(padding)) {
            if (wide) {
                NavigationRail {
                    dests.forEach { dest ->
                        NavigationRailItem(
                            selected = route == dest.route,
                            onClick = { nav.navigate(dest.route) { launchSingleTop = true } },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                        )
                    }
                    NavigationRailItem(
                        selected = route == "settings",
                        onClick = { nav.navigate("settings") },
                        icon = { Icon(Icons.Outlined.Settings, contentDescription = "Settings") },
                        label = { Text("Settings") },
                    )
                }
            }
            NavHost(
                navController = nav,
                startDestination = "home",
                modifier = Modifier.weight(1f),
            ) {
                composable("home") {
                    HomeScreen(wide, onOpenApps = { nav.navigate("apps") }, onOpenFile = {
                        openApk.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "application/octet-stream", "*/*"))
                    }, onProject = { nav.navigate("project/$it") }, onSettings = { nav.navigate("settings") }, onPalette = { palette = true }, onTools = { nav.navigate("tools") }, onAssistant = { nav.navigate("assistant?project=&file=") })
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
                composable("job/{id}") { JobScreen(entryId = it.arguments?.getString("id").orEmpty()) { id -> nav.navigate("project/$id") } }
            }
        }
    }
    if (palette) {
        CommandPalette(onDismiss = { palette = false }) { target ->
            palette = false
            when (target) {
                "file" -> openApk.launch(arrayOf("*/*"))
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
