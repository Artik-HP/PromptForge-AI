package app.promptforge.studio

import kotlinx.serialization.Serializable

/**
 * Offline builder of a prompt that takes an AI coding agent from an empty repository to a usable release.
 * Everything here is assembled from the user's own fields; nothing is sent anywhere.
 */
private fun t(ru: String, en: String, uk: String) = label(ru, en, uk)

enum class AppPlatform(val title: Label, val release: Label) {
    ANDROID(t("Android", "Android", "Android"), t(
        "Android: релизный APK или AAB, ключ подписи вне репозитория, минимальная версия Android и разрешения описаны в README.",
        "Android: release APK or AAB, signing key kept outside the repository, minimum Android version and permissions documented in the README.",
        "Android: релізний APK або AAB, ключ підпису поза репозиторієм, мінімальну версію Android і дозволи описано в README.")),
    IOS(t("iOS", "iOS", "iOS"), t(
        "iOS: сборка в Xcode, сертификаты и профили вне репозитория, минимальная версия iOS указана.",
        "iOS: Xcode build, certificates and profiles kept outside the repository, minimum iOS version stated.",
        "iOS: збирання в Xcode, сертифікати й профілі поза репозиторієм, мінімальну версію iOS зазначено.")),
    WINDOWS(t("Windows", "Windows", "Windows"), t(
        "Windows: установщик (MSI или EXE) и переносимый ZIP, данные пользователя в профиле пользователя.",
        "Windows: an installer (MSI or EXE) and a portable ZIP, user data stored in the user profile.",
        "Windows: інсталятор (MSI або EXE) і переносний ZIP, дані користувача в профілі користувача.")),
    MACOS(t("macOS", "macOS", "macOS"), t(
        "macOS: пакет .dmg или .pkg и инструкция первого запуска.",
        "macOS: a .dmg or .pkg package and first-launch instructions.",
        "macOS: пакет .dmg або .pkg та інструкція першого запуску.")),
    LINUX(t("Linux", "Linux", "Linux"), t(
        "Linux: пакет или AppImage и инструкция установки.",
        "Linux: a package or AppImage and installation instructions.",
        "Linux: пакет або AppImage та інструкція встановлення.")),
    WEB(t("Веб", "Web", "Веб"), t(
        "Веб: продакшен-сборка, адаптивная вёрстка от 360 px, инструкция развёртывания.",
        "Web: production build, responsive layout from 360 px, deployment instructions.",
        "Веб: продакшн-збірка, адаптивна верстка від 360 px, інструкція розгортання.")),
    BACKEND(t("Сервер / API", "Server / API", "Сервер / API"), t(
        "Сервер: описанный контракт API, миграции базы данных, настройки через переменные окружения, Dockerfile.",
        "Server: a documented API contract, database migrations, configuration through environment variables, a Dockerfile.",
        "Сервер: описаний контракт API, міграції бази даних, налаштування через змінні середовища, Dockerfile.")),
    CLI(t("Консоль", "Command line", "Консоль"), t(
        "Консоль: справка --help, понятные коды выхода, установка одной командой.",
        "Command line: --help output, meaningful exit codes, one-command installation.",
        "Консоль: довідка --help, зрозумілі коди виходу, встановлення однією командою.")),
    TELEGRAM(t("Telegram-бот", "Telegram bot", "Telegram-бот"), t(
        "Telegram-бот: токен из переменной окружения, список команд в /help, состояние переживает перезапуск.",
        "Telegram bot: token from an environment variable, commands listed in /help, state survives a restart.",
        "Telegram-бот: токен зі змінної середовища, перелік команд у /help, стан переживає перезапуск."))
}

enum class AppAgent(val title: Label, val workflow: Label) {
    CLAUDE_CODE(t("Claude Code", "Claude Code", "Claude Code"), AGENT_IN_REPO),
    CODEX(t("OpenAI Codex", "OpenAI Codex", "OpenAI Codex"), AGENT_IN_REPO),
    CURSOR(t("Cursor", "Cursor", "Cursor"), EDITOR_AGENT),
    COPILOT(t("GitHub Copilot", "GitHub Copilot", "GitHub Copilot"), EDITOR_AGENT),
    CHAT(t("Чат-модель", "Chat model", "Чат-модель"), t(
        "Ты не запускаешь код. Выдавай файлы целиком с путями и команды для проверки. После каждого этапа жди моего подтверждения, что сборка и проверки прошли.",
        "You cannot run code. Give complete files with their paths and the commands to verify them. After each phase wait for my confirmation that the build and checks passed.",
        "Ти не запускаєш код. Видавай файли повністю зі шляхами й команди для перевірки. Після кожного етапу чекай мого підтвердження, що збірка й перевірки пройшли."))
}

