package app.promptforge.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(ui: UiState, model: StudioViewModel) {
    val options = ui.options
    val settings = ui.archive.settings
    val provider = settings.provider
    val language = LocalLanguage.current
    var advanced by remember { mutableStateOf(false) }
    val browseModels = l("Выбрать модель", "Choose a model", "Вибрати модель")
    Column(Modifier.fillMaxSize()) {
        Page(Modifier.weight(1f)) {
            Surface(shape = RoundedCornerShape(26.dp), color = Color(0xFF221C3E)) {
                Row(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF211B38), Color(0xFF39275E))))
                    .padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(l("Студия промптов", "Prompt studio", "Студія промптів"), color = Color(0xFFBAF1DF),
                            style = MaterialTheme.typography.labelLarge)
                        Text(l("Во что превратим идею?", "What will you turn your idea into?", "На що перетворимо ідею?"),
                            color = Color(0xFFF9F5FF), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Glyph("spark", Color(0xFFC5B0FF), Modifier.size(34.dp))
                }
            }
            Panel {
                Section(l("Режим работы", "Mode", "Режим роботи"),
                    l("Создание подходит для черновой идеи. Мастер-промпт строит многоразовую инструкцию с переменными {{…}}. Улучшение и оптимизация сохраняют исходные требования. Аудит выдаёт ориентировочные оценки. Интервью задаёт вопросы перед генерацией.",
                        "Create starts with a rough idea. Master prompt builds a reusable instruction with {{…}} variables. Improve and Optimize preserve original requirements. Audit returns heuristic scores. Interview asks before drafting.",
                        "Створення підходить для чернетки ідеї. Майстер-промпт будує багаторазову інструкцію зі змінними {{…}}. Поліпшення й оптимізація зберігають початкові вимоги. Аудит дає орієнтовні оцінки. Інтерв’ю ставить запитання перед створенням."))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mode.entries.forEach { mode ->
                        FilterChip(selected = mode == options.mode, onClick = { model.options(options.copy(mode = mode)) },
                            enabled = !ui.busy, label = { Text(mode.title.local(), style = MaterialTheme.typography.labelMedium) })
                    }
                }
                HorizontalDivider()
                Field(ui.concept, model::concept, l("Идея или исходный промпт", "Idea or original prompt", "Ідея або вихідний промпт"),
                    lines = 3, maxLines = 14, limit = Int.MAX_VALUE, enabled = !ui.busy)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${ui.concept.characters()} ${l("симв.", "chars", "симв.")} · ~${tokenEstimate(ui.concept)} ${l("ток.", "tokens", "ток.")}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { model.show(Screen.LIBRARY) }) { Text(l("Из шаблона", "Use template", "Із шаблону")) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ui.concept.isNotEmpty()) TextButton(onClick = model::clearStudio, enabled = !ui.busy) {
                        Text(l("Очистить черновик", "Clear draft", "Очистити чернетку"))
                    }
                    if (options.mode == Mode.MASTER) TextButton(onClick = { model.show(Screen.MASTER) }) {
                        Text(l("Конструктор без AI", "Builder without AI", "Конструктор без AI"))
                    }
                }
            }
            Panel {
                Section(l("Параметры запуска", "Run settings", "Налаштування запуску"),
                    l("Целевая нейросеть определяет стиль итогового промпта. Модель генерации обрабатывает ваш исходный текст. Глубина увеличивает число этапов и объём запросов.",
                        "The target AI shapes the resulting prompt. The generation model handles your input. Deeper runs use more stages and context.",
                        "Цільова нейромережа визначає стиль результату. Модель генерації обробляє ваш текст. Глибина збільшує кількість етапів і обсяг запитів."))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val depth = Depth.entries.associateWith { it.title[language] }
                    Choice(l("Глубина", "Depth", "Глибина"), depth.getValue(options.depth), Depth.entries, { depth.getValue(it) },
                        Modifier.weight(1f), !ui.busy, { "×${it.requests}" }) { model.options(options.copy(depth = it)) }
                    val currentTarget = options.target
                    Choice(l("Целевая нейросеть", "Target AI", "Цільова нейромережа"), currentTarget,
                        targets.map { it.name }, { it }, Modifier.weight(1f), !ui.busy) { model.options(options.copy(target = it)) }
                }
                val names = (categories.map { it.key } + ui.archive.categories.map { it.id }).associateWith { categoryName(ui.archive, it, language) }
                Choice(l("Категория", "Category", "Категорія"), categoryName(ui.archive, options.category, language),
                    names.keys.toList(), { names.getValue(it) }, enabled = !ui.busy) { model.options(options.copy(category = it)) }
                if (options.target == "Custom") Field(options.targetContext, { model.options(options.copy(targetContext = it)) },
                    l("Название и возможности цели", "Target name and capabilities", "Назва й можливості цілі"), lines = 2, limit = 3000, enabled = !ui.busy)
                if (ui.catalog.isNotEmpty()) {
                    Choice(l("Модель генерации", "Generation model", "Модель генерації"), provider.model.ifBlank { browseModels },
                        ui.catalog, { it.id }, enabled = !ui.busy, itemNote = ::priceLabel) { selected ->
                        model.configure { current -> current.replaceProvider(current.provider.copy(model = selected.id)) }
                    }
                } else {
                    OutlinedButton(onClick = { model.show(Screen.SETTINGS) }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (provider.model.isBlank()) browseModels else provider.model)
                    }
                }
                val noProject = l("Без проекта", "No project", "Без проєкту")
                if (ui.archive.projects.isNotEmpty()) {
                    val projects = mapOf("" to noProject) + ui.archive.projects.associate { it.id to it.title }
                    Choice(l("Проект", "Project", "Проєкт"), projects[ui.projectId] ?: noProject,
                        projects.keys.toList(), { projects.getValue(it) }, enabled = !ui.busy, select = model::useProject)
                }
                TextButton(onClick = { advanced = !advanced }) {
                    Text(if (advanced) l("Свернуть параметры", "Hide options", "Згорнути параметри")
                        else l("Расширенные параметры", "Advanced options", "Розширені параметри"))
                }
                if (advanced) {
                    AdvancedOptions(options, !ui.busy, model::options) {
                        model.configure { it.copy(options = options) }
                        model.status("saved")
                    }
                    if (options.depth.requests > 1) {
                        val stages = listOf(Stage.ANALYZE, Stage.DRAFT, Stage.REVIEW, Stage.FINAL)
                        Choice(l("Отдельный этап", "Run a single stage", "Окремий етап"),
                            l("Выберите этап для запуска", "Choose a stage to run", "Виберіть етап для запуску"),
                            stages, { it.title[language] }, enabled = !ui.busy && ui.concept.isNotBlank()) {
                            model.prepare(false, only = it)
                        }
                    }
                }
            }
            ui.interview?.let { interview ->
                Panel {
                    Section(l("Уточняющие вопросы", "Clarifying questions", "Уточнювальні питання"))
                    interview.questions.forEach { question ->
                        Text(question, style = MaterialTheme.typography.bodyMedium)
                        val answer = interview.answers.firstOrNull { it.first == question }?.second.orEmpty()
                        Field(answer, { model.interviewAnswer(question, it) }, l("Ответ можно пропустить", "Optional answer", "Відповідь можна пропустити"),
                            lines = 2, maxLines = 5, limit = 3000, enabled = !ui.busy)
                    }
                }
            }
            if (ui.busy) RunProgress(ui)
            val interviewMode = options.mode == Mode.INTERVIEW || options.questions
            if (interviewMode) OutlinedButton(onClick = { model.prepare(true) }, modifier = Modifier.fillMaxWidth(),
                enabled = !ui.busy && ui.concept.isNotBlank()) {
                Text(if (ui.interview == null) l("Задать уточняющие вопросы", "Ask clarifying questions", "Поставити уточнювальні питання")
                    else l("Уточнить по ответам", "Ask follow-up questions", "Уточнити за відповідями"))
            }
            if (WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0) {
                RunButton(ui, model)
            }
        }
        if (WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) == 0) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (ui.busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(ui.stage?.title?.local() ?: l("Подключение", "Connecting", "Підключення"),
                            style = MaterialTheme.typography.labelMedium)
                    }
                    RunButton(ui, model)
                }
            }
        }
    }
}

