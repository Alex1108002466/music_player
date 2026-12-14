package com.alex.musicplayer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: UiState,
    vm: PlayerViewModel,
    onPickFolder: () -> Unit,
    onBack: () -> Unit
) {
    val s = state.settings

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {

            SectionTitle("Папка с музыкой")
            ListItem(
                headlineContent = { Text(state.folderName ?: "Не выбрана") },
                supportingContent = { Text("Играют только файлы из этой папки") },
                trailingContent = {
                    OutlinedButton(onClick = onPickFolder) { Text("Изменить") }
                }
            )
            ListItem(
                headlineContent = { Text("Искать во вложенных папках") },
                trailingContent = {
                    Switch(checked = s.recursive, onCheckedChange = { vm.setRecursive(it) })
                }
            )
            ListItem(
                headlineContent = { Text("Обновить список") },
                supportingContent = { Text("Если добавили или удалили файлы") },
                trailingContent = {
                    OutlinedButton(onClick = { vm.rescanNow() }) { Text("Сканировать") }
                }
            )
            HorizontalDivider()

            SectionTitle("Порядок композиций")
            RadioRow("Мой порядок (ручная сортировка)", s.sort == "custom") { vm.setSort("custom") }
            RadioRow("По названию", s.sort == "title") { vm.setSort("title") }
            RadioRow("По дате добавления (новые сверху)", s.sort == "date") { vm.setSort("date") }
            RadioRow("По имени файла", s.sort == "file") { vm.setSort("file") }
            RadioRow("По номеру в имени файла (снизу вверх)", s.sort == "number") { vm.setSort("number") }
            HorizontalDivider()

            SectionTitle("Воспроизведение")
            ListItem(
                headlineContent = { Text("Перемешивание") },
                trailingContent = {
                    Switch(checked = s.shuffle, onCheckedChange = { vm.toggleShuffle() })
                }
            )
            ListItem(
                headlineContent = { Text("Повтор") },
                supportingContent = {
                    Text(
                        when (s.repeat) {
                            1 -> "Повторять один трек"
                            2 -> "Повторять весь список"
                            else -> "Выключен"
                        }
                    )
                },
                trailingContent = {
                    OutlinedButton(onClick = { vm.cycleRepeat() }) { Text("Сменить") }
                }
            )
            HorizontalDivider()

            SectionTitle("Тема")
            RadioRow("Как в системе", s.theme == "system") { vm.setTheme("system") }
            RadioRow("Светлая", s.theme == "light") { vm.setTheme("light") }
            RadioRow("Тёмная", s.theme == "dark") { vm.setTheme("dark") }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.padding(start = 16.dp))
    }
}