private val AGENT_IN_REPO get() = t(
    "Работай прямо в репозитории: создавай файлы, сам запускай сборку, тесты и линтер. Закончив этап и проверив его, сделай коммит с понятным сообщением.",
    "Work directly in the repository: create files and run the build, tests and linter yourself. After a phase is finished and verified, commit it with a clear message.",
    "Працюй просто в репозиторії: створюй файли, сам запускай збірку, тести й лінтер. Завершивши й перевіривши етап, зроби коміт зі зрозумілим повідомленням.")
private val EDITOR_AGENT get() = t(
    "Работай в открытом проекте. Перед правками перечисли файлы, которые изменишь, после этапа дай команды для проверки.",
    "Work in the open project. Before editing, list the files you will change; after each phase give the commands to verify it.",
    "Працюй у відкритому проєкті. Перед правками перелічи файли, які зміниш, після етапу дай команди для перевірки.")

enum class AppLevel(val title: Label, val hint: Label) {
    MVP(t("Прототип", "Prototype", "Прототип"), t(
        "Главные функции работают, остальное можно доделать позже.",
        "The main features work; the rest can come later.",
        "Головні функції працюють, решту можна доробити пізніше.")),
    RELEASE(t("Нормальная версия", "Solid release", "Нормальна версія"), t(
        "Готово для людей: тесты, обработка ошибок, установщик и документация.",
        "Ready for people: tests, error handling, an installer and documentation.",
        "Готово для людей: тести, обробка помилок, інсталятор і документація.")),
    PRODUCTION(t("Промышленная", "Production", "Промислова"), t(
        "Плюс CI, мониторинг ошибок, резервные копии и план обновлений.",
        "Plus CI, error monitoring, backups and an update plan.",
        "Плюс CI, моніторинг помилок, резервні копії та план оновлень."))
}

enum class AppLayout(val title: Label, val hint: Label) {
    SINGLE(t("Один промпт", "One prompt", "Один промпт"), t(
        "Агент получает весь план сразу и идёт по этапам сам.",
        "The agent gets the whole plan at once and works through the phases.",
        "Агент отримує весь план одразу й іде етапами сам.")),
    PHASES(t("Промпт на каждый этап", "A prompt per phase", "Промпт на кожен етап"), t(
        "Отдельный самостоятельный промпт на каждый этап: отправляйте их по очереди.",
        "A standalone prompt for every phase: send them one after another.",
        "Окремий самостійний промпт на кожен етап: надсилайте їх по черзі."))
}

@Serializable
data class AppSpec(
    val name: String = "",
    val idea: String = "",
    val audience: String = "",
    val platforms: Set<AppPlatform> = emptySet(),
    val stack: String = "",
    val features: String = "",
    val data: String = "",
    val integrations: String = "",
    val quality: String = "",
    val constraints: String = "",
    val agent: AppAgent = AppAgent.CLAUDE_CODE,
    val level: AppLevel = AppLevel.RELEASE,
    val layout: AppLayout = AppLayout.SINGLE
) {
    fun texts() = listOf(name, idea, audience, stack, features, data, integrations, quality, constraints)
    val blank: Boolean get() = texts().all { it.isBlank() } && platforms.isEmpty()
    fun edited(index: Int, value: String) = when (index) {
        0 -> copy(name = value)
        1 -> copy(idea = value)
        2 -> copy(audience = value)
        3 -> copy(stack = value)
        4 -> copy(features = value)
        5 -> copy(data = value)
        6 -> copy(integrations = value)
        7 -> copy(quality = value)
        8 -> copy(constraints = value)
        else -> this
    }
}