@Composable
private fun RunButton(ui: UiState, model: StudioViewModel) {
    val provider = ui.archive.settings.provider
    val recipient = l("Получатель текста", "Text recipient", "Одержувач тексту")
    Text("$recipient · ${provider.name} · ${l("онлайн", "online", "онлайн")}",
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(onClick = { model.prepare(false) }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        enabled = !ui.busy && ui.concept.isNotBlank(), shape = RoundedCornerShape(16.dp)) {
        Glyph("spark", LocalContentColor.current, Modifier.size(17.dp))
        Spacer(Modifier.width(9.dp))
        Text(when {
            ui.options.mode == Mode.AUDIT -> l("Провести аудит", "Run audit", "Провести аудит")
            (ui.options.mode == Mode.INTERVIEW || ui.options.questions) && ui.interview == null ->
                l("Создать без уточнений", "Generate without questions", "Створити без уточнень")
            else -> l("Сгенерировать", "Generate", "Згенерувати")
        })
    }
}

@Composable
private fun AdvancedOptions(options: GenerationOptions, enabled: Boolean, change: (GenerationOptions) -> Unit, save: () -> Unit) {
    val languageNames = mapOf(Language.RU to "Русский", Language.EN to "English", Language.UK to "Українська")
    Choice(l("Язык результата", "Output language", "Мова результату"), languageNames.getValue(options.outputLanguage),
        Language.entries, { languageNames.getValue(it) }, enabled = enabled) { change(options.copy(outputLanguage = it)) }
    Choice(l("Формат", "Output format", "Формат"), options.format.name, Format.entries, { it.name }, enabled = enabled) {
        change(options.copy(format = it))
    }
    if (options.format == Format.CUSTOM) Field(options.customFormat, { change(options.copy(customFormat = it)) },
        l("Правила формата", "Format rules", "Правила формату"), lines = 2, limit = 2000, enabled = enabled)
    Field(options.style, { change(options.copy(style = it)) }, l("Стиль изложения", "Writing style", "Стиль викладу"),
        limit = 300, enabled = enabled)
    val detailNames = listOf(l("Кратко", "Brief", "Стисло"), l("Умеренно", "Moderate", "Помірно"), l("Подробно", "Detailed", "Докладно"))
    Choice(l("Техническая детализация", "Technical detail", "Технічна деталізація"),
        detailNames[(options.detail - 1).coerceIn(0, 2)], listOf(1, 2, 3), { detailNames[it - 1] }, enabled = enabled) {
        change(options.copy(detail = it))
    }
    NumberOption(options.maxChars, 100..MAX_TEXT, l("Лимит символов", "Character limit", "Ліміт символів"), enabled) { change(options.copy(maxChars = it)) }
    Toggle(l("Строгий лимит символов", "Enforce character limit", "Суворий ліміт символів"), options.strict, enabled) {
        change(options.copy(strict = it))
    }
    NumberOption(options.outputTokens, 64..12_000, l("Токены на ответ этапа", "Output tokens per stage", "Токени відповіді етапу"), enabled) {
        change(options.copy(outputTokens = it))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Field(options.budget, { change(options.copy(budget = it)) }, l("Бюджет запуска, USD", "Run budget, USD", "Бюджет запуску, USD"),
            Modifier.weight(1f), limit = 18, type = KeyboardType.Decimal, enabled = enabled)
        HelpButton(l("Бюджет", "Budget", "Бюджет"),
            l("Нулевой бюджет допускает бесплатные модели OpenRouter. Для остальных запусков приложение запрашивает разрешение. На каждый этап резервируется оценка стоимости входа и максимального ответа.",
                "A zero budget permits free OpenRouter models. Other runs require approval. Each stage reserves its estimated input and maximum output cost.",
                "Нульовий бюджет дозволяє безплатні моделі OpenRouter. Інші запуски потребують згоди. Для етапу резервується оцінка вартості входу та максимальної відповіді."))
    }
    Toggle(l("Предложить уточняющие вопросы", "Offer clarifying questions", "Запропонувати уточнювальні питання"), options.questions, enabled) {
        change(options.copy(questions = it))
    }
    Toggle(l("Разрешить развитие идеи", "Allow concept development", "Дозволити розвиток ідеї"), options.develop, enabled) {
        change(options.copy(develop = it))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Toggle(l("Экономить токены", "Use fewer tokens", "Заощаджувати токени"),
                options.tokenEfficient || options.mode == Mode.OPTIMIZE, enabled && options.mode != Mode.OPTIMIZE) {
                change(options.copy(tokenEfficient = it))
            }
        }
        HelpButton(l("Экономия токенов", "Token efficiency", "Економія токенів"),
            l("Модель сокращает повторы и общие фразы, сохраняя проверяемые требования. Локальный счётчик даёт приблизительную оценку.",
                "The model trims repetition and filler while retaining verifiable requirements. The local token count is an estimate.",
                "Модель скорочує повтори й загальні фрази, зберігаючи перевірні вимоги. Локальний лічильник дає приблизну оцінку."))
    }
    Text(l("Творческая свобода", "Creative freedom", "Творча свобода") + " · " + (options.creativity * 100).toInt() + "%")
    Slider(options.creativity, { change(options.copy(creativity = it)) }, enabled = enabled)
    if (options.mode == Mode.VARIANTS) Choice(l("Число вариантов", "Number of variants", "Кількість варіантів"),
        options.variants.toString(), (2..6).toList(), { it.toString() }, enabled = enabled) { change(options.copy(variants = it)) }
    TextButton(onClick = save, enabled = enabled) { Text(l("Сохранить как настройки по умолчанию", "Save as generation defaults", "Зберегти як типові налаштування")) }
}

