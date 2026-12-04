package com.vibetoon.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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

/**
 * 0.5.7: окно импорта кистей, пока импорт идёт или закончился ошибкой ([com.vibetoon.ui.MainViewModel.brushImportStatus]):
 * «Читаю…» с индикатором, затем текст ошибки здесь же - а не строкой на холсте позади окон. [onRetry] - выбрать
 * другую картинку (снова окно «Кисть из QR-кода») или другой файл.
 */
@Composable
fun BrushImportStatusDialog(status: com.vibetoon.ui.MainViewModel.BrushImportStatus, onRetry: () -> Unit, onDismiss: () -> Unit) {
    val err = status.error
    com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (status.qr) "Кисть из QR-кода" else "Импорт кистей") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (status.reading) androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 12.dp).size(22.dp), strokeWidth = 2.dp)
                    Text(if (status.qr) "Читаю QR-код с картинки…" else "Читаю файл кистей…", fontSize = 13.sp)
                }
                if (err != null) {
                    Text(err, fontSize = 13.sp, color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(10.dp))
                    if (status.qr) Text("Подойдёт QR-код кисти из VibeToon: сохранённая картинка, скриншот или снимок, код целиком в кадре", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            if (err != null) TextButton(onRetry) { Text(if (status.qr) "Другая картинка…" else "Другой файл…") }
        },
        dismissButton = { TextButton(onDismiss) { Text(if (status.reading) "Скрыть" else "Закрыть") } }
    )
}

@Composable
private fun ChoiceButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth(), enabled = enabled) {
        Icon(icon, null, modifier = Modifier.padding(end = 8.dp))
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}
