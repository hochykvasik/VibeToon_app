package com.vibetoon.ui.motion

import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogProperties

/**
 * Спринт 31: AlertDialog Material 3 с плавным появлением (см. [motionAppear]). Подписи и поведение те же;
 * все окна приложения импортируют этот вариант вместо androidx.compose.material3.AlertDialog.
 */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    properties: DialogProperties = DialogProperties()
) {
    // 0.8.35: то же матовое стекло, что у AdaptiveDialog (одно оформление у всех окон-диалогов): система размывает фон
    // под окном (API 31+), заливка - цвет окна с плотностью стекла; заголовок и текст - контрастные цвета схемы
    val glass = com.vibetoon.ui.shell.rememberGlassSpec()
    val fill = if (containerColor == AlertDialogDefaults.containerColor) containerColor.copy(alpha = glass.fillAlpha) else containerColor
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = { com.vibetoon.ui.shell.GlassWindowSetup(glass); confirmButton() },
        modifier = modifier.motionAppear(),
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = fill,
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = tonalElevation,
        properties = properties
    )
}
