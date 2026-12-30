package com.vibetoon.ui.projects

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.domain.element.MainTabs
import com.vibetoon.domain.project.ProjectListMath
import com.vibetoon.domain.project.ProjectSort
import com.vibetoon.ui.i18n.L
import com.vibetoon.ui.i18n.Text
import com.vibetoon.ui.motion.DropdownMenu

// Усиливаем контраст акцента для небольшого текста.
@Composable
internal fun galleryInk(): Color {
    val colors = MaterialTheme.colorScheme
    return if (colors.background.luminance() > 0.5f) lerp(colors.primary, Color.Black, 0.29f)
    else lerp(colors.primary, Color.White, 0.16f)
}

@Composable
internal fun galleryButtonInk(): Color = if (MaterialTheme.colorScheme.primary.luminance() > 0.179f) Color.Black else Color.White

@Composable
internal fun GalleryButton(label: String, onClick: () -> Unit, primary: Boolean = true,
                           icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    val colors = MaterialTheme.colorScheme
    val backgroundColor = if (primary) colors.primary else colors.surfaceVariant
    val ink = if (!primary) colors.onSurface else galleryButtonInk()
    Button(onClick, shape = RoundedCornerShape(12.dp), modifier = Modifier.heightIn(min = 46.dp),
        colors = ButtonDefaults.buttonColors(containerColor = backgroundColor, contentColor = ink),
        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 10.dp)) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun MainTabRow(tab: Int, learning: Boolean, onTab: (Int) -> Unit,
                        onLearn: () -> Unit, settings: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 740.dp
            val short = maxHeight < 470.dp
            val barHeight = if (short) 48.dp else 66.dp
            Column {
                Row(Modifier.fillMaxWidth().height(if (compact) 50.dp else barHeight).padding(horizontal = if (compact) 12.dp else 40.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    GalleryBrand(compact, short)
                    if (!compact || short) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { GalleryTabs(tab, learning, onTab, onLearn, compact, barHeight) }
                    settings()
                }
                if (compact && !short) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { GalleryTabs(tab, learning, onTab, onLearn, compact, barHeight) }
                HorizontalDivider(color = colors.outline.copy(alpha = 0.18f))
            }
        }
    }
}

@Composable
private fun GalleryBrand(compact: Boolean, short: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(36.dp, 32.dp)) {
            withTransform({ scale(size.width / 48, size.height / 42, Offset.Zero) }) {
                drawPath(Path().apply { moveTo(1f,3f); lineTo(14f,3f); lineTo(26f,25f); lineTo(18f,39f); close() }, colors.primary)
                drawPath(Path().apply { moveTo(17f,38f); lineTo(34f,3f); lineTo(46f,3f); lineTo(29f,38f); close() }, lerp(colors.primary, Color.White, 0.38f))
                drawPath(Path().apply { moveTo(19f,3f); lineTo(29f,8f); lineTo(19f,14f); close() }, colors.onSurface)
            }
        }
        if (!compact || !short) Text("VibeToon", fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.7).sp)
    }
}

@Composable
private fun GalleryTabs(
    tab: Int,
    learning: Boolean,
    onTab: (Int) -> Unit,
    onLearn: () -> Unit,
    compact: Boolean,
    barHeight: Dp
) {
    val colors = MaterialTheme.colorScheme
    val ink = galleryInk()
    Row(Modifier.height(if (compact) 48.dp else barHeight).selectableGroup().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 12.dp)) {
        val labels = listOf("Проекты", "Элементы", "Обучение")
        val icons = listOf(Icons.Outlined.GridView, Icons.Outlined.Layers, Icons.Outlined.School)
        labels.forEachIndexed { i, label ->
            val active = if (learning) i == 2 else tab == i
            val tint = if (active) ink else colors.onSurfaceVariant
            Box(Modifier.fillMaxHeight().drawBehind {
                if (active) drawLine(colors.primary, Offset(0f, size.height), Offset(size.width, size.height), 6.dp.toPx())
            }.selectable(active, role = Role.Tab) {
                if (i == 2) onLearn() else onTab(if (i == 0) MainTabs.PROJECTS else MainTabs.ELEMENTS)
            }, contentAlignment = Alignment.Center) {
                Row(Modifier.padding(horizontal = if (compact) 9.dp else 13.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!compact) Icon(icons[i], null, Modifier.size(21.dp), tint = tint)
                    Text(label, fontSize = if (compact) 14.sp else 15.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, color = tint)
                }
            }
        }
    }
}

@Composable
internal fun GallerySearch(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "Поиск проектов") {
    val colors = MaterialTheme.colorScheme
    BasicTextField(query, onQuery, modifier = modifier, singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
        decorationBox = { field ->
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, L("Поиск"), Modifier.size(22.dp), tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(start = 10.dp)) {
                    if (query.isEmpty()) Text(hint, fontSize = 14.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Default.Close, L("Закрыть")) }
            }
        })
}

