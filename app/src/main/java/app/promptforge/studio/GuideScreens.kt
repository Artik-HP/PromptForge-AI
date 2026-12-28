package app.promptforge.studio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The Help and Compare screens, shared by Android and Windows. */

/** [prompt] is what the editor holds now, unsaved edits included. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompareContent(prompt: Prompt?, archive: Archive, open: (Screen) -> Unit) {
    val after = prompt?.body.orEmpty()
    val saved = archive.prompts.firstOrNull { it.id == prompt?.id && it.body != after }
    val sources = mutableListOf<Pair<String, String>>()
    if (saved != null) sources += l("Сохранённый текст", "Saved text", "Збережений текст") to saved.body
    val original = prompt?.original.orEmpty()
    if (original.isNotBlank()) sources += l("Исходная идея", "Original idea", "Початкова ідея") to original
    prompt?.revisions?.filter { it.body.isNotBlank() }?.forEachIndexed { index, revision ->
        sources += l("Предыдущая версия", "Earlier version", "Попередня версія") + " ${index + 1} · ${displayTime(revision.time)}" to revision.body
    }
    if (sources.isEmpty()) sources += l("Пустой текст", "Empty text", "Порожній текст") to ""
    var source by remember(prompt?.id, after) { mutableIntStateOf(0) }
    val sourceIndex = source.coerceIn(sources.indices)
    val before = sources[sourceIndex].second
    val diff = remember(before, after) { diffBlocks(comparePrompts(before, after)) }
    val statuses = mapOf(DiffType.ADDED to l("Добавлено", "Added", "Додано"),
        DiffType.CHANGED to l("Изменено", "Changed", "Змінено"), DiffType.REMOVED to l("Удалено", "Removed", "Видалено"))
    val names = listOf(l("Различия", "Diff", "Відмінності"), l("До", "Before", "До"), l("После", "After", "Після"))
    var selected by remember(prompt?.id) { mutableIntStateOf(0) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Heading(Screen.COMPARE.title.local(), prompt?.title, HelpTopic.COMPARE)
            if (prompt != null) {
                Choice(l("С чем сравнить", "Comparison baseline", "З чим порівняти"), sources[sourceIndex].first,
                    sources.indices.toList(), { sources[it].first }) { source = it }
                val estimate = remember(before, after) { "~${tokenEstimate(before)} → ~${tokenEstimate(after)}" }
                Text(l("Оценка токенов", "Estimated tokens", "Оцінка токенів") + " · " + estimate,
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEachIndexed { index, name -> FilterChip(selected == index, { selected = index }, { Text(name) }) }
                }
            }
        } }
        if (prompt == null) item {
            Panel {
                Text(l("Выберите промпт в истории или редакторе.", "Choose a prompt in history or the editor.", "Виберіть промпт в історії або редакторі."))
                TextButton(onClick = { open(Screen.HISTORY) }) { Text(Screen.HISTORY.title.local()) }
            }
        } else if (selected == 0) {
            items(diff) { block ->
                val type = block.first().type
                if (type != DiffType.SAME) Panel {
                    Text(statuses.getValue(type), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.forEach { line ->
                                if (type != DiffType.ADDED) Text("− " + line.old, color = MaterialTheme.colorScheme.error)
                                if (type != DiffType.REMOVED) Text("+ " + line.new, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                } else SelectionContainer { Text(block.joinToString("\n") { it.old }, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        } else item { Panel { SelectionContainer { Text(if (selected == 1) before else after) } } }
    }
}

@Composable
fun displayTime(time: Long): String = java.text.DateFormat.getDateTimeInstance(
    java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT,
    java.util.Locale.forLanguageTag(LocalLanguage.current.name.lowercase())
).format(java.util.Date(time))

private val chapters = listOf(
    label("Первый запуск", "First run", "Перший запуск") to label(
        "Первый запуск — три шага: язык, ключ OpenRouter (или «Работать без AI») и первый промпт. После «Подключить» приложение само проверит ключ и выберет бесплатную модель. Внизу пять разделов: Главная, Студия, Редактор, Библиотека и Инструменты. Шестерёнка открывает настройки. Рядом с полями есть кнопка «?»: она объясняет, для чего нужно поле, как его заполнить, и показывает пример.",
        "The first run has three steps: language, an OpenRouter key (or Work without AI) and your first prompt. Connect checks the key and picks a free model for you. There are five sections: Home, Studio, Editor, Library and Tools; the gear opens Settings. The “?” next to a field explains what it is for, how to fill it in and shows an example.",
        "Перший запуск — три кроки: мова, ключ OpenRouter (або «Працювати без AI») і перший промпт. Після «Підключити» застосунок сам перевірить ключ і вибере безплатну модель. Є п’ять розділів: Головна, Студія, Редактор, Бібліотека та Інструменти. Шестерня відкриває налаштування. Поруч із полями є кнопка «?»: вона пояснює, для чого потрібне поле, як його заповнити, і показує приклад."),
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
        "Без интернета и ключа работает всё, кроме ответов модели: «Без AI» создаёт промпт по правилам на устройстве, во всех режимах. Такой промпт сохраняет ваши слова, добавляет нужные разделы и помечает пробелы. Перевод на другой язык возможен только с AI. В редакторе «Проверить и исправить» находит слабые места и исправляет их, «Заполнить пробелы» спрашивает недостающее, а «Ещё» содержит остальные действия с пояснениями. На Android текст можно передать через «Поделиться» или меню выделенного текста.",
        "Everything except model answers works without a network or a key: Without AI builds a prompt by rules on the device, in every mode. It keeps your words, adds the sections it needs and marks the gaps. Translation needs AI. In the editor, Check and fix finds weak spots and repairs them, Fill the gaps asks for what is missing, and More holds the other actions with explanations. On Android you can send text through Share or the text selection menu.",
        "Без інтернету й ключа працює все, крім відповідей моделі: «Без AI» створює промпт за правилами на пристрої, у всіх режимах. Такий промпт зберігає ваші слова, додає потрібні розділи й позначає прогалини. Переклад іншою мовою можливий лише з AI. У редакторі «Перевірити й виправити» знаходить слабкі місця й виправляє їх, «Заповнити прогалини» питає про відсутнє, а «Ще» містить інші дії з поясненнями. На Android текст можна передати через «Поділитися» або меню виділеного тексту."),
    label("Мастер-промпты и AI-помощник", "Master prompts and the AI assistant", "Майстер-промпти та AI-помічник") to label(
        "Мастер-промпт — многоразовая инструкция: роль, цель, правила, порядок работы, переменные {{…}}, формат и проверки. Конструктор в разделе «Инструменты» собирает его без AI; режим «Мастер-промпт» в студии строит его моделью. AI-помощник отвечает на вопросы о промптах моделью OpenRouter или вашего API. Модель помощника выбирается отдельно, бесплатные модели работают при бюджете $0, платные спрашивают разрешение перед каждым вопросом. Предложенный промпт можно открыть в редакторе или студии.",
        "A master prompt is a reusable instruction: role, mission, rules, workflow, {{…}} variables, output format and checks. The builder under Tools assembles one without AI; the studio's Master prompt mode drafts one with a model. The AI assistant answers prompt questions with an OpenRouter or custom API model. Its model is chosen separately; free models work with a $0 budget and paid ones ask before every question. Open a proposed prompt in the editor or studio.",
        "Майстер-промпт — багаторазова інструкція: роль, мета, правила, порядок роботи, змінні {{…}}, формат і перевірки. Конструктор у розділі «Інструменти» збирає його без AI; режим «Майстер-промпт» у студії будує його моделлю. AI-помічник відповідає на питання про промпти моделлю OpenRouter або вашого API. Модель помічника вибирається окремо, безплатні працюють за бюджету $0, платні питають дозвіл перед кожним питанням. Запропонований промпт можна відкрити в редакторі чи студії."),
    label("Мета-промпты, цепочки и виды промптов", "Meta prompts, chains and prompt kinds", "Мета-промпти, ланцюжки та види промптів") to label(
        "Мета-промпт — инструкция, по которой нейросеть сама пишет промпты для целого класса задач. Его можно собрать без AI на экране «Мастер и мета» или построить моделью в режиме «Мета-промпт». Режим «Цепочка» делит работу на 2–8 промптов, где каждый шаг получает результат предыдущего как {{previous}}. «Вид промпта» в студии добавляет правила нужного вида: системный, для агента, для кода, изображение, исследование, извлечение данных, текст или диалог. Переключатели «примеры» и «самопроверка» добавляют в результат образцы и список проверки перед ответом.",
        "A meta prompt makes a model write prompts for a whole class of tasks. Build one without AI on the Master & meta screen or with a model in Meta prompt mode. Chain mode splits work into 2–8 prompts where each step receives the previous result as {{previous}}. Prompt kind in the studio adds the conventions of a system, agent, coding, image, research, extraction, writing or conversation prompt. The examples and self-check switches add samples and a pre-answer checklist.",
        "Мета-промпт — інструкція, за якою нейромережа сама пише промпти для цілого класу завдань. Його можна зібрати без AI на екрані «Майстер і мета» або побудувати моделлю в режимі «Мета-промпт». Режим «Ланцюжок» ділить роботу на 2–8 промптів, де кожен крок отримує результат попереднього як {{previous}}. «Вид промпту» в студії додає правила потрібного виду: системний, для агента, для коду, зображення, дослідження, витягування даних, текст або діалог. Перемикачі «приклади» й «самоперевірка» додають зразки та список перевірки перед відповіддю."),
    label("Программа с нуля", "App from scratch", "Програма з нуля") to label(
        "Экран «Программа с нуля» собирает без AI промпт для Claude Code, Codex, Cursor, Copilot или чат-модели: агент создаёт программу в пустом репозитории и проходит этапы — план, каркас, данные, функции, интерфейс, надёжность, тесты и выпуск. Уровень «Прототип», «Нормальная версия» или «Промышленная» определяет число этапов. Результат бывает одним промптом или отдельным промптом на каждый этап; «Сохранить этапы» создаёт проект и записывает промпты в историю. Пустые поля становятся пометками [PLACEHOLDER: …], которые кнопка «Заполнить пробелы» в редакторе соберёт в один список.",
        "The App from scratch screen builds, without AI, a prompt for Claude Code, Codex, Cursor, Copilot or a chat model: the agent creates the app in an empty repository and works through plan, skeleton, data, features, interface, reliability, tests and release. The Prototype, Solid release or Production level sets the number of phases. The result is one prompt or a prompt per phase; Save phases creates a project and stores the prompts in history. Empty fields become [PLACEHOLDER: …] markers that Fill the gaps in the editor collects into one list.",
        "Екран «Програма з нуля» збирає без AI промпт для Claude Code, Codex, Cursor, Copilot або чат-моделі: агент створює програму в порожньому репозиторії й проходить етапи — план, каркас, дані, функції, інтерфейс, надійність, тести й випуск. Рівень «Прототип», «Нормальна версія» або «Промислова» визначає кількість етапів. Результат — один промпт або окремий промпт на кожен етап; «Зберегти етапи» створює проєкт і записує промпти в історію. Порожні поля стають позначками [PLACEHOLDER: …], які кнопка «Заповнити прогалини» в редакторі збере в один список."),
    label("Практика Prompt Engineering", "Prompt engineering practice", "Практика Prompt Engineering") to label(
        "Черновик: «Сделай отчёт по продажам». Рабочий промпт: «Ты аналитик магазина. По CSV с полями date, category, revenue посчитай месячную выручку по категориям. Пропуски пометь отдельно. Выведи таблицу month, category, revenue и проверь совпадение общей суммы с исходными строками». Сравните результаты обоих промптов на одном наборе данных. Добавляйте только требования, которые сможете проверить.",
        "Rough idea: “Make a sales report.” Better prompt: “Act as a retail analyst. Use the CSV fields date, category and revenue to compute monthly revenue by category. Report missing values separately. Return month, category and revenue, and reconcile totals to the input rows.” Compare both prompts on the same sample.",
        "Чернетка: «Зроби звіт про продажі». Робочий промпт: «Ти аналітик магазину. За CSV із date, category і revenue порахуй місячний дохід за категоріями. Вкажи пропуски окремо. Поверни таблицю month, category, revenue і звір підсумок із вхідними рядками». Порівняй результати на одному наборі даних."),
    label("Контекст и проверка", "Context and verification", "Контекст і перевірка") to label(
        "Сначала задайте цель, данные и формат результата. Добавьте ограничения и конкретные проверки. Для длинной задачи используйте проект и интервью. Аудит даёт ориентировочную оценку. Проверьте критичные утверждения на реальных примерах и держите чувствительные данные вне текста онлайн-запросов.",
        "Start with a goal, inputs and output shape. Add constraints and concrete checks. Use projects and Interview for longer tasks. Audit scores are heuristic. Verify important claims against real examples and keep sensitive data out of online requests.",
        "Спочатку визначте мету, дані й формат. Додайте обмеження та конкретні перевірки. Для довгих завдань використовуйте проєкти й Інтерв’ю. Аудит дає орієнтовні оцінки. Перевіряйте критичні твердження й не передавайте чутливі дані онлайн."),
    label("Что проверяет приложение", "What the app checks", "Що перевіряє застосунок") to label(
        "После ответа AI приложение на устройстве сверяет его с вашим текстом: на месте ли числа, даты, ссылки, имена файлов и цитаты, не нарушены ли лимит, язык и число вариантов. Если что-то потеряно, уходит один дополнительный запрос в пределах того же бюджета, и остаётся лучший ответ. Итог виден в редакторе в блоке «Как получился промпт». Отключить дополнительный запрос можно в студии: «Как работает AI» → «Проверять ответ и исправлять потери».",
        "After an AI answer the app compares it with your text on the device: numbers, dates, links, file names and quotes must survive, and the limit, language and number of variants must hold. If something is lost, one extra request is sent within the same budget and the better answer stays. The editor shows the outcome under How this prompt was made. Turn the extra request off in the studio: How AI works → Check the answer and repair losses.",
        "Після відповіді AI застосунок на пристрої звіряє її з вашим текстом: чи на місці числа, дати, посилання, імена файлів і цитати, чи не порушено ліміт, мову та кількість варіантів. Якщо щось втрачено, надсилається один додатковий запит у межах того самого бюджету, і лишається краща відповідь. Підсумок видно в редакторі в блоці «Як вийшов промпт». Вимкнути додатковий запит можна в студії: «Як працює AI» → «Перевіряти відповідь і виправляти втрати».")
)

private val firstSteps = listOf(
    label("Опишите задачу в студии своими словами или возьмите пример.", "Describe the task in the studio in your own words or take an example.", "Опишіть завдання в студії своїми словами або візьміть приклад."),
    label("Нажмите «Создать промпт». Если приложение спросит, чего не хватает, ответьте на то, что знаете.", "Press Create prompt. If the app asks what is missing, answer what you know.", "Натисніть «Створити промпт». Якщо застосунок запитає, чого бракує, дайте відповідь на те, що знаєте."),
    label("В редакторе заполните пробелы, скопируйте текст и вставьте его в свою нейросеть.", "In the editor fill the gaps, copy the text and paste it into your AI.", "У редакторі заповніть прогалини, скопіюйте текст і вставте його у свою нейромережу.")
)

@Composable
fun HelpContent(open: (Screen) -> Unit) {
    val language = LocalLanguage.current
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf<String?>(null) }
    val topics = HelpTopic.entries.map { topic -> topic.title to listOf(topic.why, topic.how) }
    fun matches(title: Label, texts: List<Label>) = query.isBlank() || (texts + title).any { it[language].contains(query.trim(), ignoreCase = true) }
    @Composable fun entry(key: String, title: String, body: @Composable () -> Unit) {
        val shown = expanded == key
        Panel {
            Text(title + if (shown) "  −" else "  +", Modifier.fillMaxWidth().clickable { expanded = if (shown) null else key }.padding(vertical = 4.dp),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            if (shown) body()
        }
    }
    Page {
        Heading(Screen.HELP.title.local(), l("Короткие объяснения с примерами", "Short explanations with examples", "Короткі пояснення з прикладами"))
        Panel {
            Section(l("С чего начать", "Where to start", "З чого почати"))
            firstSteps.forEachIndexed { index, step -> Text("${index + 1}. ${step[language]}", style = MaterialTheme.typography.bodyMedium) }
            Button(onClick = { open(Screen.STUDIO) }) { Text(l("Открыть студию", "Open the studio", "Відкрити студію")) }
        }
        Field(query, { query = it }, l("Поиск по справке", "Search help", "Пошук у довідці"), limit = 100)
        val shownChapters = chapters.filter { (title, text) -> matches(title, listOf(text)) }
        if (shownChapters.isNotEmpty()) Text(l("Темы", "Topics", "Теми"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        shownChapters.forEach { (title, text) -> entry("chapter ${title.en}", title[language]) { Text(text[language], style = MaterialTheme.typography.bodyMedium) } }
        val shownTopics = HelpTopic.entries.filterIndexed { index, _ -> matches(topics[index].first, topics[index].second) }
        if (shownTopics.isNotEmpty()) Text(l("Поля и кнопки", "Fields and buttons", "Поля та кнопки"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        shownTopics.forEach { topic -> entry(topic.name, topic.title[language]) { TopicText(topic) } }
        if (shownChapters.isEmpty() && shownTopics.isEmpty()) Text(l("Ничего не найдено.", "Nothing found.", "Нічого не знайдено."))
    }
}