/** Titles and hints of the text fields, in [AppSpec.texts] order. */
val appFields = listOf(
    t("Название", "Name", "Назва") to t("Как называется программа.", "What the app is called.", "Як називається програма."),
    t("Идея и назначение", "Idea and purpose", "Ідея та призначення") to t("Какую задачу решает, 2–5 предложений.", "What problem it solves, 2–5 sentences.", "Яке завдання розв’язує, 2–5 речень."),
    t("Пользователи", "Users", "Користувачі") to t("Кто и в какой ситуации ей пользуется.", "Who uses it and in what situation.", "Хто і в якій ситуації нею користується."),
    t("Стек технологий", "Technology stack", "Стек технологій") to t("Пусто — агент предложит стек и обоснует выбор.", "Empty means the agent proposes and justifies a stack.", "Порожньо — агент запропонує стек і обґрунтує вибір."),
    t("Функции", "Features", "Функції") to t("По одной на строку. После « — » можно указать, когда функция считается готовой.", "One per line. After “ — ” you may add when it counts as done.", "По одній на рядок. Після « — » можна вказати, коли функція вважається готовою."),
    t("Данные и хранение", "Data and storage", "Дані та зберігання") to t("Что хранится, где, нужна ли синхронизация и резервные копии.", "What is stored, where, and whether sync or backups are needed.", "Що зберігається, де, чи потрібні синхронізація й резервні копії."),
    t("Интеграции", "Integrations", "Інтеграції") to t("Внешние API, оплата, вход, уведомления.", "External APIs, payments, sign-in, notifications.", "Зовнішні API, оплата, вхід, сповіщення."),
    t("Требования к качеству", "Quality requirements", "Вимоги до якості") to t("Языки интерфейса, офлайн-режим, скорость, доступность, безопасность.", "Interface languages, offline use, speed, accessibility, security.", "Мови інтерфейсу, офлайн-режим, швидкість, доступність, безпека."),
    t("Ограничения", "Constraints", "Обмеження") to t("Что нельзя: платные сервисы, сбор данных, определённые библиотеки.", "What is off limits: paid services, data collection, certain libraries.", "Чого не можна: платні сервіси, збирання даних, певні бібліотеки.")
)

private fun lines(text: String) = text.lines().map { it.trim().removePrefix("-").removePrefix("•").trim() }
    .map { it.replace(Regex("^\\d+[.)]\\s*"), "") }.filter { it.isNotEmpty() }

private class Phase(val title: Label, val goal: Label, val tasks: List<Label>, val done: Label, val platformNotes: Boolean = false)

