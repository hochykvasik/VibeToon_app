package com.vibetoon.ui.shell

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.domain.project.BlendMode
import com.vibetoon.domain.project.CelLayer
import com.vibetoon.domain.project.CelStack
import com.vibetoon.ui.MainViewModel
import com.vibetoon.ui.i18n.L
import com.vibetoon.ui.i18n.Text

/**
 * 0.9.0 (Блок 2): 3-я вкладка правой панели «Кадр» - слои выбранного кадра покадрового слоя.
 * Показывается только при активном покадровом слое и валидном кадре (см. MainViewModel.celPanel).
 * Слой 0 - рисунок кадра: его можно скрыть, сменить режим и непрозрачность, но не удалить и не переместить.
 */
@Composable
fun CelLayersTab(vm: MainViewModel, cel: MainViewModel.CelPanelState) {
    val playing by vm.playing.collectAsState()
    val picked by vm.celSelection.collectAsState()
    val live = cel.layers.mapTo(HashSet()) { it.id }
    val chosen = picked.filterTo(HashSet()) { it in live && it != CelStack.BASE_ID }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Слои кадра", fontSize = 13.sp, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { vm.celAddLayer() }, enabled = !playing) {
                Text("+ Слой на кадр", fontSize = 12.sp)
            }
        }
        if (cel.sharedLayers.isNotEmpty()) {
            Text("Общие слои трека", fontSize = 12.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.primary)
            Text("Они применяются к каждому кадру, локальные слои имеют приоритет", fontSize = 11.sp)
            for (shared in cel.sharedLayers) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                IconButton(onClick = { vm.celSetSharedLayer(shared.id, visible = !shared.visible) }, enabled = !playing, modifier = Modifier.size(32.dp)) {
                    Icon(if (shared.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff, L("Видимость"), Modifier.size(18.dp))
                }
                Text(shared.name.ifEmpty { "Track ${shared.id}" }, fontSize = 12.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.celRemoveSharedLayer(shared.id) }, enabled = !playing, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Delete, L("Удалить"), Modifier.size(18.dp)) }
            }
        }
        OutlinedButton(onClick = { vm.celAddSharedLayer() }, enabled = !playing) { Text("+ Общий слой трека", fontSize = 12.sp) }
        if (chosen.isNotEmpty()) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { vm.celRemoveLayers(chosen); vm.clearCelSelection() }, enabled = !playing) {
                    Text(com.vibetoon.ui.i18n.L("Удалить выбранные") + " (${chosen.size})", fontSize = 12.sp)
                }
                TextButton(onClick = { vm.clearCelSelection() }) {
                    Text(com.vibetoon.ui.i18n.L("Снять выделение"), fontSize = 12.sp)
                }
            }
        }
        // сверху - верхний слой, как в панели слоёв
        for ((idx, l) in cel.layers.withIndex().reversed()) CelLayerRow(
            vm, l, canUp = idx < cel.layers.lastIndex, canDown = idx > 1, playing = playing,
            checked = l.id in chosen,
            onCheck = { on -> vm.selectCelLayer(l.id, on) }
        )
    }
}

@Composable
private fun CelLayerRow(vm: MainViewModel, l: CelLayer, canUp: Boolean, canDown: Boolean, playing: Boolean, checked: Boolean, onCheck: (Boolean) -> Unit) {
    val base = l.id == CelStack.BASE_ID
    Surface(tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                if (!base) Checkbox(checked = checked, onCheckedChange = onCheck, enabled = !playing, modifier = Modifier.size(32.dp))
                IconButton(onClick = { vm.celSetLayer(l.id, visible = !l.visible) }, enabled = !playing, modifier = Modifier.size(32.dp)) {
                    Icon(if (l.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff, L("Видимость"), Modifier.size(18.dp))
                }
                Text(if (base) "Рисунок кадра" else L("Слой") + " ${l.id}", fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (!base) {
                    IconButton(onClick = { vm.celMoveLayer(l.id, up = true) }, enabled = !playing && canUp, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.ArrowUpward, L("Выше"), Modifier.size(18.dp))
                    }
                    IconButton(onClick = { vm.celMoveLayer(l.id, up = false) }, enabled = !playing && canDown, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.ArrowDownward, L("Ниже"), Modifier.size(18.dp))
                    }
                    IconButton(onClick = { vm.celRemoveLayer(l.id) }, enabled = !playing, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Delete, L("Удалить"), Modifier.size(18.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                for (mode in 0 until BlendMode.COUNT) {
                    FilterChip(
                        selected = l.blend == mode,
                        onClick = { vm.celSetLayer(l.id, blend = mode) },
                        enabled = !playing,
                        label = { Text(BlendMode.NAMES[mode], fontSize = 11.sp) },
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Непрозрачность", fontSize = 12.sp, modifier = Modifier.width(96.dp))
                Slider(
                    value = l.opacity,
                    onValueChange = { vm.celSetLayer(l.id, opacity = it) },
                    enabled = !playing,
                    modifier = Modifier.weight(1f)
                )
                Text("${(l.opacity * 100f).toInt()}%", fontSize = 12.sp, modifier = Modifier.width(44.dp))
            }
            if (!base) {
                OutlinedButton(onClick = { vm.celSetLayer(l.id, clip = !l.clip) }, enabled = !playing) {
                    Text(if (l.clip) "Обтравка: вкл" else "Обтравка: выкл", fontSize = 12.sp)
                }
            }
        }
    }
}
