package com.vibetoon.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.ui.i18n.L

/** Для lazy-контента и отдельных прокручиваемых областей прокруткой управляет вызывающий код. */
@Composable
internal fun StudioDialogSurface(
    modifier: Modifier = Modifier,
    title: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    scrollable: Boolean = false,
    shape: Shape = RoundedCornerShape(22.dp),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    tonalElevation: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)),
        tonalElevation = tonalElevation,
        shadowElevation = 12.dp
    ) {
        Column {
            if (title != null || icon != null || onClose != null || headerActions != null) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    if (icon != null) {
                        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) { icon() }
                    }
                    Box(Modifier.weight(1f)) {
                        CompositionLocalProvider(LocalContentColor provides titleColor) {
                            ProvideTextStyle(
                                MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 20.sp,
                                    lineHeight = 26.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            ) { title?.invoke() }
                        }
                    }
                    headerActions?.invoke(this)
                    if (onClose != null) {
                        IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Default.Close, L("Закрыть"), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f))
            }
            val bodyModifier = Modifier.weight(1f, fill = false).fillMaxWidth()
            val scrollModifier = if (scrollable) bodyModifier.verticalScroll(rememberScrollState()) else bodyModifier
            Column(
                scrollModifier.padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CompositionLocalProvider(LocalContentColor provides textColor) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) { content() }
                }
            }
            if (footer != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f))
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) { footer() }
            }
        }
    }
}