private fun phases(spec: AppSpec): List<Phase> {
    val release = spec.level != AppLevel.MVP
    val production = spec.level == AppLevel.PRODUCTION
    val list = mutableListOf<Phase>()
    list += Phase(t("Требования и план", "Requirements and plan", "Вимоги та план"),
        t("Убедиться, что задача понята, и зафиксировать план.", "Make sure the task is understood and fix the plan.", "Переконатися, що завдання зрозуміле, і зафіксувати план."),
        listOfNotNull(
            t("Перескажи цель и функции своими словами, перечисли допущения и вопросы.", "Restate the goal and features in your own words; list assumptions and questions.", "Перекажи мету й функції своїми словами, перелічи припущення та питання."),
            if (spec.stack.isBlank()) t("Предложи стек под выбранные платформы и обоснуй его в 2–3 предложениях.", "Propose a stack for the chosen platforms and justify it in 2–3 sentences.", "Запропонуй стек під обрані платформи й обґрунтуй його у 2–3 реченнях.") else null,
            t("Опиши архитектуру: модули, их ответственность, модель данных и поток данных.", "Describe the architecture: modules and their responsibilities, the data model and data flow.", "Опиши архітектуру: модулі та їхню відповідальність, модель даних і потік даних."),
            t("Для каждой функции запиши критерий приёмки, который можно проверить.", "Write a verifiable acceptance check for every feature.", "Для кожної функції запиши критерій приймання, який можна перевірити."),
            t("Сохрани план в docs/PLAN.md.", "Save the plan to docs/PLAN.md.", "Збережи план у docs/PLAN.md.")
        ),
        t("План, архитектура и критерии приёмки записаны; открытые вопросы заданы до начала кода.", "The plan, architecture and acceptance checks are written; open questions are asked before any code.", "План, архітектуру й критерії приймання записано; відкриті питання поставлено до початку коду."))
    list += Phase(t("Каркас проекта", "Project skeleton", "Каркас проєкту"),
        t("Пустой, но собирающийся и запускающийся проект.", "An empty project that builds and runs.", "Порожній проєкт, що збирається й запускається."),
        listOfNotNull(
            t("Создай структуру проекта, систему сборки и .gitignore (без секретов, сборок и локальных настроек).", "Create the project structure, build system and .gitignore (no secrets, build output or local settings).", "Створи структуру проєкту, систему збирання та .gitignore (без секретів, збірок і локальних налаштувань)."),
            t("Подключи форматтер, линтер и тестовый фреймворк, добавь один проходящий тест.", "Set up a formatter, linter and test framework with one passing test.", "Підключи форматер, лінтер і тестовий фреймворк, додай один тест, що проходить."),
            t("Напиши README: назначение, требования, команды сборки, запуска и тестов.", "Write a README: purpose, prerequisites, build, run and test commands.", "Напиши README: призначення, вимоги, команди збирання, запуску й тестів."),
            if (release) t("Добавь CI, который собирает проект и запускает тесты.", "Add CI that builds the project and runs the tests.", "Додай CI, що збирає проєкт і запускає тести.") else null
        ),
        t("Проект собирается с нуля командами из README, приложение запускается, тест проходит.", "The project builds from scratch with the README commands, the app starts and the test passes.", "Проєкт збирається з нуля командами з README, застосунок запускається, тест проходить."))
    list += Phase(t("Данные и хранение", "Data and storage", "Дані та зберігання"),
        t("Надёжный слой данных, отделённый от интерфейса.", "A reliable data layer separate from the interface.", "Надійний шар даних, відокремлений від інтерфейсу."),
        listOfNotNull(
            t("Реализуй модели данных и хранилище по плану.", "Implement the data models and storage from the plan.", "Реалізуй моделі даних і сховище за планом."),
            t("Проверяй входные данные на границе слоя, ошибки возвращай явно.", "Validate input at the layer boundary and return errors explicitly.", "Перевіряй вхідні дані на межі шару, помилки повертай явно."),
            if (release) t("Заложи версию схемы и миграции, чтобы обновление не теряло данные.", "Version the schema and add migrations so updates never lose data.", "Заклади версію схеми й міграції, щоб оновлення не втрачало дані.") else null,
            t("Покрой сохранение, чтение и удаление тестами.", "Cover saving, reading and deleting with tests.", "Покрий збереження, читання й видалення тестами.")
        ),
        t("Тесты слоя данных проходят, данные переживают перезапуск.", "Data layer tests pass and data survives a restart.", "Тести шару даних проходять, дані переживають перезапуск."))
    list += Phase(t("Основные функции", "Core features", "Основні функції"),
        t("Все функции из списка работают по своим критериям.", "Every listed feature works by its acceptance check.", "Усі функції зі списку працюють за своїми критеріями."),
        listOf(
            t("Реализуй функции по одной, в порядке списка.", "Implement the features one at a time, in list order.", "Реалізуй функції по одній, у порядку списку."),
            t("Для каждой функции: код, тест по критерию приёмки, ручная проверка, затем следующая.", "For each feature: code, a test of its acceptance check, a manual check, then the next one.", "Для кожної функції: код, тест за критерієм приймання, ручна перевірка, потім наступна."),
            t("Не меняй уже готовое поведение без причины; при изменении обнови тесты.", "Do not change finished behaviour without reason; update tests when you do.", "Не змінюй готову поведінку без причини; у разі зміни онови тести.")
        ),
        t("Каждая функция проверена по критерию приёмки, все тесты проходят.", "Every feature passes its acceptance check and all tests pass.", "Кожну функцію перевірено за критерієм приймання, усі тести проходять."))
    list += Phase(t("Интерфейс", "User interface", "Інтерфейс"),
        t("Понятный интерфейс без тупиков.", "A clear interface with no dead ends.", "Зрозумілий інтерфейс без глухих кутів."),
        listOfNotNull(
            t("Продумай навигацию и главный сценарий пользователя от запуска до результата.", "Design navigation and the main user flow from launch to result.", "Продумай навігацію та головний сценарій користувача від запуску до результату."),
            t("Для каждого экрана сделай состояния: загрузка, пусто, ошибка с понятным действием.", "Give every screen loading, empty and error states with a clear next action.", "Для кожного екрана зроби стани: завантаження, порожньо, помилка зі зрозумілою дією."),
            t("Подтверждай необратимые действия: удаление, замену, отправку.", "Confirm irreversible actions: deleting, replacing, sending.", "Підтверджуй незворотні дії: видалення, заміну, надсилання."),
            if (release) t("Проверь доступность: контраст, размер элементов, подписи для экранного диктора.", "Check accessibility: contrast, touch target size, screen reader labels.", "Перевір доступність: контраст, розмір елементів, підписи для екранного диктора.") else null,
            if (release) t("Вынеси все тексты интерфейса в ресурсы локализации.", "Move all interface strings into localization resources.", "Винеси всі тексти інтерфейсу в ресурси локалізації.") else null
        ),
        t("Главный сценарий проходится без подсказок, нет экранов без выхода.", "The main flow works without guidance and no screen is a dead end.", "Головний сценарій проходиться без підказок, немає екранів без виходу."))
    if (release) list += Phase(t("Надёжность и безопасность", "Reliability and security", "Надійність і безпека"),
        t("Программа не теряет данные и не раскрывает секреты.", "The app neither loses data nor leaks secrets.", "Програма не втрачає дані й не розкриває секрети."),
        listOf(
            t("Обработай сбои сети, диска и неверный ввод: сообщение пользователю, без падения.", "Handle network, disk and invalid input failures with a message instead of a crash.", "Обробі збої мережі, диска й неправильне введення: повідомлення користувачу, без падіння."),
            t("Ключи и пароли — только в защищённом хранилище или переменных окружения, никогда в коде и логах.", "Keys and passwords live only in secure storage or environment variables, never in code or logs.", "Ключі й паролі — лише в захищеному сховищі або змінних середовища, ніколи в коді й логах."),
            t("Логи без личных данных; запись файлов атомарная.", "Logs carry no personal data; file writes are atomic.", "Логи без особистих даних; запис файлів атомарний."),
            t("Проверь зависимости на известные уязвимости.", "Check dependencies for known vulnerabilities.", "Перевір залежності на відомі вразливості.")
        ),
        t("Сценарии сбоев проверены тестами или вручную, секретов в репозитории нет.", "Failure scenarios are verified by tests or by hand and the repository holds no secrets.", "Сценарії збоїв перевірено тестами або вручну, секретів у репозиторії немає."))
    if (release) list += Phase(t("Тестирование", "Testing", "Тестування"),
        t("Уверенность, что всё работает вместе.", "Confidence that everything works together.", "Упевненість, що все працює разом."),
        listOf(
            t("Добавь модульные тесты ключевой логики и интеграционный тест главного сценария.", "Add unit tests for key logic and an integration test of the main flow.", "Додай модульні тести ключової логіки та інтеграційний тест головного сценарію."),
            t("Прогони линтер и исправь все ошибки; предупреждения разбери.", "Run the linter, fix every error and review the warnings.", "Запусти лінтер, виправ усі помилки, розбери попередження."),
            t("Проверь чистую установку и обновление с предыдущей сборки.", "Check a clean install and an upgrade from the previous build.", "Перевір чисте встановлення й оновлення з попередньої збірки.")
        ),
        t("Все тесты и линтер проходят из чистой копии репозитория.", "All tests and the linter pass from a clean checkout.", "Усі тести й лінтер проходять із чистої копії репозиторію."))
    list += Phase(t("Сборка и выпуск", "Build and release", "Збирання та випуск"),
        t("Готовая к установке версия и документация.", "An installable version with documentation.", "Готова до встановлення версія з документацією."),
        listOfNotNull(
            if (release) null else t("Опиши в README, как собрать и запустить программу на чистой машине.", "Describe in the README how to build and run the app on a clean machine.", "Опиши в README, як зібрати й запустити програму на чистій машині."),
            if (release) t("Собери пакеты для каждой платформы (требования ниже).", "Build a package for every platform (requirements below).", "Збери пакети для кожної платформи (вимоги нижче).") else null,
            if (release) t("Задай номер версии, заполни CHANGELOG и инструкцию установки.", "Set the version number, fill in the CHANGELOG and installation guide.", "Задай номер версії, заповни CHANGELOG та інструкцію встановлення.") else null,
            if (release) t("Подпись выполняй только ключом владельца, ключ не попадает в репозиторий.", "Sign only with the owner's key; the key never enters the repository.", "Підписуй лише ключем власника, ключ не потрапляє в репозиторій.") else null
        ),
        if (release) t("Пакеты устанавливаются и запускаются на чистой системе, документация соответствует версии.",
            "Packages install and run on a clean system and the documentation matches the version.",
            "Пакети встановлюються й запускаються на чистій системі, документація відповідає версії.")
        else t("Программа собирается и запускается по README на чистой машине.", "The app builds and runs from the README on a clean machine.", "Програма збирається й запускається за README на чистій машині."),
        platformNotes = release)
    if (production) list += Phase(t("Эксплуатация", "Operations", "Експлуатація"),
        t("Программу можно сопровождать после выпуска.", "The app can be maintained after release.", "Програму можна супроводжувати після випуску."),
        listOf(
            t("Настрой автоматическую сборку релизов в CI.", "Automate release builds in CI.", "Налаштуй автоматичне збирання релізів у CI."),
            t("Добавь сбор ошибок без личных данных и с согласия пользователя.", "Add crash reporting without personal data and with user consent.", "Додай збирання помилок без особистих даних і за згодою користувача."),
            t("Опиши резервное копирование, восстановление и откат версии.", "Document backup, restore and version rollback.", "Опиши резервне копіювання, відновлення й відкат версії."),
            t("Измерь время запуска и ключевых операций, зафиксируй пороги.", "Measure startup and key operation times and record thresholds.", "Виміряй час запуску й ключових операцій, зафіксуй пороги.")
        ),
        t("Релиз собирается автоматически, есть план восстановления и метрики.", "Releases build automatically and there are a recovery plan and metrics.", "Реліз збирається автоматично, є план відновлення й метрики."))
    return list
}

