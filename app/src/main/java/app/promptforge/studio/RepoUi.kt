package app.promptforge.studio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** "Repository task" screen, shared by Android and Windows. All GitHub reading goes through [RepoWorkbench]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RepoContent(
    state: RepoState,
    work: RepoWorkbench,
    projects: List<Project>,
    build: (String, RepoAttachment) -> Unit,
    improve: (String, RepoAttachment) -> Unit,
    link: (projectId: String, map: RepoMap) -> Unit
) {
    val language = LocalLanguage.current
    val draft = state.draft
    val map = state.map
    val busy = state.loading || state.loadingIssue || state.checking
    LaunchedEffect(map?.slug, map?.sha) { if (map != null) work.checkStale() }
    Page {
        Heading(Screen.REPO.title.local(), l(
            "Приложение читает репозиторий GitHub, составляет его карту на устройстве и собирает промпт для агента. Код никуда не уходит, пока вы сами не нажмёте «Улучшить с AI».",
            "The app reads a GitHub repository, maps it on this device and builds a prompt for an agent. No code leaves the device until you press Improve with AI.",
            "Застосунок читає репозиторій GitHub, складає його карту на пристрої та збирає промпт для агента. Код нікуди не йде, доки ви самі не натиснете «Поліпшити з AI»."), help = HelpTopic.REPO)
        Panel {
            Section(l("Репозиторий", "Repository", "Репозиторій"),
                l("Подойдёт owner/repo, ссылка на репозиторий, ветку (/tree/…) или коммит (/commit/…). Публичный репозиторий читается без токена.",
                    "Use owner/repo, or a link to a repository, a branch (/tree/…) or a commit (/commit/…). A public repository needs no token.",
                    "Підійде owner/repo, посилання на репозиторій, гілку (/tree/…) або коміт (/commit/…). Публічний репозиторій читається без токена."))
            Field(draft.input, { value -> work.draft { it.copy(input = value) } }, "https://github.com/owner/repo", limit = 300, enabled = !busy)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { work.load(force = map != null) }, enabled = !busy && draft.input.isNotBlank()) {
                    Text(if (map == null) l("Загрузить", "Load", "Завантажити") else l("Обновить", "Refresh", "Оновити"))
                }
                if (busy) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    TextButton(onClick = work::cancel) { Text(l("Отмена", "Cancel", "Скасувати")) }
                }
            }
            state.error?.let { code ->
                Text((errorLabels[code] ?: errorLabels.getValue("operation_error"))[language], color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium)
                state.retryAt?.let { at ->
                    Text(l("Повторить можно после", "You can retry after", "Повторити можна після") + " " +
                        DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault())),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
            map?.let { MapSummary(it) }
        }
        TokenPanel(state, work, busy)
        if (map != null) {
            Panel {
                Section(l("Задача", "Task", "Завдання"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RepoTaskType.entries.forEach { type ->
                        FilterChip(selected = draft.type == type, onClick = { work.draft { it.copy(type = type) } },
                            label = { Text(type.title.local()) })
                    }
                }
                Text(draft.type.goal.local(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Field(draft.description, { value -> work.draft { it.copy(description = value) } },
                    l("Что нужно сделать (1–3 предложения)", "What needs doing (1–3 sentences)", "Що потрібно зробити (1–3 речення)"),
                    lines = 3, maxLines = 8, limit = 2000)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(draft.issueInput, { value -> work.draft { it.copy(issueInput = value) } },
                        l("Номер или ссылка на issue (необязательно)", "Issue number or link (optional)", "Номер або посилання на issue (необов’язково)"),
                        Modifier.weight(1f), limit = 300, type = KeyboardType.Uri, enabled = !busy)
                    OutlinedButton(onClick = work::fetchIssue, enabled = !busy && draft.issueInput.isNotBlank()) {
                        Text(l("Подтянуть", "Fetch", "Підтягнути"))
                    }
                }
                draft.issue?.let { issue ->
                    Text("#${issue.number} ${issue.title}", fontWeight = FontWeight.SemiBold)
                    if (issue.labels.isNotEmpty()) Text(issue.labels.joinToString(), style = MaterialTheme.typography.labelMedium)
                    if (issue.body.isNotBlank()) Text(issue.body.take(600), style = MaterialTheme.typography.bodySmall, maxLines = 8)
                    TextButton(onClick = work::clearIssue) { Text(l("Убрать issue", "Remove issue", "Прибрати issue")) }
                }
                Choice(l("Кто будет выполнять", "Who will do the work", "Хто виконуватиме"), draft.agent.title.local(), AppAgent.entries,
                    { it.title[language] }) { agent -> work.draft { it.copy(agent = agent) } }
                Text(if (draft.agent.readsRepository) l("Агент сам откроет репозиторий: промпт даст пути к файлам без кода.",
                        "The agent opens the repository itself: the prompt lists file paths without code.",
                        "Агент сам відкриє репозиторій: промпт дасть шляхи до файлів без коду.")
                    else l("Чат-модель не видит репозиторий: в промпт попадут выбранные фрагменты кода.",
                        "A chat model cannot see the repository: the prompt will include the selected code.",
                        "Чат-модель не бачить репозиторій: у промпт потраплять вибрані фрагменти коду."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilesPanel(map, state, work)
            if (projects.isNotEmpty()) Panel {
                Section(l("Проект", "Project", "Проєкт"), l(
                    "Карта станет контекстом проекта, а промпты сохранятся в его историю.",
                    "The map becomes the project's context and prompts go to its history.",
                    "Карта стане контекстом проєкту, а промпти збережуться в його історію."))
                val none = l("Без проекта", "No project", "Без проєкту")
                val names = mapOf("" to none) + projects.associate { it.id to it.title }
                Choice(l("Проект", "Project", "Проєкт"), names[draft.projectId] ?: none, names.keys.toList(), { names.getValue(it) }) { id ->
                    work.draft { it.copy(projectId = id) }
                }
                if (draft.projectId.isNotEmpty()) OutlinedButton(onClick = { link(draft.projectId, map) }) {
                    Text(l("Сделать карту контекстом проекта", "Use the map as project context", "Зробити карту контекстом проєкту"))
                }
            }
            fun attachment() = repoDisclosure(map, draft).let { RepoAttachment(it.slug, it.private, it.files, it.tokens) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { build(buildRepoTaskPrompt(map, draft, language), attachment()) }, modifier = Modifier.weight(1f)) {
                    Text(l("Собрать без AI", "Build without AI", "Зібрати без AI"))
                }
                OutlinedButton(onClick = {
                    improve(buildRepoTaskPrompt(map, draft, language), attachment())
                }, modifier = Modifier.weight(1f)) { Text(l("Улучшить с AI", "Improve with AI", "Поліпшити з AI")) }
            }
        }
    }
}

/**
 * Shown before any run whose text carries repository material, ahead of the usual spending approval.
 * A private repository needs a separate tick.
 */
@Composable
fun RepoConsentDialog(attachment: RepoAttachment, provider: String, estimate: String, dismiss: () -> Unit, confirm: () -> Unit) {
    var agreed by remember(attachment) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(l("Отправить материалы репозитория?", "Send repository material?", "Надіслати матеріали репозиторію?")) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScrollable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(l("Текст уйдёт провайдеру $provider: структура, пути, команды и правила репозитория ${attachment.slug}.",
                    "The text goes to $provider: the structure, paths, commands and rules of ${attachment.slug}.",
                    "Текст піде провайдеру $provider: структура, шляхи, команди й правила репозиторію ${attachment.slug}."))
                if (attachment.files.isEmpty()) Text(l("Код файлов не вставлен: получатель — агент с доступом к репозиторию.",
                    "No file code is included: the recipient is an agent with repository access.",
                    "Код файлів не вставлено: одержувач — агент із доступом до репозиторію."))
                else {
                    Text(l("Код этих файлов уйдёт провайдеру:", "Code from these files goes to the provider:", "Код цих файлів піде провайдеру:"),
                        fontWeight = FontWeight.SemiBold)
                    attachment.files.take(40).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                    if (attachment.files.size > 40) Text("… +${attachment.files.size - 40}")
                }
                Text(l("Примерно", "About", "Приблизно") + " ${attachment.tokens} " + l("токенов кода", "code tokens", "токенів коду") +
                    " · " + l("оценка расхода", "estimated spend", "оцінка витрат") + " ≈ USD $estimate")
                Text(l("Похожее на ключи и токены замаскировано, файлы-секреты не читались. Провайдер может хранить запросы по своим правилам.",
                    "Anything that looks like a key or token is masked and secret files were never read. The provider may keep requests under its own policy.",
                    "Схоже на ключі й токени замасковано, файли-секрети не читалися. Провайдер може зберігати запити за своїми правилами."),
                    style = MaterialTheme.typography.bodySmall)
                if (attachment.private) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(agreed, { agreed = it })
                    Text(l("Репозиторий приватный. Я согласен отправить его материалы провайдеру.",
                        "The repository is private. I agree to send its material to the provider.",
                        "Репозиторій приватний. Я згоден надіслати його матеріали провайдеру."), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = confirm, enabled = !attachment.private || agreed) { Text(l("Отправить", "Send", "Надіслати")) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(l("Отмена", "Cancel", "Скасувати")) } })
}

