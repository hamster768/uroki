
package ru.hamster768.uroki.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onTutorial: () -> Unit,
    onSubjects: () -> Unit,
    onSchedule: () -> Unit,
    onBells: () -> Unit,
    onScan: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    var confirmImport by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("Назад")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsCard(
                title = "Как пользоваться",
                description = "Короткое знакомство с возможностями приложения",
                onClick = onTutorial
            )

            Text(
                "РАСПИСАНИЕ",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )

            SettingsCard(
                title = "Предметы",
                description = "Каталог доступных предметов",
                onClick = onSubjects
            )

            SettingsCard(
                title = "Учебная сетка",
                description = "Предметы и кабинеты по дням недели",
                onClick = onSchedule
            )

            SettingsCard(
                title = "Расписание звонков",
                description = "Свои интервалы для каждого дня",
                onClick = onBells
            )

            SettingsCard(
                title = "Сканировать таблицу",
                description = "Распознать фото расписания и импортировать день",
                onClick = onScan
            )

            Spacer(Modifier.height(12.dp))

            Text(
                "ОБМЕН ДАННЫМИ",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )

            SettingsCard(
                title = "Экспорт расписания",
                description = "Сохранить резервную копию в JSON",
                onClick = onExport
            )

            SettingsCard(
                title = "Импорт расписания",
                description = "Импортировать постоянное расписание, все уроки и звонки из JSON",
                onClick = { confirmImport = true }
            )

            Spacer(Modifier.height(8.dp))

            Text(
                "Экспорт включает предметы, расписание уроков и звонки. " +
                        "Импорт заменяет текущие данные.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (confirmImport) {
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            title = { Text("Импорт расписания") },
            text = {
                Text(
                    "Данные из файла заменят постоянное расписание, все уроки, звонки и каталог предметов. Временное расписание не импортируется."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmImport = false
                    onImport()
                }) {
                    Text("Продолжить")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmImport = false
                }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    description: String,
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
