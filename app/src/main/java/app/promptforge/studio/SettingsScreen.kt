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
            Section(l("AI-провайдер", "AI provider", "AI-провайдер"),
                l("OpenRouter принимает личный API-ключ. Собственный HTTPS-сервер должен поддерживать модели и chat/completions в формате OpenAI. Текст получает выбранный провайдер; ключ передаётся только этому серверу.",
                    "OpenRouter uses a personal API key. A custom HTTPS server must support OpenAI-style models and chat completions. The selected provider receives your text and key.",
                    "OpenRouter приймає особистий API-ключ. Власний HTTPS-сервер має підтримувати моделі й chat/completions у форматі OpenAI. Текст і ключ отримує вибраний провайдер."))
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
                    Stage.entries.forEach { stage ->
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
                lines = 3, limit = 8000)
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
            Section(l("Данные и конфиденциальность", "Data and privacy", "Дані та конфіденційність"))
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

@Composable
fun HelpScreen() {
    val language = LocalLanguage.current
    val chapters = listOf(
        label("Первый запуск", "First run", "Перший запуск") to label(
            "Первый запуск проходит в три шага: язык, ключ OpenRouter (или «Работать без AI») и первый промпт. После «Подключить» приложение само проверяет ключ и выбирает бесплатную модель. Внизу пять разделов: Главная, Студия, Редактор, Библиотека (история, шаблоны, проекты) и Инструменты. Шестерёнка вверху открывает настройки. В студии опишите задачу своими словами: режим приложение подберёт само и объяснит выбор одной строкой, а кнопка «Сменить» позволяет выбрать другой. Остальные параметры — в «Дополнительно» или в «Экспертном виде» в настройках.",
            "The first run has three steps: language, an OpenRouter key (or Work without AI) and your first prompt. Connect checks the key and picks a free model for you. Five sections sit at the bottom: Home, Studio, Editor, Library (history, templates, projects) and Tools; the gear opens Settings. In the studio describe the task in your own words: the app picks the mode, explains it in one line and lets you change it. Other options are under More options or in Expert view in Settings.",
            "Перший запуск має три кроки: мова, ключ OpenRouter (або «Працювати без AI») і перший промпт. «Підключити» перевіряє ключ і вибирає безплатну модель. Унизу п’ять розділів: Головна, Студія, Редактор, Бібліотека (історія, шаблони, проєкти) та Інструменти; шестерня відкриває налаштування. У студії опишіть завдання своїми словами: режим застосунок добере сам і пояснить вибір одним рядком, а «Змінити» дає вибрати інший. Інші параметри — у «Додатково» або в «Експертному вигляді»."),
        label("GitHub-репозитории", "GitHub repositories", "GitHub-репозиторії") to label(
            "«Задача в репозитории» (Главная или Инструменты) читает репозиторий GitHub и собирает промпт для агента. Публичный репозиторий читается без токена, для приватного нужен fine-grained токен только на чтение (Contents и Metadata). Карта строится на устройстве и привязана к коммиту; при новых коммитах она помечается «устарела». Агенту промпт даёт пути к файлам, чат-модели — выбранные фрагменты кода. «Собрать без AI» ничего не отправляет. «Улучшить с AI» сначала показывает, какие файлы и сколько токенов уйдут провайдеру.",
            "Repository task (Home or Tools) reads a GitHub repository and builds a prompt for an agent. A public repository needs no token; a private one needs a read-only fine-grained token (Contents and Metadata). The map is built on the device and tied to a commit; new commits mark it out of date. An agent gets file paths, a chat model gets the selected code. Build without AI sends nothing. Improve with AI first shows which files and how many tokens go to the provider.",
            "«Завдання в репозиторії» (Головна або Інструменти) читає репозиторій GitHub і збирає промпт для агента. Публічний репозиторій читається без токена, для приватного потрібен fine-grained токен лише на читання (Contents і Metadata). Карта будується на пристрої й прив’язана до коміту; нові коміти позначають її застарілою. Агенту промпт дає шляхи до файлів, чат-моделі — вибрані фрагменти коду. «Зібрати без AI» нічого не надсилає. «Поліпшити з AI» спершу показує, які файли й скільки токенів підуть провайдеру."),
        label("Глубина и агенты", "Depth and agents", "Глибина й агенти") to label(
            "Базовая и стандартная глубина объединяют аналитика, разработчика концепции, инженера промптов, адаптера, редактора и оптимизатора в одном запросе. Расширенная добавляет анализ. Глубокая строит и проверяет черновик. Максимальная выделяет анализ, черновик, критику и итог в отдельные запросы. Повышайте глубину при неоднозначной задаче и проверяйте бюджет.",
            "Basic and Standard combine the roles in one request. Advanced adds concept analysis. Deep drafts and reviews. Maximum isolates analysis, draft, critique and final output. Use deeper processing for ambiguous tasks and check the budget.",
            "Базова й стандартна об'єднують ролі в одному запиті. Розширена додає аналіз. Глибока готує й перевіряє чернетку. Максимальна розділяє аналіз, чернетку, перевірку та результат. Перевіряйте бюджет."),
        label("Токены, стоимость и остановка", "Tokens, costs and cancellation", "Токени, вартість і скасування") to label(
            "Счётчик в редакторе даёт грубую оценку. API ограничивает размер ответа каждого этапа, а приложение отдельно проверяет строгую длину готового документа, включая разметку. $0 подходит для бесплатных тарифов OpenRouter. Платный запуск требует подтверждения. Отмена прерывает соединение, а провайдер может учесть уже обработанные токены.",
            "The editor shows a rough estimate. The API caps each response and the client separately checks the document size, including markup. $0 permits free OpenRouter rates. Paid runs require approval. Canceled calls may still incur usage for processed tokens.",
            "Редактор показує приблизну оцінку. API обмежує відповіді, а застосунок окремо перевіряє довжину з розміткою. $0 дозволяє безплатні тарифи OpenRouter. Платні запуски потребують згоди. Провайдер може врахувати вже оброблені токени після скасування."),
        label("Редактор и автономная работа", "Editing and offline work", "Редагування й автономна робота") to label(
            "Редактор, история, сравнение, встроенные шаблоны, проекты, файлы и локальная статистика работают без подключения. Для генерации, проверки ключа и каталога требуется сеть. В редакторе можно восстановить предыдущий текст и сохранить его как новую редакцию. Там же есть проверка без AI, заполнение переменных {{…}} с копированием и отправка в другое приложение. Чтобы перенести текст в студию, выберите PromptForge в меню «Поделиться» или в меню выделенного текста.",
            "Editing, history, diff, templates, projects, files and local statistics work offline. Generation, key checks and catalog refresh use the network. In the editor, load a previous revision and save it as a new revision. The editor also offers a check without AI, filling {{…}} variables into a copy, and sharing. To bring text into the studio, choose PromptForge in the Share menu or the text selection menu.",
            "Редактор, історія, порівняння, шаблони, проєкти, файли й локальна статистика працюють автономно. Мережа потрібна для генерації, перевірки ключа та каталогу. Попередню редакцію можна завантажити й зберегти як нову. Там є перевірка без AI, заповнення змінних {{…}} з копіюванням і надсилання в інший застосунок. Щоб перенести текст у студію, виберіть PromptForge у меню «Поділитися» або в меню виділеного тексту."),
        label("Мастер-промпты и AI-помощник", "Master prompts and the AI assistant", "Майстер-промпти та AI-помічник") to label(
            "Мастер-промпт — многоразовая инструкция: роль, цель, правила, порядок работы, переменные {{…}}, формат и проверки. Конструктор в разделе «Инструменты» собирает его без AI; режим «Мастер-промпт» в студии строит его моделью. AI-помощник отвечает на вопросы о промптах моделью OpenRouter или вашего API. Модель помощника выбирается отдельно, бесплатные модели работают при бюджете $0, платные спрашивают разрешение перед каждым вопросом. Предложенный промпт можно открыть в редакторе или студии.",
            "A master prompt is a reusable instruction: role, mission, rules, workflow, {{…}} variables, output format and checks. The builder under Tools assembles one without AI; the studio's Master prompt mode drafts one with a model. The AI assistant answers prompt questions with an OpenRouter or custom API model. Its model is chosen separately; free models work with a $0 budget and paid ones ask before every question. Open a proposed prompt in the editor or studio.",
            "Майстер-промпт — багаторазова інструкція: роль, мета, правила, порядок роботи, змінні {{…}}, формат і перевірки. Конструктор у розділі «Інструменти» збирає його без AI; режим «Майстер-промпт» у студії будує його моделлю. AI-помічник відповідає на питання про промпти моделлю OpenRouter або вашого API. Модель помічника вибирається окремо, безплатні працюють за бюджету $0, платні питають дозвіл перед кожним питанням. Запропонований промпт можна відкрити в редакторі чи студії."),
        label("Мета-промпты, цепочки и виды промптов", "Meta prompts, chains and prompt kinds", "Мета-промпти, ланцюжки та види промптів") to label(
            "Мета-промпт — инструкция, по которой нейросеть сама пишет промпты для целого класса задач. Его можно собрать без AI на экране «Мастер и мета» или построить моделью в режиме «Мета-промпт». Режим «Цепочка» делит работу на 2–8 промптов, где каждый шаг получает результат предыдущего как {{previous}}. «Вид промпта» в студии добавляет правила нужного вида: системный, для агента, для кода, изображение, исследование, извлечение данных, текст или диалог. Переключатели «примеры» и «самопроверка» добавляют в результат образцы и список проверки перед ответом.",
            "A meta prompt makes a model write prompts for a whole class of tasks. Build one without AI on the Master & meta screen or with a model in Meta prompt mode. Chain mode splits work into 2–8 prompts where each step receives the previous result as {{previous}}. Prompt kind in the studio adds the conventions of a system, agent, coding, image, research, extraction, writing or conversation prompt. The examples and self-check switches add samples and a pre-answer checklist.",
            "Мета-промпт — інструкція, за якою нейромережа сама пише промпти для цілого класу завдань. Його можна зібрати без AI на екрані «Майстер і мета» або побудувати моделлю в режимі «Мета-промпт». Режим «Ланцюжок» ділить роботу на 2–8 промптів, де кожен крок отримує результат попереднього як {{previous}}. «Вид промпту» в студії додає правила потрібного виду: системний, для агента, для коду, зображення, дослідження, витягування даних, текст або діалог. Перемикачі «приклади» й «самоперевірка» додають зразки та список перевірки перед відповіддю."),
        label("Программа с нуля", "App from scratch", "Програма з нуля") to label(
            "Экран «Программа с нуля» собирает без AI промпт для Claude Code, Codex, Cursor, Copilot или чат-модели: агент создаёт программу в пустом репозитории и проходит этапы — план, каркас, данные, функции, интерфейс, надёжность, тесты и выпуск. Уровень «Прототип», «Нормальная версия» или «Промышленная» определяет число этапов. Результат бывает одним промптом или отдельным промптом на каждый этап; «Сохранить этапы» создаёт проект и записывает промпты в историю. Пустые поля становятся пометками [PLACEHOLDER: …], которые «Проверить без AI» в редакторе покажет до отправки агенту.",
            "The App from scratch screen builds, without AI, a prompt for Claude Code, Codex, Cursor, Copilot or a chat model: the agent creates the app in an empty repository and works through plan, skeleton, data, features, interface, reliability, tests and release. The Prototype, Solid release or Production level sets the number of phases. The result is one prompt or a prompt per phase; Save phases creates a project and stores the prompts in history. Empty fields become [PLACEHOLDER: …] markers that the editor's offline check lists before you send the prompt.",
            "Екран «Програма з нуля» збирає без AI промпт для Claude Code, Codex, Cursor, Copilot або чат-моделі: агент створює програму в порожньому репозиторії й проходить етапи — план, каркас, дані, функції, інтерфейс, надійність, тести й випуск. Рівень «Прототип», «Нормальна версія» або «Промислова» визначає кількість етапів. Результат — один промпт або окремий промпт на кожен етап; «Зберегти етапи» створює проєкт і записує промпти в історію. Порожні поля стають позначками [PLACEHOLDER: …], які «Перевірити без AI» в редакторі покаже до надсилання агенту."),
        label("Практика Prompt Engineering", "Prompt engineering practice", "Практика Prompt Engineering") to label(
            "Черновик: «Сделай отчёт по продажам». Рабочий промпт: «Ты аналитик магазина. По CSV с полями date, category, revenue посчитай месячную выручку по категориям. Пропуски пометь отдельно. Выведи таблицу month, category, revenue и проверь совпадение общей суммы с исходными строками». Сравните результаты обоих промптов на одном наборе данных. Добавляйте только требования, которые сможете проверить.",
            "Rough idea: “Make a sales report.” Better prompt: “Act as a retail analyst. Use the CSV fields date, category and revenue to compute monthly revenue by category. Report missing values separately. Return month, category and revenue, and reconcile totals to the input rows.” Compare both prompts on the same sample.",
            "Чернетка: «Зроби звіт про продажі». Робочий промпт: «Ти аналітик магазину. За CSV із date, category і revenue порахуй місячний дохід за категоріями. Вкажи пропуски окремо. Поверни таблицю month, category, revenue і звір підсумок із вхідними рядками». Порівняй результати на одному наборі даних."),
        label("Контекст и проверка", "Context and verification", "Контекст і перевірка") to label(
            "Сначала задайте цель, данные и формат результата. Добавьте ограничения и конкретные проверки. Для длинной задачи используйте проект и интервью. Аудит даёт ориентировочную оценку. Проверьте критичные утверждения на реальных примерах и держите чувствительные данные вне текста онлайн-запросов.",
            "Start with a goal, inputs and output shape. Add constraints and concrete checks. Use projects and Interview for longer tasks. Audit scores are heuristic. Verify important claims against real examples and keep sensitive data out of online requests.",
            "Спочатку визначте мету, дані й формат. Додайте обмеження та конкретні перевірки. Для довгих завдань використовуйте проєкти й Інтерв’ю. Аудит дає орієнтовні оцінки. Перевіряйте критичні твердження й не передавайте чутливі дані онлайн.")
    )
    Page {
        Heading(Screen.HELP.title.local(), l("Работа в студии и практические примеры", "Studio workflow and practical examples", "Робота у студії та практичні приклади"))
        chapters.forEach { (title, paragraph) ->
            var open by remember { mutableStateOf(false) }
            Panel {
                TextButton(onClick = { open = !open }) { Text(title[language] + if (open) "  −" else "  +") }
                if (open) Text(paragraph[language], style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