@Composable
private fun Modifier.verticalScrollable(): Modifier =
    this.then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()))

@Composable
private fun MapSummary(map: RepoMap) {
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${map.slug} · ${map.branch} · ${map.sha.take(7)}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (map.private) AssistChip(onClick = {}, label = { Text(l("приватный", "private", "приватний")) })
    }
    if (map.stale) Text(l("Карта устарела: в ветке есть новые коммиты. Нажмите «Обновить».",
        "The map is out of date: the branch has new commits. Press Refresh.",
        "Карта застаріла: у гілці є нові коміти. Натисніть «Оновити»."), color = MaterialTheme.colorScheme.error)
    if (map.truncated) Text(l("Репозиторий большой: прочитана только часть файлов.", "Large repository: only some files were read.",
        "Репозиторій великий: прочитано лише частину файлів."), style = MaterialTheme.typography.bodySmall)
    Text(l("Стек", "Stack", "Стек") + ": " + map.stack.joinToString().ifEmpty { "—" }, style = MaterialTheme.typography.bodyMedium)
    if (map.commands.isNotEmpty()) {
        Text(l("Команды", "Commands", "Команди"), style = MaterialTheme.typography.labelLarge)
        map.commands.take(8).forEach { command ->
            Text("${command.kind.name.lowercase()}: ${command.command}" + (if (command.directory.isEmpty()) "" else " (${command.directory})"),
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
    if (map.rules.isNotEmpty()) Text(l("Правила для агентов", "Agent rules", "Правила для агентів") + ": " + map.rules.joinToString(),
        style = MaterialTheme.typography.bodySmall)
    Text(l("Файлов: ${map.totalFiles} · пропущено: ${map.skipped} · секретов не прочитано: ${map.secrets} · бинарных: ${map.binaries}",
        "Files: ${map.totalFiles} · skipped: ${map.skipped} · secrets left unread: ${map.secrets} · binary: ${map.binaries}",
        "Файлів: ${map.totalFiles} · пропущено: ${map.skipped} · секретів не прочитано: ${map.secrets} · бінарних: ${map.binaries}"),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TokenPanel(state: RepoState, work: RepoWorkbench, busy: Boolean) {
    var open by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Section(l("Приватный репозиторий", "Private repository", "Приватний репозиторій"))
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { open = !open }) {
                Text(if (open) l("Свернуть", "Hide", "Згорнути") else if (state.hasToken) l("Токен сохранён", "Token saved", "Токен збережено")
                    else l("Добавить токен", "Add a token", "Додати токен"))
            }
        }
        if (open) {
            Text(l("""Нужен токен только на чтение:
1. GitHub → Settings → Developer settings → Personal access tokens → Fine-grained tokens → Generate new token.
2. Repository access: Only select repositories — выберите нужные.
3. Permissions → Repository: Contents — Read-only, Metadata — Read-only.
4. Скопируйте токен и вставьте ниже.""", """You need a read-only token:
1. GitHub → Settings → Developer settings → Personal access tokens → Fine-grained tokens → Generate new token.
2. Repository access: Only select repositories — pick the ones you need.
3. Permissions → Repository: Contents — Read-only, Metadata — Read-only.
4. Copy the token and paste it below.""", """Потрібен токен лише на читання:
1. GitHub → Settings → Developer settings → Personal access tokens → Fine-grained tokens → Generate new token.
2. Repository access: Only select repositories — виберіть потрібні.
3. Permissions → Repository: Contents — Read-only, Metadata — Read-only.
4. Скопіюйте токен і вставте нижче."""), style = MaterialTheme.typography.bodySmall)
            Text(l("Токен хранится зашифрованным только на этом устройстве, не попадает в резервные копии и отправляется только на api.github.com.",
                "The token is stored encrypted on this device only, is left out of backups and is sent only to api.github.com.",
                "Токен зберігається зашифрованим лише на цьому пристрої, не потрапляє в резервні копії й надсилається лише на api.github.com."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(token, { token = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(l("Токен GitHub", "GitHub token", "Токен GitHub")) }, visualTransformation = PasswordVisualTransformation())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { work.saveToken(token); token = "" }, enabled = token.isNotBlank()) { Text(l("Сохранить", "Save", "Зберегти")) }
                OutlinedButton(onClick = work::checkAccess, enabled = !busy && state.draft.input.isNotBlank()) {
                    Text(l("Проверить доступ", "Check access", "Перевірити доступ"))
                }
                if (state.hasToken) TextButton(onClick = work::deleteToken) { Text(l("Удалить", "Delete", "Видалити")) }
            }
        }
    }
}

@Composable
private fun FilesPanel(map: RepoMap, state: RepoState, work: RepoWorkbench) {
    var all by remember { mutableStateOf(false) }
    val selected = state.selected
    val used = map.tokensOf(selected)
    Panel {
        Section(l("Файлы для контекста", "Context files", "Файли для контексту"), l(
            "Сначала идут правила для агентов, README и документация, затем манифесты, CI и точки входа. Агенту передаются только пути, чат-модели — текст файлов в пределах бюджета.",
            "Agent rules, README and docs come first, then manifests, CI and entry points. An agent gets paths only; a chat model gets file text within the budget.",
            "Спершу правила для агентів, README і документація, далі маніфести, CI і точки входу. Агенту передаються лише шляхи, чат-моделі — текст файлів у межах бюджету."))
        Text(l("Выбрано", "Selected", "Вибрано") + ": ${selected.size} · ~$used / ${state.draft.budget} " + l("ток.", "tokens", "ток."),
            color = if (used > state.draft.budget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        val tokensWord = l("ток.", "tokens", "ток.")
        Choice(l("Бюджет контекста", "Context budget", "Бюджет контексту"), "${state.draft.budget}", listOf(2000, 4000, 6000, 12000, 24000),
            { "$it $tokensWord" }) { budget -> work.draft { it.copy(budget = budget, selected = it.selected) } }
        val files = if (all) map.files else map.files.filter { it.path in selected || readPriority(it.path) < 9 }
        files.take(if (all) 400 else 60).forEach { file ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = file.path in selected, onCheckedChange = { work.toggle(file.path) })
                Text(file.path, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                Text("~${file.tokens}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (map.files.size > files.size || all) TextButton(onClick = { all = !all }) {
            Text(if (all) l("Только основные", "Key files only", "Лише основні") else l("Показать все прочитанные файлы", "Show every file read", "Показати всі прочитані файли"))
        }
    }
}
