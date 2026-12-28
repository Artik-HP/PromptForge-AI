package app.promptforge.studio

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(ui: UiState, model: StudioViewModel, export: () -> Unit, restore: () -> Unit) {
    val settings = ui.archive.settings
    val provider = settings.provider
    var adding by remember { mutableStateOf(false) }
    var deleteProvider by remember { mutableStateOf(false) }
    var deleteKey by remember { mutableStateOf(false) }
    var erase by remember { mutableStateOf(false) }
    var categoryDialog by remember { mutableStateOf<CustomCategory?>(null) }
    var categoryDelete by remember { mutableStateOf<CustomCategory?>(null) }
    val enabled = !ui.busy && !ui.loadingModels
    val lang = LocalLanguage.current
    val languageNames = mapOf(Language.RU to "Русский", Language.EN to "English", Language.UK to "Українська")
    val themes = mapOf(Theme.SYSTEM to l("Системная", "System", "Системна"),
        Theme.LIGHT to l("Светлая", "Light", "Світла"), Theme.DARK to l("Тёмная", "Dark", "Темна"))
    Page {
        Heading(Screen.SETTINGS.title.local())
        Panel {
            Section(l("AI-провайдер", "AI provider", "AI-провайдер"), help = HelpTopic.KEY)
            Choice(l("Подключение", "Connection", "Підключення"), provider.name, settings.providers, { it.name }, enabled = enabled) { chosen ->
                model.configure { it.copy(activeProvider = chosen.id) }
            }
            Text(provider.baseUrl, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(if (ui.hasKey) l("Ключ сохранён на устройстве", "Key saved on this device", "Ключ збережено на пристрої")
                else l("Сохранённого ключа нет", "No saved key", "Збереженого ключа немає"),
                style = MaterialTheme.typography.labelMedium)
            var key by remember(provider.id, provider.baseUrl) { mutableStateOf("") }
            OutlinedTextField(key, { if (it.length <= 4096) key = it }, Modifier.fillMaxWidth(),
                label = { Text(l("Новый API-ключ", "New API key", "Новий API-ключ")) }, singleLine = true, enabled = enabled,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(onClick = { model.saveProvider(provider, key); key = "" }, enabled = enabled && key.isNotBlank()) {
                    Text(l("Сохранить ключ", "Save key", "Зберегти ключ"))
                }
                TextButton(onClick = { deleteKey = true }, enabled = enabled && ui.hasKey) { Text(l("Удалить ключ", "Delete key", "Видалити ключ")) }
            }
            if (!provider.openRouter) {
                var input by remember(provider.id, provider.customInputPerMillion) { mutableStateOf(provider.customInputPerMillion) }
                var output by remember(provider.id, provider.customOutputPerMillion) { mutableStateOf(provider.customOutputPerMillion) }
                Section(l("Тарифы собственного API", "Custom API rates", "Тарифи власного API"),
                    l("Если каталог не содержит цен, введите ставку в USD за миллион токенов. Например, 0 для известного бесплатного сервера. Любой запуск собственного API требует подтверждения.",
                        "If the catalog omits prices, enter USD per million tokens. Enter 0 for a known free server. Every custom API run requires approval.",
                        "Якщо каталог не містить цін, введіть ставку в USD за мільйон токенів. Введіть 0 для відомого безплатного сервера. Кожен запуск власного API потребує підтвердження."))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(input, { input = it }, l("Вход / 1M", "Input / 1M", "Вхід / 1M"), Modifier.weight(1f), limit = 20, type = KeyboardType.Decimal, enabled = enabled)
                    Field(output, { output = it }, l("Выход / 1M", "Output / 1M", "Вихід / 1M"), Modifier.weight(1f), limit = 20, type = KeyboardType.Decimal, enabled = enabled)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { model.saveProvider(provider.copy(customInputPerMillion = input.replace(',', '.'),
                        customOutputPerMillion = output.replace(',', '.')), "") }, enabled = enabled) {
                        Text(l("Сохранить тарифы", "Save rates", "Зберегти тарифи"))
                    }
                    TextButton(onClick = { deleteProvider = true }, enabled = enabled) {
                        Text(l("Удалить провайдера", "Delete provider", "Видалити провайдера"))
                    }
                }
            }
            TextButton(onClick = { adding = true }, enabled = enabled) {
                Text(l("Добавить свой провайдер", "Add custom provider", "Додати власного провайдера"))
            }
            Toggle(l("Показывать текст по мере получения", "Stream the response", "Показувати текст у міру отримання"), provider.stream, enabled) {
                model.configure { current -> current.replaceProvider(current.provider.copy(stream = it)) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { model.connection(true) }, enabled = enabled && (ui.hasKey || !provider.openRouter)) {
                    Text(l("Проверить подключение", "Check connection", "Перевірити підключення"))
                }
                OutlinedButton(onClick = { model.connection(false) }, enabled = enabled) {
                    Text(l("Загрузить модели", "Load models", "Завантажити моделі"))
                }
            }
            if (ui.loadingModels) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Panel {
            Section(l("Модели генерации", "Generation models", "Моделі генерації"),
                l("Тарифы показаны для входных и выходных токенов. Для отдельных этапов можно выбрать другие модели. Проверяйте контекст, тариф и нужный формат ответа.",
                    "Rates are shown for input and output tokens. Stages can use different models. Check context, price and output requirements.",
                    "Тарифи показані для вхідних і вихідних токенів. Етапи можуть використовувати різні моделі. Перевіряйте контекст, ціну й формат виходу."))
            if (ui.catalog.isEmpty()) Text(l("Загрузите каталог у выбранного провайдера.", "Load the selected provider's catalog.", "Завантажте каталог вибраного провайдера."))
            else {
                var filter by remember(provider.id) { mutableIntStateOf(if (provider.openRouter) 1 else 0) }
                val freeLabel = l("Бесплатные", "Free", "Безплатні")
                val filterNames = listOf(l("Все", "All", "Усі"), freeLabel, l("Платные", "Paid", "Платні"), l("Тариф неизвестен", "Unknown rate", "Тариф невідомий"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    filterNames.forEachIndexed { index, name ->
                        FilterChip(filter == index, { filter = index }, { Text(name) })
                    }
                }
                val filtered = ui.catalog.filter { item ->
                    when (filter) { 1 -> item.free; 2 -> item.known && !item.free; 3 -> !item.known; else -> true }
                }
                val unspecified = l("Выберите модель", "Choose a model", "Виберіть модель")
                Choice(l("Модель по умолчанию", "Default model", "Типова модель"), provider.model.ifBlank { unspecified },
                    filtered, { it.id }, enabled = enabled && filtered.isNotEmpty(), itemNote = ::priceLabel) { item ->
                    model.configure { current -> current.replaceProvider(current.provider.copy(model = item.id)) }
                }
                ui.catalog.firstOrNull { it.id == provider.model }?.let {
                    Text(priceLabel(it) + (it.context?.let { n -> " · $n " + l("токенов контекста", "context tokens", "токенів контексту") } ?: ""),
                        style = MaterialTheme.typography.labelMedium)
                }
                var overrides by remember { mutableStateOf(false) }
                TextButton(onClick = { overrides = !overrides }) {
                    Text(l("Модели отдельных этапов", "Per-stage models", "Моделі окремих етапів"))
                }
                if (overrides) {
                    val default = l("По умолчанию", "Default", "Типова")
                    modelStages.forEach { stage ->
                        Choice(stage.title[lang], provider.stageModels[stage] ?: default, listOf(null) + filtered,
                            { it?.id ?: default }, enabled = enabled, itemNote = { it?.let(::priceLabel).orEmpty() }) { item ->
                            model.configure { current ->
                                val selected = current.provider
                                val map = if (item != null) selected.stageModels + (stage to item.id) else selected.stageModels - stage
                                current.replaceProvider(selected.copy(stageModels = map))
                            }
                        }
                    }
                }
            }
        }
        Panel {
            Section(l("Интерфейс и инструкции", "Interface and preferences", "Інтерфейс та інструкції"))
            Choice(l("Язык интерфейса", "Interface language", "Мова інтерфейсу"), languageNames.getValue(settings.language),
                Language.entries, { languageNames.getValue(it) }) { selected -> model.configure { it.copy(language = selected) } }
            Choice(l("Тема", "Theme", "Тема"), themes.getValue(settings.theme), Theme.entries, { themes.getValue(it) }) { selected ->
                model.configure { it.copy(theme = selected) }
            }
            ExpertToggle(settings.expert) { expert -> model.configure { it.copy(expert = expert) } }
            var instructions by remember(settings.instructions) { mutableStateOf(settings.instructions) }
            Field(instructions, { instructions = it }, l("Постоянные пользовательские инструкции", "Global prompt preferences", "Постійні користувацькі інструкції"),
                lines = 3, limit = 8000, help = HelpTopic.INSTRUCTIONS)
            TextButton(onClick = { model.configure { it.copy(instructions = instructions) }; model.status("saved") },
                enabled = instructions != settings.instructions) { Text(l("Сохранить инструкции", "Save preferences", "Зберегти інструкції")) }
            TextButton(onClick = { categoryDialog = CustomCategory(title = "", instructions = "") }) {
                Text(l("Добавить категорию", "Add category", "Додати категорію"))
            }
            ui.archive.categories.forEach { category ->
                ListItem(headlineContent = { Text(category.title) }, trailingContent = {
                    Row {
                        TextButton(onClick = { categoryDialog = category }) { Text(l("Правка", "Edit", "Зміна")) }
                        TextButton(onClick = { categoryDelete = category }) { Text(l("Удалить", "Delete", "Видалити")) }
                    }
                })
            }
        }
        Panel {
            Section(l("Данные и конфиденциальность", "Data and privacy", "Дані та конфіденційність"), help = HelpTopic.BACKUP)
            Text(l("Данные студии хранятся на устройстве. Резервная копия содержит полные тексты и настройки. Ключи хранятся отдельно в защищённом хранилище.",
                "Studio data stays on the device. Backups include full text and settings. Keys are held separately in protected storage.",
                "Дані студії зберігаються на пристрої. Резервна копія містить повні тексти й налаштування. Ключі зберігаються окремо в захищеному сховищі."))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = export, enabled = !ui.busy) { Text(l("Резервная копия", "Export backup", "Резервна копія")) }
                OutlinedButton(onClick = restore, enabled = !ui.busy) { Text(l("Восстановить", "Restore", "Відновити")) }
                TextButton(onClick = { erase = true }, enabled = enabled) { Text(l("Удалить все данные", "Delete all data", "Видалити всі дані")) }
            }
        }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        EditDialog(l("Свой провайдер", "Custom provider", "Власний провайдер"), { adding = false },
            name.isNotBlank() && url.isNotBlank(), {
                val profile = ProviderProfile(id = id(), name = name.trim(), baseUrl = url.trim())
                if (runCatching { validateProfile(profile) }.isSuccess) {
                    model.saveProvider(profile, ""); adding = false
                } else model.status("https_required")
            }) {
            Field(name, { name = it }, l("Название", "Name", "Назва"), limit = 80)
            Field(url, { url = it }, l("Базовый HTTPS-адрес API", "HTTPS API base URL", "Базова HTTPS-адреса API"),
                limit = 250, type = KeyboardType.Uri)
            Text("https://example.org/v1")
        }
    }
    if (deleteKey) Confirm(l("Удалить ключ?", "Delete key?", "Видалити ключ?"), provider.name,
        l("Удалить", "Delete", "Видалити"), { deleteKey = false }) { model.deleteKey(); deleteKey = false }
    if (deleteProvider) Confirm(l("Удалить провайдера?", "Delete provider?", "Видалити провайдера?"), provider.name,
        l("Удалить", "Delete", "Видалити"), { deleteProvider = false }) { model.deleteProvider(); deleteProvider = false }
    if (erase) Confirm(l("Удалить все локальные данные?", "Delete all local data?", "Видалити всі локальні дані?"),
        l("Черновик студии, история, проекты, шаблоны, статистика, настройки и ключи будут удалены с устройства.",
            "The studio draft, history, projects, templates, statistics, settings and keys will be deleted from this device.",
            "Чернетку студії, історію, проєкти, шаблони, статистику, налаштування та ключі буде видалено з пристрою."),
        l("Удалить все данные", "Delete all data", "Видалити всі дані"), { erase = false }) { model.erase(); erase = false }
    categoryDialog?.let { category ->
        var title by remember(category.id) { mutableStateOf(category.title) }
        var instructions by remember(category.id) { mutableStateOf(category.instructions) }
        EditDialog(l("Категория", "Category", "Категорія"), { categoryDialog = null }, title.isNotBlank() && instructions.isNotBlank(), {
            model.category(category.copy(title = title.trim(), instructions = instructions)); categoryDialog = null
        }) {
            Field(title, { title = it }, l("Название", "Title", "Назва"), limit = 120)
            Field(instructions, { instructions = it }, l("Специализированные инструкции", "Specialized instructions", "Спеціалізовані інструкції"),
                lines = 4, limit = 4000)
        }
    }
    categoryDelete?.let { category ->
        Confirm(l("Удалить категорию?", "Delete category?", "Видалити категорію?"), category.title,
            l("Удалить", "Delete", "Видалити"), { categoryDelete = null }) { model.delete("category", category.id); categoryDelete = null }
    }
}