private val missingName = t("[PLACEHOLDER: название программы]", "[PLACEHOLDER: app name]", "[PLACEHOLDER: назва програми]")

private fun context(spec: AppSpec, language: Language): String {
    fun h(text: Label) = "## " + text[language]
    val parts = mutableListOf<String>()
    val about = listOfNotNull(
        spec.idea.trim().takeIf { it.isNotEmpty() } ?: t("[PLACEHOLDER: назначение программы]", "[PLACEHOLDER: what the app is for]", "[PLACEHOLDER: призначення програми]")[language],
        spec.audience.trim().takeIf { it.isNotEmpty() }?.let { t("Пользователи", "Users", "Користувачі")[language] + ": " + it }
    )
    parts += h(t("О программе", "About the app", "Про програму")) + "\n" + about.joinToString("\n")
    val platforms = spec.platforms.sortedBy { it.ordinal }.joinToString(", ") { it.title[language] }
        .ifEmpty { t("[PLACEHOLDER: платформы]", "[PLACEHOLDER: platforms]", "[PLACEHOLDER: платформи]")[language] }
    val stack = spec.stack.trim().ifEmpty {
        t("не задан — предложи и обоснуй до начала кода", "not set — propose and justify one before coding", "не задано — запропонуй і обґрунтуй до початку коду")[language]
    }
    parts += h(t("Платформы и стек", "Platforms and stack", "Платформи та стек")) + "\n- " +
        t("Платформы", "Platforms", "Платформи")[language] + ": " + platforms + "\n- " + t("Стек", "Stack", "Стек")[language] + ": " + stack
    val features = lines(spec.features)
    parts += h(t("Функции", "Features", "Функції")) + "\n" + if (features.isEmpty())
        t("[PLACEHOLDER: список функций]", "[PLACEHOLDER: feature list]", "[PLACEHOLDER: перелік функцій]")[language]
    else features.mapIndexed { index, feature -> "${index + 1}. $feature" }.joinToString("\n")
    fun optional(title: Label, text: String) { lines(text).takeIf { it.isNotEmpty() }?.let { parts += h(title) + "\n" + it.joinToString("\n") { line -> "- $line" } } }
    optional(t("Данные и хранение", "Data and storage", "Дані та зберігання"), spec.data)
    optional(t("Интеграции", "Integrations", "Інтеграції"), spec.integrations)
    optional(t("Требования к качеству", "Quality requirements", "Вимоги до якості"), spec.quality)
    optional(t("Ограничения", "Constraints", "Обмеження"), spec.constraints)
    return parts.joinToString("\n\n")
}