@Composable
private fun NumberOption(value: Int, range: IntRange, title: String, enabled: Boolean, change: (Int) -> Unit) {
    var raw by remember { mutableStateOf(value.toString()) }
    val invalid = raw.toIntOrNull()?.let { it !in range } ?: true
    OutlinedTextField(raw, { next ->
        if (next.length <= 6 && next.all(Char::isDigit)) {
            raw = next
            next.toIntOrNull()?.takeIf { it in range }?.let(change)
        }
    }, Modifier.fillMaxWidth(), label = { Text(title) }, singleLine = true, isError = invalid,
        supportingText = if (invalid) ({ Text("${range.first}–${range.last} · " + l("действует $value", "using $value", "діє $value")) }) else null,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
        enabled = enabled, shape = RoundedCornerShape(14.dp))
}

@Composable
fun RunProgress(ui: UiState) {
    Panel {
        val title = ui.stage?.title?.local() ?: l("Подключение", "Connecting", "Підключення")
        Section(title)
        LinearProgressIndicator(Modifier.fillMaxWidth())
        if (ui.stream.isNotBlank()) Text(ui.stream.takeLast(2400), style = MaterialTheme.typography.bodySmall)
    }
}

fun Settings.replaceProvider(profile: ProviderProfile): Settings =
    copy(providers = providers.map { if (it.id == profile.id) profile else it })