@Composable
internal fun GallerySort(sort: ProjectSort, onSort: (ProjectSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = when (sort) {
        ProjectSort.DATE -> "Сначала новые"
        ProjectSort.DATE_OLD -> "Сначала старые"
        else -> ProjectListMath.sortLabel(sort)
    }
    Box {
        Row(Modifier.heightIn(min = 48.dp).clickable { expanded = true }.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.Sort, L("Сортировка"), Modifier.size(21.dp))
            Text(label, Modifier.padding(start = 8.dp).widthIn(max = 190.dp), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded, { expanded = false }, modifier = Modifier.widthIn(min = 240.dp, max = 300.dp)) {
            com.vibetoon.ui.shell.StudioMenuHeading("Сортировка")
            for (s in ProjectSort.values()) {
                if (s == ProjectSort.SIZE || s == ProjectSort.MANUAL) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                val icon = when (s) {
                    ProjectSort.DATE, ProjectSort.DATE_OLD -> Icons.Default.Schedule
                    ProjectSort.NAME -> Icons.Default.SortByAlpha
                    ProjectSort.SIZE, ProjectSort.SIZE_SMALL -> Icons.Default.Storage
                    ProjectSort.MANUAL -> Icons.Default.DragIndicator
                }
                com.vibetoon.ui.shell.StudioMenuItem(ProjectListMath.sortLabel(s), icon = icon, selected = s == sort) {
                    expanded = false; onSort(s)
                }
            }
        }
    }
}

@Composable
internal fun LessonBanner(onStart: () -> Unit, onHide: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val light = colors.background.luminance() > 0.5f
    val backgroundColor = lerp(colors.surface, colors.primary, if (light) 0.12f else 0.16f)
    val gradientEnd = lerp(colors.surface, colors.primary, if (light) 0.33f else 0.43f)
    val ink = galleryInk()
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(backgroundColor)) {
        val stacked = maxWidth < 560.dp
        val art = if (stacked) Modifier.fillMaxWidth().height(95.dp).align(Alignment.BottomCenter)
            else Modifier.matchParentSize().padding(start = maxWidth * 0.40f)
        LessonBannerArtwork(art.background(Brush.horizontalGradient(listOf(backgroundColor, gradientEnd))), light, ink)
        Column(Modifier.padding(start = 22.dp, top = 17.dp, end = if (stacked) 44.dp else maxWidth * 0.6f,
            bottom = if (stacked) 95.dp else 8.dp)) {
            Text(WELCOME_TOUR.title, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            Text(WELCOME_TOUR.subtitle, Modifier.padding(top = 4.dp), fontSize = 14.sp, color = colors.onSurfaceVariant)
            Row(Modifier.heightIn(min = 48.dp).clickable(onClick = onStart), verticalAlignment = Alignment.CenterVertically) {
                Text("Начать урок", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ink)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(start = 8.dp).size(18.dp), tint = ink)
            }
        }
        if (onHide != null) IconButton(onHide, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Default.Close, L("Скрыть"), Modifier.size(19.dp)) }
    }
}

@Composable
private fun LessonBannerArtwork(modifier: Modifier, light: Boolean, ink: Color) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        val accent = if (light) ink else lerp(colors.primary, Color.White, 0.56f)
        val unit = minOf(size.width / 720, size.height / 160)
        withTransform({
            translate((size.width - 720 * unit) / 2, size.height - 160 * unit)
            scale(unit, unit, Offset.Zero)
        }) {
            drawPath(Path().apply {
                moveTo(0f,160f); cubicTo(340f,160f,260f,47f,460f,111f)
                cubicTo(600f,163f,650f,41f,850f,55f); lineTo(850f,160f); close()
            }, colors.primary.copy(alpha = 0.34f))
            drawPath(Path().apply {
                moveTo(180f,160f); cubicTo(410f,78f,470f,188f,680f,100f)
                lineTo(850f,60f); lineTo(850f,160f); close()
            }, colors.primary.copy(alpha = 0.38f))
            drawPath(Path().apply {
                moveTo(64f,121f); quadraticTo(161f,-55f,276f,137f)
                quadraticTo(425f,-65f,568f,137f); quadraticTo(635f,37f,750f,100f)
            }, accent, style = Stroke(2.4f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f,7f))))
            drawCircle(accent.copy(alpha = 0.21f), 10f, Offset(152f,38f))
            drawCircle(accent.copy(alpha = 0.32f), 13f, Offset(205f,53f))
            drawCircle(accent.copy(alpha = 0.43f), 16f, Offset(245f,91f))
            drawOval(accent.copy(alpha = 0.45f), Offset(252f,125f), androidx.compose.ui.geometry.Size(48f,20f))
            drawCircle(accent.copy(alpha = 0.51f), 19f, Offset(319f,87f))
            drawCircle(accent.copy(alpha = 0.64f), 21f, Offset(364f,53f))
            drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFCF86), Color(0xFFFF786D)), 12f, 64f), 26f, Offset(426f,38f))
            drawPath(Path().apply {
                moveTo(401f,41f); quadraticTo(429f,45f,447f,23f)
                moveTo(415f,15f); quadraticTo(441f,34f,434f,62f)
            }, Color(0xFFAD4C50), style = Stroke(2.8f))
            for ((x, y) in listOf(86f to 37f, 528f to 54f, 603f to 24f)) {
                drawPath(Path().apply {
                    moveTo(x,y-10); lineTo(x+3,y-3); lineTo(x+10,y); lineTo(x+3,y+3)
                    lineTo(x,y+10); lineTo(x-3,y+3); lineTo(x-10,y); lineTo(x-3,y-3); close()
                }, accent)
            }
        }
    }
}