private fun phaseText(index: Int, phase: Phase, language: Language, spec: AppSpec, heading: String): String = buildString {
    append(heading).append(' ').append(t("Этап", "Phase", "Етап")[language]).append(' ').append(index + 1).append(". ").append(phase.title[language]).append('\n')
    append(t("Цель", "Goal", "Мета")[language]).append(": ").append(phase.goal[language]).append('\n')
    phase.tasks.forEach { append("- ").append(it[language]).append('\n') }
    if (phase.platformNotes) spec.platforms.sortedBy { it.ordinal }.forEach { append("- ").append(it.release[language]).append('\n') }
    append(t("Готово, когда", "Done when", "Готово, коли")[language]).append(": ").append(phase.done[language])
}

private fun rules(spec: AppSpec, language: Language): List<String> = listOf(
    t("Выполняй этапы по порядку; следующий начинай, только когда проверен текущий.", "Work through the phases in order; start the next only after the current one is verified.", "Виконуй етапи по черзі; наступний починай, лише коли поточний перевірено."),
    t("В конце каждого этапа проект собирается и все тесты проходят.", "At the end of every phase the project builds and all tests pass.", "Наприкінці кожного етапу проєкт збирається й усі тести проходять."),
    t("Не добавляй функций сверх списка; идеи записывай в docs/IDEAS.md.", "Add no features beyond the list; write ideas to docs/IDEAS.md.", "Не додавай функцій понад список; ідеї записуй у docs/IDEAS.md."),
    t("Ключи, пароли и личные данные никогда не попадают в код, логи и репозиторий.", "Keys, passwords and personal data never go into code, logs or the repository.", "Ключі, паролі й особисті дані ніколи не потрапляють у код, логи й репозиторій."),
    t("Если требование неясно или противоречиво, задай вопрос или пометь [PLACEHOLDER: …] и продолжай с безопасным допущением, записав его.", "If a requirement is unclear or contradictory, ask or mark it [PLACEHOLDER: …] and continue with a safe, recorded assumption.", "Якщо вимога неясна чи суперечлива, запитай або познач [PLACEHOLDER: …] і продовжуй із безпечним записаним припущенням."),
    spec.agent.workflow
).map { it[language] }

