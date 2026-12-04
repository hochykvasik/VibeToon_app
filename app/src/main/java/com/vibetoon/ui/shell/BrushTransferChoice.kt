package com.vibetoon.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.ui.i18n.Text

/**
 * 0.5.6 (дополнение): «Импорт» и «Экспорт» кистей - и в конструкторе, и в меню ⋮ кистей - сначала спрашивают способ:
 * файл .vtbrush или QR-код. [onFile]/[onAll]/[onQr] = null - способ сейчас недоступен (кнопка серая, [disabledHint]).
 */
@Composable
fun BrushImportChoiceDialog(onFile: () -> Unit, onQr: () -> Unit, onDismiss: () -> Unit) {
    com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Импорт кистей") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceButton(Icons.Default.FileOpen, "Из файла (.vtbrush)") { onDismiss(); onFile() }
                ChoiceButton(Icons.Default.QrCodeScanner, "Из QR-кода (Картинка)") { onDismiss(); onQr() }
                Text("Кисти добавляются к своим, существующие не меняются", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Отмена") } }
    )
}

@Composable
fun BrushExportChoiceDialog(onFile: (() -> Unit)?, onAll: (() -> Unit)?, onQr: (() -> Unit)?, onDismiss: () -> Unit, disabledHint: String? = null) {
    com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Экспорт кистей") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceButton(Icons.Default.Save, "В файл (.vtbrush)", enabled = onFile != null) { onDismiss(); onFile?.invoke() }
                if (onAll != null) ChoiceButton(Icons.Default.Folder, "Все свои кисти в файл (.vtbrush)") { onDismiss(); onAll() }
                ChoiceButton(Icons.Default.QrCode2, "В QR-код", enabled = onQr != null) { onDismiss(); onQr?.invoke() }
                if (disabledHint != null && (onFile == null || onQr == null)) Text(disabledHint, fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun ChoiceButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth(), enabled = enabled) {
        Icon(icon, null, modifier = Modifier.padding(end = 8.dp))
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}
