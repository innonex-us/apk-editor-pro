package com.apkeditor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val commands = listOf(
    "home" to "Home",
    "apps" to "Installed apps",
    "projects" to "Projects",
    "tools" to "Tools",
    "settings" to "Settings",
    "assistant?project=&file=" to "Assistant",
    "file" to "Open a package file",
)

@Composable
fun CommandPalette(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = commands.filter { it.second.contains(query, true) || it.first.contains(query, true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search") })
                shown.forEach { (route, label) ->
                    Text(
                        label,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(route) }.padding(vertical = 12.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Hairline()
                }
            }
        },
        confirmButton = {},
    )
}