private fun report(language: Language) = t(
    "После каждого этапа отчитайся: что сделано, какие файлы изменены, как проверить, что осталось и какие есть вопросы.",
    "After each phase report what was done, which files changed, how to verify it, what remains and any questions.",
    "Після кожного етапу звітуй: що зроблено, які файли змінено, як перевірити, що залишилося та які є питання.")[language]

private fun doneList(spec: AppSpec, language: Language): List<String> = listOfNotNull(
    t("Все функции из списка работают и проверены по критериям приёмки.", "Every listed feature works and passes its acceptance check.", "Усі функції зі списку працюють і перевірені за критеріями приймання."),
    t("Проект собирается из чистой копии командами из README.", "The project builds from a clean checkout with the README commands.", "Проєкт збирається з чистої копії командами з README."),
    t("Тесты проходят, линтер не сообщает об ошибках.", "Tests pass and the linter reports no errors.", "Тести проходять, лінтер не повідомляє про помилки."),
    if (spec.level != AppLevel.MVP) t("Пакеты для всех платформ собраны, CHANGELOG и инструкция установки готовы.", "Packages for every platform are built; the CHANGELOG and installation guide are ready.", "Пакети для всіх платформ зібрано, CHANGELOG та інструкцію встановлення готово.") else null,
    if (spec.level == AppLevel.PRODUCTION) t("CI собирает релиз, есть мониторинг ошибок и план восстановления.", "CI builds the release, with error monitoring and a recovery plan.", "CI збирає реліз, є моніторинг помилок і план відновлення.") else null
).map { it[language] }

/** One prompt, or one standalone prompt per phase, depending on [AppSpec.layout]. */
fun buildAppPrompts(spec: AppSpec, language: Language): List<String> {
    require(spec.name.isNotBlank() || spec.idea.isNotBlank() || spec.features.isNotBlank()) { "app_empty" }
    val name = spec.name.trim().ifEmpty { missingName[language] }
    val level = spec.level.title[language]
    val all = phases(spec)
    val role = t("Ты — ведущий разработчик. Создай программу «%s» с нуля в пустом репозитории и доведи её до уровня «%s».",
        "You are the lead developer. Build the app “%s” from scratch in an empty repository and take it to the “%s” level.",
        "Ти — провідний розробник. Створи програму «%s» з нуля в порожньому репозиторії й доведи її до рівня «%s».")[language].format(name, level)
    val result = if (spec.layout == AppLayout.SINGLE) {
        val text = buildString {
            append("# ").append(t("Программа с нуля", "App from scratch", "Програма з нуля")[language]).append(": ").append(name).append("\n\n")
            append("## ").append(t("Задача", "Task", "Завдання")[language]).append('\n').append(role).append(' ').append(spec.level.hint[language]).append("\n\n")
            append(context(spec, language)).append("\n\n")
            append("## ").append(t("Этапы", "Phases", "Етапи")[language]).append("\n\n")
            append(all.mapIndexed { index, phase -> phaseText(index, phase, language, spec, "###") }.joinToString("\n\n")).append("\n\n")
            append("## ").append(t("Правила работы", "Working rules", "Правила роботи")[language]).append('\n')
            append(rules(spec, language).joinToString("\n") { "- $it" }).append("\n\n")
            append("## ").append(t("Готово, когда", "Definition of done", "Готово, коли")[language]).append('\n')
            append(doneList(spec, language).joinToString("\n") { "- $it" }).append("\n\n")
            append("## ").append(t("Отчёт", "Reporting", "Звіт")[language]).append('\n').append(report(language)).append(' ')
            append(t("Начни с этапа 1 и остановись после него для подтверждения плана.", "Start with phase 1 and stop after it so the plan can be confirmed.", "Почни з етапу 1 і зупинись після нього, щоб підтвердити план.")[language])
        }
        listOf(text)
    } else all.mapIndexed { index, phase ->
        buildString {
            append("# ").append(name).append(" · ").append(t("этап %d из %d", "phase %d of %d", "етап %d з %d")[language].format(index + 1, all.size)).append(": ").append(phase.title[language]).append("\n\n")
            append("## ").append(t("Задача", "Task", "Завдання")[language]).append('\n').append(role).append(' ')
            append(if (index == 0) t("Сейчас выполни только первый этап.", "Do only the first phase now.", "Зараз виконай лише перший етап.")[language]
                else t("Предыдущие этапы выполнены в этом репозитории; продолжи с этапа %d и выполни только его.", "Earlier phases are done in this repository; continue with phase %d and do only that.", "Попередні етапи виконано в цьому репозиторії; продовж з етапу %d і виконай лише його.")[language].format(index + 1))
            append("\n\n").append(context(spec, language)).append("\n\n")
            append(phaseText(index, phase, language, spec, "##")).append("\n\n")
            append("## ").append(t("Правила работы", "Working rules", "Правила роботи")[language]).append('\n')
            append(rules(spec, language).joinToString("\n") { "- $it" }).append("\n\n")
            append("## ").append(t("Отчёт", "Reporting", "Звіт")[language]).append('\n').append(report(language)).append(' ')
            append(t("Не начинай следующий этап.", "Do not start the next phase.", "Не починай наступний етап.")[language])
        }
    }
    result.forEach(::requireTextSize)
    return result
}

