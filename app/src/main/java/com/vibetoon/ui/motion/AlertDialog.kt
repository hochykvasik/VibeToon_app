package com.vibetoon.ui.motion

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vibetoon.ui.shell.*

/** Common appearance for confirmations, rename forms and other small application dialogs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(22.dp),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    iconContentColor: Color = MaterialTheme.colorScheme.primary,
    titleContentColor: Color = MaterialTheme.colorScheme.onSurface,
    textContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    tonalElevation: Dp = 0.dp,
    properties: DialogProperties = DialogProperties()
) {
    Dialog(onDismissRequest, properties = DialogProperties(
        dismissOnBackPress = properties.dismissOnBackPress,
        dismissOnClickOutside = properties.dismissOnClickOutside,
        securePolicy = properties.securePolicy,
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        FullWindowDialogSetup()
        val glass = rememberGlassSpec()
        GlassWindowSetup(glass)
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .clickable(remember { MutableInteractionSource() }, indication = null, enabled = properties.dismissOnClickOutside, onClick = onDismissRequest)
                .windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            StudioDialogSurface(
                modifier = Modifier.widthIn(max = minOf(560.dp, maxWidth)).fillMaxWidth().heightIn(max = maxHeight)
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}.then(modifier.motionAppear()),
                title = title,
                icon = icon?.let { { androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides iconContentColor) { it() } } },
                onClose = if (properties.dismissOnBackPress || properties.dismissOnClickOutside) onDismissRequest else null,
                shape = shape,
                containerColor = if (containerColor == MaterialTheme.colorScheme.surface) containerColor.copy(alpha = maxOf(0.97f, glass.fillAlpha)) else containerColor,
                titleColor = titleContentColor, textColor = textContentColor, tonalElevation = tonalElevation,
                footer = {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        dismissButton?.invoke()
                        Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp)) { confirmButton() }
                    }
                }
            ) { Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { text?.invoke() } }
        }
        GlassNoticeHost()
    }
}
