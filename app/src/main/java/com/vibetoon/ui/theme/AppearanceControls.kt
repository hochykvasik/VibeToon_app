package com.vibetoon.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.ui.i18n.Text

/** Выбор языка, темы и акцентного цвета: один и тот же блок в онбординге и во вкладке «Внешний вид» настроек. */
@Composable
fun AppearanceControls(s: AppSettings) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Язык", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(88.dp))
            // 0.4.2: + упрощённый китайский; названия языков - на самих языках (не переводятся), строка прокручивается
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((code, title) in com.vibetoon.domain.settings.AppLanguage.SUPPORTED)
                    FilterChip(selected = s.effectiveLang == code, onClick = { s.lang = code; s.save() }, label = { androidx.compose.material3.Text(title, maxLines = 1, softWrap = false) })
            }
        }
        val colors = MaterialTheme.colorScheme
        val segment = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
        Text("Тема", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.fillMaxWidth().clip(segment).background(colors.background).padding(4.dp).selectableGroup()) {
            for ((code, title) in listOf("light" to "Светлая", "dark" to "Тёмная", "system" to "Системная")) {
                val active = s.theme == code
                Box(Modifier.weight(1f).clip(segment).background(if (active) colors.surfaceVariant else Color.Transparent)
                    .selectable(active, role = Role.RadioButton) { s.theme = code; s.save() }
                    .heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                    Text(title, fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) colors.onSurface else colors.onSurfaceVariant)
                }
            }
        }
        Text("Акцентный цвет", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 380.dp) 4 else 2
            Column(Modifier.selectableGroup()) {
                ACCENTS.withIndex().chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        for ((i, accent) in row) {
                            val selected = s.accent == i
                            Column(Modifier.weight(1f).clip(segment)
                                .selectable(selected, role = Role.RadioButton) { s.accent = i; s.save() }
                                .padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(30.dp).drawBehind {
                                    if (selected) drawCircle(colors.onSurface, radius = size.minDimension / 2f + 4.dp.toPx(), style = Stroke(2.dp.toPx()))
                                }.background(accent.color, CircleShape), contentAlignment = Alignment.Center) {
                                    if (selected) Icon(Icons.Default.Check, null, Modifier.size(19.dp),
                                        tint = if (accent.color.luminance() > 0.179f) Color.Black else Color.White)
                                }
                                Text(accent.name, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}