/** All prompts as one text; phases are separated by --- lines so [splitVariants] can take them apart again. */
fun buildAppPrompt(spec: AppSpec, language: Language): String = buildAppPrompts(spec, language).joinToString("\n\n---\n\n").also(::requireTextSize)

/** A project and its history records for the prompts. Nothing is generated by a model. */
fun appRecords(spec: AppSpec, language: Language): Pair<Project, List<Prompt>> {
    val prompts = buildAppPrompts(spec, language)
    val project = Project(title = spec.name.trim().ifEmpty { titleOf(prompts.first()) }.take(120),
        context = spec.idea.trim().take(24_000))
    val now = System.currentTimeMillis()
    val records = prompts.mapIndexed { index, body ->
        // Later phases get older timestamps so history lists them in order, newest first.
        Prompt(title = titleOf(body).take(120), original = spec.idea.trim(), body = body, format = Format.MARKDOWN,
            mode = Mode.BLUEPRINT, category = "code", projectId = project.id, created = now - index, updated = now - index)
    }
    return project to records
}

fun appExample(language: Language): AppSpec = when (language) {
    Language.RU -> AppSpec(
        "Семейный бюджет",
        "Учёт доходов и расходов семьи: быстро внести трату, увидеть, сколько осталось до конца месяца, и куда уходят деньги.",
        "Двое взрослых, вносят траты с телефона сразу после покупки, итоги смотрят вечером на компьютере.",
        setOf(AppPlatform.ANDROID, AppPlatform.WINDOWS), "",
        "Добавление траты за 3 касания — сумма, категория, дата по умолчанию сегодня\nМесячный лимит по категориям — предупреждение при 80 %\nОтчёт по категориям за месяц с диаграммой\nЭкспорт и импорт резервной копии в JSON",
        "Данные хранятся только на устройстве\nРезервная копия — файл, который пользователь сохраняет сам",
        "", "Интерфейс на русском и английском\nРаботает без интернета\nЗапуск быстрее 2 секунд",
        "Без рекламы и платных сервисов\nБез сбора аналитики"
    )
    Language.UK -> AppSpec(
        "Сімейний бюджет",
        "Облік доходів і витрат родини: швидко внести витрату, побачити, скільки залишилося до кінця місяця, і куди йдуть гроші.",
        "Двоє дорослих, вносять витрати з телефона одразу після покупки, підсумки дивляться ввечері на комп’ютері.",
        setOf(AppPlatform.ANDROID, AppPlatform.WINDOWS), "",
        "Додавання витрати за 3 дотики — сума, категорія, дата за замовчуванням сьогодні\nМісячний ліміт за категоріями — попередження на 80 %\nЗвіт за категоріями за місяць із діаграмою\nЕкспорт та імпорт резервної копії в JSON",
        "Дані зберігаються лише на пристрої\nРезервна копія — файл, який користувач зберігає сам",
        "", "Інтерфейс українською та англійською\nПрацює без інтернету\nЗапуск швидше за 2 секунди",
        "Без реклами й платних сервісів\nБез збирання аналітики"
    )
    Language.EN -> AppSpec(
        "Family budget",
        "Track family income and spending: log an expense quickly, see what is left until the end of the month and where the money goes.",
        "Two adults who log expenses on their phones right after buying and review totals on a computer in the evening.",
        setOf(AppPlatform.ANDROID, AppPlatform.WINDOWS), "",
        "Add an expense in 3 taps — amount, category, date defaults to today\nMonthly limits per category — warning at 80%\nMonthly report by category with a chart\nExport and import a JSON backup",
        "Data stays on the device only\nA backup is a file the user saves themselves",
        "", "English and Russian interface\nWorks offline\nStarts in under 2 seconds",
        "No ads or paid services\nNo analytics collection"
    )
}
