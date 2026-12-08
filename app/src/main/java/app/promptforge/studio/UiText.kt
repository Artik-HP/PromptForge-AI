package app.promptforge.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/** Shared by the Android and Windows apps; each shows the screens it supports. */
enum class Screen { STUDIO, EDITOR, HISTORY, LIBRARY, MASTER, APP, ASSISTANT, PROJECTS, COMPARE, ANALYTICS, SETTINGS, HELP }

val LocalLanguage =staticCompositionLocalOf { Language.RU }
@Composable fun l(ru: String, en: String, uk: String) = label(ru, en, uk)[LocalLanguage.current]
@Composable fun Label.local() = get(LocalLanguage.current)

val Screen.title: Label get() = when (this) {
    Screen.STUDIO -> label("Студия", "Studio", "Студія")
    Screen.EDITOR -> label("Редактор", "Editor", "Редактор")
    Screen.HISTORY -> label("История", "History", "Історія")
    Screen.LIBRARY -> label("Шаблоны", "Templates", "Шаблони")
    Screen.MASTER -> label("Мастер и мета", "Master & meta", "Майстер і мета")
    Screen.APP -> label("Программа с нуля", "App from scratch", "Програма з нуля")
    Screen.ASSISTANT -> label("AI-помощник", "AI assistant", "AI-помічник")
    Screen.PROJECTS -> label("Проекты", "Projects", "Проєкти")
    Screen.COMPARE -> label("Сравнение", "Compare", "Порівняння")
    Screen.ANALYTICS -> label("Аналитика", "Analytics", "Аналітика")
    Screen.SETTINGS -> label("Настройки", "Settings", "Налаштування")
    Screen.HELP -> label("Справка", "Help", "Довідка")
}

