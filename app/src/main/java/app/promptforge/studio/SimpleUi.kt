package app.promptforge.studio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * The short path through the app, shared by Android and Windows: home actions, the tools list,
 * the studio's automatic mode choice and the interview with ready answers.
 */

/** What the studio picks from the text alone; nothing is sent anywhere to decide this. */
data class ModeSuggestion(val mode: Mode, val kind: PromptKind, val reason: Label, val repository: Boolean = false)

// Android compiles patterns with ICU, which rejects the JVM-only inline flag U. Case folding comes from
// RegexOption.IGNORE_CASE (Unicode-aware on both), and word edges from explicit letter classes instead of \b,
// which is ASCII-only on the JVM next to Cyrillic.
internal const val WORD_START = "(?<![\\p{L}\\p{N}_])"
internal const val WORD_END = "(?![\\p{L}\\p{N}_])"
private val promptMarkers = Regex(
    "^\\s*(#{1,3} |ты\\s*[—-]|you are |act as |роль:|role:|контекст:|context:|задача:|task:|требования:|requirements:|формат ответа|output format|ти\\s*[—-]|завдання:|вимоги:)",
    setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
private val imageWords = Regex("(нарису|изображени|картинк|логотип|иллюстрац|фото|зображенн|малюн|ілюстрац|${WORD_START}image$WORD_END|${WORD_START}photo|${WORD_START}logo$WORD_END|illustration|midjourney|stable diffusion|dall-e)",
    RegexOption.IGNORE_CASE)
private val codeWords = Regex("(${WORD_START}код|функци|баг$WORD_END|ошибк[ау] в|рефактор|скрипт|${WORD_START}api$WORD_END|${WORD_START}code$WORD_END|${WORD_START}bug$WORD_END|function|refactor|script|kotlin|python|javascript|typescript|${WORD_START}sql$WORD_END|${WORD_START}коді?$WORD_END|функці)",
    RegexOption.IGNORE_CASE)
private val githubLink = Regex("(?i)(https?://)?github\\.com/[\\w.-]+/[\\w.-]+")

fun suggestMode(text: String): ModeSuggestion {
    val trimmed = text.trim()
    val lines = trimmed.lines().count { it.isNotBlank() }
    val markers = promptMarkers.findAll(trimmed).count()
    return when {
        githubLink.containsMatchIn(trimmed) && trimmed.length < 400 -> ModeSuggestion(Mode.CREATE, PromptKind.CODING,
            label("Есть ссылка на GitHub: для задачи по репозиторию откройте «Задача в репозитории».",
                "There is a GitHub link: for a repository task open Repository task.",
                "Є посилання на GitHub: для завдання в репозиторії відкрийте «Завдання в репозиторії»."), repository = true)
        markers >= 2 || (markers >= 1 && lines >= 4) || (trimmed.length >= 600 && lines >= 6) -> ModeSuggestion(Mode.IMPROVE, PromptKind.AUTO,
            label("Похоже на готовый промпт — улучшу его и сохраню смысл.", "This looks like a finished prompt — I will improve it and keep its meaning.",
                "Схоже на готовий промпт — поліпшу його й збережу зміст."))
        imageWords.containsMatchIn(trimmed) -> ModeSuggestion(Mode.CREATE, PromptKind.IMAGE,
            label("Похоже на описание картинки — сделаю промпт для генерации изображения.", "This describes a picture — I will write an image-generation prompt.",
                "Схоже на опис зображення — зроблю промпт для генерації зображення."))
        codeWords.containsMatchIn(trimmed) -> ModeSuggestion(Mode.CREATE, PromptKind.CODING,
            label("Задача про код — сделаю промпт для ассистента-программиста.", "A coding task — I will write a prompt for a coding assistant.",
                "Завдання про код — зроблю промпт для асистента-програміста."))
        else -> ModeSuggestion(Mode.CREATE, PromptKind.AUTO,
            label("Идея своими словами — превращу её в подробный промпт.", "An idea in your own words — I will turn it into a detailed prompt.",
                "Ідея своїми словами — перетворю її на докладний промпт."))
    }
}

/** Auto choice changes only what it set itself: the two everyday modes and the kinds it picks. */
fun GenerationOptions.withSuggestion(suggestion: ModeSuggestion): GenerationOptions =
    if (mode !in setOf(Mode.CREATE, Mode.IMPROVE) || kind !in setOf(PromptKind.AUTO, PromptKind.IMAGE, PromptKind.CODING)) this
    else copy(mode = suggestion.mode, kind = suggestion.kind)

/** First-run model: a free one with the largest context, so the first prompt costs nothing. */
fun freeDefault(models: List<Model>): Model? = models.filter { it.free }.maxWithOrNull(compareBy<Model> { it.context ?: 0 }.thenBy { it.id })

enum class HomeAction(val title: Label, val note: Label, val glyph: String) {
    WRITE(label("Написать промпт", "Write a prompt", "Написати промпт"),
        label("Опишите задачу своими словами", "Describe the task in your own words", "Опишіть завдання своїми словами"), "STUDIO"),
    IMPROVE(label("Улучшить мой промпт", "Improve my prompt", "Поліпшити мій промпт"),
        label("Вставьте готовый промпт", "Paste a prompt you already have", "Вставте готовий промпт"), "EDITOR"),
    REPO(label("Промпт по репозиторию GitHub", "Prompt for a GitHub repository", "Промпт для репозиторію GitHub"),
        label("Задача для агента в вашем проекте", "A task for an agent in your project", "Завдання для агента у вашому проєкті"), "REPO"),
    APP(label("Программа с нуля", "App from scratch", "Програма з нуля"),
        label("План и промпты по этапам", "A plan and prompts for each phase", "План і промпти за етапами"), "APP"),
    ASSISTANT(label("Спросить помощника", "Ask the assistant", "Запитати помічника"),
        label("Вопрос о промптах или приложении", "A question about prompts or the app", "Питання про промпти чи застосунок"), "ASSISTANT")
}

@Composable
fun HomeContent(draft: String, act: (HomeAction) -> Unit, resume: () -> Unit) {
    Page {
        Heading(l("Что сделать?", "What would you like to do?", "Що зробити?"))
        if (draft.isNotBlank()) OutlinedCard(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = resume),
            shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(l("Продолжить черновик", "Continue the draft", "Продовжити чернетку"), fontWeight = FontWeight.SemiBold)
                Text(draft.lineSequence().first().take(120), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        HomeAction.entries.forEach { action -> ActionCard(action.title.local(), action.note.local(), action.glyph) { act(action) } }
    }
}

@Composable
fun ActionCard(title: String, note: String, glyph: String, open: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open), shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Glyph(glyph, MaterialTheme.colorScheme.onPrimaryContainer, Modifier.size(24.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

val Screen.note: Label get() = when (this) {
    Screen.REPO -> label("Промпт для агента по вашему репозиторию GitHub", "A prompt for an agent from your GitHub repository", "Промпт для агента за вашим репозиторієм GitHub")
    Screen.APP -> label("План новой программы и промпты по этапам", "A plan for a new app and prompts per phase", "План нової програми й промпти за етапами")
    Screen.MASTER -> label("Мастер-промпт и мета-промпт без AI", "Master and meta prompts without AI", "Майстер-промпт і мета-промпт без AI")
    Screen.ASSISTANT -> label("Вопросы о промптах и приложении", "Questions about prompts and the app", "Питання про промпти й застосунок")
    Screen.COMPARE -> label("Две версии рядом и разница", "Two versions side by side", "Дві версії поруч і різниця")
    Screen.ANALYTICS -> label("Запуски, токены и расходы", "Runs, tokens and spending", "Запуски, токени й витрати")
    Screen.HELP -> label("Как пользоваться приложением", "How to use the app", "Як користуватися застосунком")
    else -> label("", "", "")
}

@Composable
fun ToolsContent(screens: List<Screen>, open: (Screen) -> Unit) {
    Page {
        Heading(l("Инструменты", "Tools", "Інструменти"))
        screens.forEach { screen -> ActionCard(screen.title.local(), screen.note.local(), screen.name) { open(screen) } }
    }
}

/** History, templates and projects as tabs of one Library section. */
@Composable
fun LibraryTabs(current: Screen, open: (Screen) -> Unit) {
    val index = libraryScreens.indexOf(current).coerceAtLeast(0)
    SecondaryTabRow(selectedTabIndex = index) {
        libraryScreens.forEach { screen ->
            Tab(selected = screen == current, onClick = { open(screen) }, text = {
                Text(if (screen == Screen.LIBRARY) l("Шаблоны", "Templates", "Шаблони") else screen.title.local(), maxLines = 1)
            })
        }
    }
}

/** One line under the text field: what the studio chose and why, with a way to change it. */
@Composable
fun ModeHint(options: GenerationOptions, suggestion: ModeSuggestion?, auto: Boolean, change: () -> Unit, openRepo: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(l("Режим", "Mode", "Режим") + ": " + options.mode.title.local() +
                (if (options.kind != PromptKind.AUTO) " · " + options.kind.title.local() else ""),
                style = MaterialTheme.typography.labelLarge)
            val reason = suggestion?.takeIf { auto }?.reason?.local()
                ?: l("Выбрано вами", "Chosen by you", "Вибрано вами")
            Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = change) { Text(l("Сменить", "Change", "Змінити")) }
    }
    if (suggestion?.repository == true) OutlinedButton(onClick = openRepo, modifier = Modifier.fillMaxWidth()) {
        Text(Screen.REPO.title.local())
    }
}

/** Every mode, for the "Change" button; picking one turns the automatic choice off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModePicker(current: Mode, dismiss: () -> Unit, auto: () -> Unit, pick: (Mode) -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(l("Режим работы", "Mode", "Режим роботи")) },
        text = {
            // Chips first and a scrollable body: on a phone the help text alone fills the dialog.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mode.entries.forEach { mode ->
                        FilterChip(selected = mode == current, onClick = { pick(mode) }, label = { Text(mode.title.local()) })
                    }
                }
                Text(modeHelp(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = auto) { Text(l("Подбирать автоматически", "Choose automatically", "Добирати автоматично")) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(l("Закрыть", "Close", "Закрити")) } })
}

@Composable
fun ExpertToggle(expert: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Toggle(l("Экспертный вид", "Expert view", "Експертний вигляд"), expert, change = change) }
        HelpButton(l("Экспертный вид", "Expert view", "Експертний вигляд"), l(
            "Студия сразу показывает все режимы и параметры. В обычном виде приложение подбирает режим само, а параметры спрятаны в «Дополнительно».",
            "The studio shows every mode and option at once. In the normal view the app picks the mode itself and options sit under More options.",
            "Студія одразу показує всі режими й параметри. У звичайному вигляді застосунок добирає режим сам, а параметри сховано в «Додатково»."))
    }
}

/** First run in three steps: language, then an OpenRouter key or work without AI, then the first prompt. */
@Composable
fun Onboarding(connected: Boolean, connecting: Boolean, setLanguage: (Language) -> Unit, connect: (String) -> Unit, finish: (String?) -> Unit) {
    var step by remember { mutableIntStateOf(1) }
    var key by remember { mutableStateOf("") }
    var idea by remember { mutableStateOf("") }
    var offline by remember { mutableStateOf(false) }
    LaunchedEffect(connected) { if (connected && step == 2) step = 3 }
    Page {
        Text(l("Шаг", "Step", "Крок") + " $step / 3", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        when (step) {
            1 -> {
                Heading("PromptForge AI", "Выберите язык · Choose a language · Оберіть мову")
                listOf(Language.RU to "Русский", Language.EN to "English", Language.UK to "Українська").forEach { (language, name) ->
                    OutlinedButton(onClick = { setLanguage(language); step = 2 }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(name) }
                }
            }
            2 -> {
                Heading(l("Подключите AI", "Connect AI", "Підключіть AI"), l(
                    "Нужен ключ OpenRouter: зарегистрируйтесь на openrouter.ai, откройте Keys и создайте ключ. Приложение само выберет бесплатную модель. Ключ хранится зашифрованным только на этом устройстве.",
                    "You need an OpenRouter key: sign up at openrouter.ai, open Keys and create one. The app picks a free model for you. The key is stored encrypted on this device only.",
                    "Потрібен ключ OpenRouter: зареєструйтеся на openrouter.ai, відкрийте Keys і створіть ключ. Застосунок сам вибере безплатну модель. Ключ зберігається зашифрованим лише на цьому пристрої."))
                OutlinedTextField(key, { key = it.take(4096) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(l("Ключ OpenRouter", "OpenRouter key", "Ключ OpenRouter")) },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                Button(onClick = { connect(key) }, enabled = key.isNotBlank() && !connecting, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    if (connecting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(l("Подключить", "Connect", "Підключити"))
                }
                TextButton(onClick = { offline = true; step = 3 }, modifier = Modifier.fillMaxWidth()) {
                    Text(l("Работать без AI", "Work without AI", "Працювати без AI"))
                }
                Text(l("Без AI доступны редактор, шаблоны, конструкторы и «Задача в репозитории». Ключ можно добавить позже в настройках.",
                    "Without AI you still have the editor, templates, builders and Repository task. You can add a key later in Settings.",
                    "Без AI доступні редактор, шаблони, конструктори й «Завдання в репозиторії». Ключ можна додати пізніше в налаштуваннях."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                Heading(l("Первый промпт", "Your first prompt", "Перший промпт"), l(
                    "Опишите задачу своими словами — остальное приложение подберёт само.",
                    "Describe the task in your own words — the app chooses the rest.",
                    "Опишіть завдання своїми словами — решту застосунок добере сам."))
                Field(idea, { idea = it }, l("Например: письмо клиенту об изменении сроков", "For example: an email to a client about a new deadline",
                    "Наприклад: лист клієнтові про зміну термінів"), lines = 3, maxLines = 8, limit = MAX_TEXT)
                Button(onClick = { finish(idea) }, enabled = idea.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(if (offline) l("Открыть в студии", "Open in the studio", "Відкрити в студії") else l("Создать промпт", "Create prompt", "Створити промпт"))
                }
                TextButton(onClick = { finish(null) }, modifier = Modifier.fillMaxWidth()) { Text(l("Пропустить", "Skip", "Пропустити")) }
            }
        }
    }
}

/** Clarifying questions; each offers ready answers and its first one is used if the field stays empty. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InterviewPanel(interview: Interview, enabled: Boolean, answer: (String, String) -> Unit) {
    Panel {
        Section(l("Уточняющие вопросы", "Clarifying questions", "Уточнювальні питання"),
            l("Ответьте только на то, что знаете. Пустой ответ заменит вариант по умолчанию.",
                "Answer only what you know. An empty answer uses the default option.",
                "Відповідайте лише на те, що знаєте. Порожня відповідь використає варіант за замовчуванням."))
        interview.questions.forEach { question ->
            val current = interview.answers.firstOrNull { it.first == question }?.second.orEmpty()
            val options = interview.choices[question].orEmpty()
            Text(question, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (options.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEachIndexed { index, option ->
                    FilterChip(selected = current == option, enabled = enabled,
                        onClick = { answer(question, if (current == option) "" else option) },
                        label = { Text(if (index == 0) option + " · " + l("по умолчанию", "default", "за замовчуванням") else option) })
                }
            }
            Field(current, { answer(question, it) },
                if (options.isEmpty()) l("Ответ можно пропустить", "Optional answer", "Відповідь можна пропустити")
                else l("Свой ответ", "Your own answer", "Своя відповідь"),
                lines = 1, maxLines = 5, limit = 3000, enabled = enabled)
        }
    }
}
