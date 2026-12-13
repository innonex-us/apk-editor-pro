package com.apkeditor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.apkeditor.ui.theme.Space

private val commands = listOf(
    "home" to "Home",
    "apps" to "Installed apps",
    "import" to "Open a package file",
    "projects" to "Projects",
    "tools" to "Tools",
    "settings" to "Settings",
    "assistant?project=&file=" to "Assistant",
)

@Composable
fun CommandPalette(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = commands.filter { it.second.contains(query, true) || it.first.contains(query, true) }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        OverlayCard(
            title = "Go to",
            body = "Search a screen.",
            confirm = "Close",
            onConfirm = onDismiss,
            onDismiss = onDismiss,
        ) {
            Field(query, { query = it }, "Search", Modifier.padding(top = Space.x4))
            Column(Modifier.padding(top = Space.x3)) {
                shown.forEach { (route, label) ->
                    Text(
                        label,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(route) }.padding(vertical = Space.x3),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Hairline()
                }
            }
        }
    }
}
