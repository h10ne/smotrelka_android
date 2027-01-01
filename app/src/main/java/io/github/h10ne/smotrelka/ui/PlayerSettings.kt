package io.github.h10ne.smotrelka.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.h10ne.smotrelka.Settings
import io.github.h10ne.smotrelka.data.Chapter
import io.github.h10ne.smotrelka.player.PlayerState

private enum class Menu { MAIN, QUALITY, SPEED, AUDIO }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSettings(state: PlayerState, settings: Settings, zoomed: Boolean, onZoom: (Boolean) -> Unit, onDismiss: () -> Unit) {
    var menu by remember { mutableStateOf(Menu.MAIN) }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            when (menu) {
                Menu.MAIN -> {
                    ValueRow("Качество", qualityTitle(state)) { menu = Menu.QUALITY }
                    ValueRow("Скорость", speedTitle(state.speed)) { menu = Menu.SPEED }
                    if (state.audioTracks.size > 1) {
                        ValueRow("Звуковая дорожка", state.audioTracks.firstOrNull { it.selected }?.label.orEmpty()) {
                            menu = Menu.AUDIO
                        }
                    }
                    SwitchRow("Повтор видео", state.repeat, state::changeRepeat)
                    SwitchRow("Растянуть на весь экран", zoomed, onZoom)
                    SwitchRow("Мини-окно при сворачивании", settings.pictureInPicture) { settings.pictureInPicture = it }
                }
                Menu.QUALITY -> {
                    OptionRow("Авто", state.quality == 0) {
                        state.changeQuality(0)
                        onDismiss()
                    }
                    state.qualities.forEach {
                        OptionRow("${it}p", state.quality == it) {
                            state.changeQuality(it)
                            onDismiss()
                        }
                    }
                }
                Menu.SPEED -> PlayerState.speeds.forEach {
                    OptionRow(speedTitle(it), state.speed == it) {
                        state.changeSpeed(it)
                        onDismiss()
                    }
                }
                Menu.AUDIO -> state.audioTracks.forEach {
                    OptionRow(it.label, it.selected) {
                        state.changeAudio(it.language)
                        onDismiss()
                    }
                }
            }
        }
    }
}

/** @param position Где сейчас видео: эта глава отмечена в списке */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterList(chapters: List<Chapter>, position: Long, onSelect: (Chapter) -> Unit, onDismiss: () -> Unit) {
    val current = chapters.lastOrNull { it.startMs <= position }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Text("Главы", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            chapters.forEach {
                SheetRow(
                    Modifier.clickable {
                        onSelect(it)
                        onDismiss()
                    },
                ) {
                    val weight = if (it == current) FontWeight.Bold else FontWeight.Normal
                    Text(formatTime(it.startMs), Modifier.width(64.dp), color = MaterialTheme.colorScheme.primary, fontWeight = weight)
                    Text(it.title, Modifier.weight(1f).padding(vertical = 8.dp), fontWeight = weight)
                }
            }
        }
    }
}

private fun qualityTitle(state: PlayerState): String {
    val current = state.currentQuality?.let { "${it}p" }
    return if (state.quality == 0) listOfNotNull("Авто", current).joinToString(" · ") else current ?: "${state.quality}p"
}

fun speedTitle(speed: Float) = if (speed == 1f) "Обычная" else "${speed.toString().removeSuffix(".0")}x"

@Composable
fun ValueRow(title: String, value: String, onClick: () -> Unit) = SheetRow(Modifier.clickable(onClick = onClick)) {
    Text(title, Modifier.weight(1f))
    Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) = SheetRow(
    Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange),
) {
    Text(title, Modifier.weight(1f))
    Switch(checked, onCheckedChange = null)
}

@Composable
fun OptionRow(title: String, selected: Boolean, onClick: () -> Unit) = SheetRow(Modifier.clickable(onClick = onClick)) {
    Text(title, Modifier.weight(1f))
    if (selected) Icon(Icons.Default.Check, "Выбрано")
}

@Composable
private fun SheetRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