val errorLabels = mapOf(
    "empty_input" to label("Введите текст задачи.", "Enter the task text.", "Введіть текст завдання."),
    "key_missing" to label("Сохраните ключ OpenRouter в настройках.", "Save an OpenRouter key in Settings.", "Збережіть ключ OpenRouter у налаштуваннях."),
    "key_invalid" to label("Проверьте ключ или сохраните его заново.", "Check the key or enter it again.", "Перевірте ключ або збережіть його знову."),
    "auth" to label("Провайдер отклонил доступ. Проверьте ключ.", "The provider denied access. Check the key.", "Провайдер відхилив доступ. Перевірте ключ."),
    "credit" to label("На стороне провайдера недостаточно средств или исчерпан лимит ключа.", "Provider credits or key allowance are insufficient.", "У провайдера недостатньо коштів або вичерпано ліміт ключа."),
    "rate" to label("Провайдер ограничил частоту запросов. Повторите позже.", "Provider rate limit reached. Retry later.", "Досягнуто ліміту запитів провайдера. Спробуйте пізніше."),
    "network" to label("Не удалось завершить запрос. Проверьте подключение.", "The request could not finish. Check your connection.", "Не вдалося завершити запит. Перевірте підключення."),
    "server" to label("Сервер провайдера временно недоступен.", "The provider server is temporarily unavailable.", "Сервер провайдера тимчасово недоступний."),
    "endpoint" to label("Проверьте адрес API и доступность модели.", "Check the API URL and model availability.", "Перевірте адресу API та доступність моделі."),
    "api_rejected" to label("Провайдер отклонил запрос или параметры модели.", "The provider rejected the request or model parameters.", "Провайдер відхилив запит або параметри моделі."),
    "api_invalid" to label("Провайдер вернул ответ несовместимого формата.", "The provider returned an incompatible response.", "Провайдер повернув відповідь несумісного формату."),
    "empty_response" to label("Модель вернула пустой результат.", "The model returned an empty result.", "Модель повернула порожній результат."),
    "response_limit" to label("Ответ провайдера слишком велик.", "The provider response is too large.", "Відповідь провайдера завелика."),
    "output_limit" to label("Ответ оборвался на лимите токенов. Увеличьте лимит или сократите задачу.", "Output hit the token limit. Increase it or shorten the task.", "Відповідь обірвалася на ліміті токенів. Збільште ліміт або скоротіть завдання."),
    "context_limit" to label("Контекст слишком велик. Сократите текст или выберите модель с большим контекстом.", "Context is too large. Shorten the input or select a larger context window.", "Контекст завеликий. Скоротіть текст або виберіть модель з більшим контекстом."),
    "strict_limit" to label("Результат превысил строгий лимит символов. Смените модель, формат или размер.", "Output exceeded the strict character cap. Change the model, format or cap.", "Результат перевищив суворий ліміт символів. Змініть модель, формат або межу."),
    "strict_kept" to label("Результат длиннее строгого лимита. Он открыт в редакторе и не сохранён в истории.", "The result exceeds the strict limit. It is open in the editor and not saved to history.", "Результат довший за суворий ліміт. Його відкрито в редакторі й не збережено в історії."),
    "format_kept" to label("Ответ нарушает формат документа. Он оставлен в редакторе без сохранения: исправьте синтаксис.", "The answer breaks the document format. It is kept unsaved in the editor so you can fix it.", "Відповідь порушує формат документа. Її залишено в редакторі без збереження: виправте синтаксис."),
    "duplicated" to label("Копия добавлена в историю.", "A copy was added to history.", "Копію додано до історії."),
    "share_limit" to label("Текст слишком велик для отправки. Используйте экспорт в файл.", "The text is too large to share. Export it to a file.", "Текст завеликий для надсилання. Скористайтеся експортом у файл."),
    "export_lost" to label("Файл не записан: приложение перезапустилось. Повторите экспорт.", "The file was not written because the app restarted. Export again.", "Файл не записано: застосунок перезапустився. Повторіть експорт."),
    "text_limit" to label("Поле поддерживает до 100 000 кодовых единиц текста.", "Fields support up to 100,000 UTF-16 units.", "Поля підтримують до 100 000 кодових одиниць тексту."),
    "budget_exceeded" to label("Для следующего шага недостаточно бюджета. Выполнение остановлено.", "The remaining budget is insufficient for the next step. The run was stopped.", "Бюджету для наступного кроку недостатньо. Виконання зупинено."),
    "budget_zero" to label("При бюджете $0 добавьте бесплатную модель OpenRouter для каждого этапа.", "For a $0 budget select a free OpenRouter model for every stage.", "Для бюджету $0 виберіть безплатну модель OpenRouter для кожного етапу."),
    "budget_invalid" to label("Введите бюджет от $0 до $100.", "Enter a budget from $0 to $100.", "Введіть бюджет від $0 до $100."),
    "pricing_unknown" to label("Тариф нельзя оценить. Выберите модель с известной ценой или укажите тариф своего API.", "Pricing cannot be estimated. Pick a priced model or set your API's rates.", "Тариф неможливо оцінити. Виберіть модель із відомою ціною або задайте тариф API."),
    "payment_consent" to label("Подтвердите выполнение платного запроса.", "Authorize the paid request.", "Підтвердьте платний запит."),
    "model_missing" to label("Выберите модель генерации. Проверьте модели этапов.", "Select a generation model and check the stage model settings.", "Виберіть модель генерації та перевірте моделі етапів."),
    "catalog_required" to label("Загрузите или обновите список моделей в настройках провайдера.", "Load or refresh the model catalog in provider settings.", "Завантажте або оновіть перелік моделей у налаштуваннях провайдера."),
    "models_ok" to label("Список моделей обновлён.", "Model catalog refreshed.", "Список моделей оновлено."),
    "connection_ok" to label("Проверка подключения пройдена. Каталог обновлён.", "Connection verified. Catalog refreshed.", "Підключення перевірено. Каталог оновлено."),
    "settings_invalid" to label("Проверьте пределы и параметры генерации.", "Check the generation limits and settings.", "Перевірте межі та налаштування генерації."),
    "custom_format" to label("Опишите пользовательский формат.", "Describe the custom output format.", "Опишіть власний формат результату."),
    "https_required" to label("Введите HTTPS-адрес API без встроенных учётных данных, параметров и якоря.", "Enter an HTTPS API URL without credentials, query or fragment.", "Введіть HTTPS-адресу API без вбудованих облікових даних, параметрів та якоря."),
    "provider_invalid" to label("Проверьте имя и адрес провайдера.", "Check the provider name and URL.", "Перевірте ім’я та адресу провайдера."),
    "questions_invalid" to label("Не удалось разобрать вопросы. Повторите запрос или создайте промпт сразу.", "Could not read the questions. Retry or generate directly.", "Не вдалося розібрати питання. Повторіть запит або створіть промпт одразу."),
    "chain_invalid" to label("Модель не разделила цепочку на 2–8 шагов. Повторите запрос или выберите другую модель.", "The model did not split the chain into 2–8 steps. Retry or pick another model.", "Модель не поділила ланцюжок на 2–8 кроків. Повторіть запит або виберіть іншу модель."),
    "app_empty" to label("Опишите идею программы или её название.", "Describe the app idea or give it a name.", "Опишіть ідею програми або її назву."),
    "phases_saved" to label("Этапы сохранены в историю и в новый проект.", "Phases were saved to history and a new project.", "Етапи збережено в історію та в новий проєкт."),
    "variants_invalid" to label("Модель вернула неверное число вариантов. Повторите запрос или уменьшите число вариантов.", "The model returned the wrong number of variants. Retry or request fewer variants.", "Модель повернула хибну кількість варіантів. Повторіть запит або зменште їхню кількість."),
    "format_invalid" to label("Проверьте синтаксис файла и выбранный формат.", "Check the file syntax and selected format.", "Перевірте синтаксис файлу та вибраний формат."),
    "title_required" to label("Введите название.", "Enter a title.", "Введіть назву."),
    "file_limit" to label("Файл превышает предел 16 МиБ.", "The file exceeds 16 MiB.", "Файл перевищує 16 МіБ."),
    "file_invalid" to label("Файл не удалось открыть. Текст должен быть в UTF-8.", "The file could not be opened. Text must be UTF-8.", "Файл не вдалося відкрити. Текст має бути в UTF-8."),
    "backup_invalid" to label("Файл резервной копии повреждён или несовместим.", "The backup file is invalid or incompatible.", "Файл резервної копії пошкоджений або несумісний."),
    "operation_error" to label("Не удалось выполнить действие.", "The operation could not be completed.", "Не вдалося виконати дію."),
    "storage" to label("Не удалось прочитать локальные данные.", "Local data could not be read.", "Не вдалося прочитати локальні дані."),
    "busy" to label("Дождитесь завершения генерации или отмените её.", "Wait for generation or cancel it first.", "Дочекайтеся завершення генерації або скасуйте її."),
    "timeout" to label("Истекло время ожидания генерации.", "Generation timed out.", "Час очікування генерації минув."),
    "cancelled" to label("Генерация отменена.", "Generation canceled.", "Генерацію скасовано."),
    "saved" to label("Изменения сохранены.", "Changes saved.", "Зміни збережено."),
    "template_added" to label("Шаблон добавлен в библиотеку.", "Template added to the library.", "Шаблон додано до бібліотеки."),
    "template_variables_limit" to label("В одном шаблоне можно использовать до 12 переменных.", "A template can use up to 12 variables.", "В одному шаблоні можна використати до 12 змінних."),
    "template_values_required" to label("Заполните все переменные шаблона.", "Fill in all template variables.", "Заповніть усі змінні шаблону."),
    "generated_kept_draft" to label("Результат сохранён в истории. Черновик редактора сохранён.", "The result is in history. Your editor draft is still available.", "Результат збережено в історії. Чернетку редактора збережено."),
    "deleted" to label("Данные удалены.", "Data deleted.", "Дані видалено."),
    "restored" to label("Резервная копия восстановлена.", "Backup restored.", "Резервну копію відновлено."),
    "exported" to label("Файл сохранён.", "File saved.", "Файл збережено."),
    "generated" to label("Результат сохранён в истории.", "Result saved to history.", "Результат збережено в історії."),
    "storage_recovered" to label("Файл данных повреждён. Он сохранён рядом с пометкой corrupt, приложение начато с пустыми данными.", "The data file was damaged. It was kept next to the new one with a corrupt suffix; the app started empty.", "Файл даних пошкоджено. Його збережено поруч із позначкою corrupt, застосунок почав із порожніми даними."),
    "question_limit" to label("Вопрос помощнику — до 4000 символов.", "Questions to the assistant are limited to 4,000 characters.", "Питання помічнику — до 4000 символів."),
    "assist_context_empty" to label("Выбранный текст пуст. Выберите другой источник или «Без текста».", "The selected text is empty. Pick another source or “No text”.", "Вибраний текст порожній. Виберіть інше джерело або «Без тексту»."),
    "variable_invalid" to label("Имя переменной начинается с буквы и содержит буквы, цифры, _ или -.", "A variable name starts with a letter and uses letters, digits, _ or -.", "Ім’я змінної починається з літери й містить літери, цифри, _ або -."),
    "copied" to label("Текст скопирован.", "Text copied.", "Текст скопійовано.")
)

