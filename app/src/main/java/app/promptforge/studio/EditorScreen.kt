package app.promptforge.studio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(ui: UiState, model: StudioViewModel, import: () -> Unit, export: (ExportFile) -> Unit) {
    val base = ui.editor
    val draft = ui.draft
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    Page {
        Heading(Screen.EDITOR.title.local(), l("Редактирование, проверка и экспорт промпта", "Edit, validate and export your prompt", "Редагування, перевірка й експорт промпту"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = model::newPrompt, enabled = !ui.busy) { Text(l("Новый промпт", "New prompt", "Новий промпт")) }
            OutlinedButton(onClick = import, enabled = !ui.busy) { Text(l("Импорт файла", "Import file", "Імпорт файлу")) }
        }
        if (base == null || draft == null) {
            Panel { Text(l("Откройте промпт из истории или создайте новый.", "Open a prompt from history or create a new one.", "Відкрийте промпт з історії або створіть новий.")) }
            return@Page
        }
        val (title, text, format, project) = draft
        var revisions by remember { mutableStateOf(false) }
        var pendingRevision by remember { mutableStateOf<Revision?>(null) }
        var exportDialog by remember { mutableStateOf(false) }
        var templateDialog by remember { mutableStateOf(false) }
        var discard by remember { mutableStateOf(false) }
        var checking by remember { mutableStateOf(false) }
        var variantDialog by remember { mutableStateOf(false) }
        var filling by remember { mutableStateOf<TemplateFill?>(null) }
        val context = LocalContext.current
        val variables = remember(text.text) { runCatching { templateVariables(text.text) }.getOrDefault(emptyList()) }
        val variants = remember(base.mode, format, text.text) {
            if (base.mode != Mode.VARIANTS) emptyList()
            else splitVariants(runCatching { PromptFiles.export(base.copy(body = text.text, format = format), Format.TEXT) }
                .getOrDefault(text.text)).takeIf { it.size > 1 }.orEmpty()
        }
        val dirty = ui.recoverEditor() != null
        val savedRevisions = remember(base.revisions) { base.revisions.filter { it.body.isNotBlank() } }
        val current = base.copy(title = title, body = text.text, format = format, projectId = project)
        val noProject = l("Без проекта", "No project", "Без проєкту")
        Panel {
            if (dirty) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(l("Черновик редактора", "Editor draft", "Чернетка редактора"),
                        Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    if (!draft.matches(base)) {
                        TextButton(onClick = { discard = true }, enabled = !ui.busy) {
                            Text(l("Сбросить правки", "Discard edits", "Скинути правки"))
                        }
                    }
                }
            }
            Field(title, { next -> model.updateDraft { it.copy(title = next) } },
                l("Название", "Title", "Назва"), limit = 120, enabled = !ui.busy)
            val schemes = MaterialTheme.colorScheme
            val markdown = remember(schemes.primary, schemes.secondary) { MarkdownColor(schemes.primary, schemes.secondary) }
            OutlinedTextField(text, { next ->
                if (next.text.length <= MAX_TEXT) model.updateDraft { it.copy(text = next) } else model.status("text_limit")
            }, Modifier.fillMaxWidth(),
                label = { Text(l("Текст промпта", "Prompt text", "Текст промпту")) },
                minLines = 10, maxLines = 22, enabled = !ui.busy, shape = RoundedCornerShape(14.dp),
                visualTransformation = if (format == Format.MARKDOWN) markdown else VisualTransformation.None,
                textStyle = MaterialTheme.typography.bodyMedium)
            Text("${text.text.characters()} ${l("симв.", "chars", "симв.")} · ~${tokenEstimate(text.text)} ${l("ток.", "tokens", "ток.")}",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Choice(l("Формат", "Format", "Формат"), format.name, Format.entries, { it.name }, enabled = !ui.busy) { next ->
                model.updateDraft { it.copy(format = next) }
            }
            if (ui.archive.projects.isNotEmpty()) {
                val projects = mapOf("" to noProject) + ui.archive.projects.associate { it.id to it.title }
                Choice(l("Проект", "Project", "Проєкт"), projects[project] ?: noProject,
                    projects.keys.toList(), { projects.getValue(it) }, enabled = !ui.busy) { next ->
                    model.updateDraft { it.copy(projectId = next) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = {
                    model.saveEditor(base, title, text.text, format, project)
                }, enabled = !ui.busy && title.isNotBlank() && text.text.isNotBlank()) { Text(l("Сохранить", "Save", "Зберегти")) }
                OutlinedButton(onClick = {
                    clipboard?.setPrimaryClip(ClipData.newPlainText("PromptForge", text.text))
                    model.status("copied")
                }, enabled = text.text.isNotBlank()) { Text(l("Копировать", "Copy", "Копіювати")) }
                OutlinedButton(onClick = {
                    if (text.text.length > MAX_SHARE) model.status("share_limit")
                    else context.startActivity(Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.text), null))
                }, enabled = text.text.isNotBlank()) { Text(l("Поделиться", "Share", "Поділитися")) }
                if (variables.isNotEmpty()) OutlinedButton(onClick = {
                    filling = TemplateFill(Template(id = base.id, title = title, body = text.text), variables)
                }) { Text(l("Заполнить и копировать", "Fill and copy", "Заповнити й копіювати")) }
                OutlinedButton(onClick = { checking = true }, enabled = text.text.isNotBlank()) {
                    Text(l("Проверить без AI", "Check without AI", "Перевірити без AI"))
                }
                if (variants.isNotEmpty()) OutlinedButton(onClick = { variantDialog = true }, enabled = !ui.busy) {
                    Text(l("Открыть вариант", "Open a variant", "Відкрити варіант") + " (${variants.size})")
                }
                OutlinedButton(onClick = { exportDialog = true }, enabled = text.text.isNotBlank()) { Text(l("Экспорт", "Export", "Експорт")) }
                OutlinedButton(onClick = { templateDialog = true }, enabled = !ui.busy && text.text.isNotBlank()) {
                    Text(l("Сохранить как шаблон", "Save as template", "Зберегти як шаблон"))
                }
            }
        }
        Panel {
            Section(l("Работа с версиями", "Versions and editing", "Робота з версіями"),
                l("Выделите текст, чтобы улучшить только этот фрагмент через выбранного провайдера. Сохранение новой редакции добавляет предыдущий текст в версии.",
                    "Select text to improve only that fragment through the current provider. Saving an edit retains the previous text as a revision.",
                    "Виділіть текст, щоб поліпшити лише цей уривок через вибраного провайдера. Збереження редакції додає попередній текст до версій."))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val selection = text.selection
                OutlinedButton(onClick = {
                    model.prepare(false, current, selection.min until selection.max)
                }, enabled = !ui.busy && !selection.collapsed) { Text(l("Улучшить выделение", "Improve selection", "Поліпшити виділене")) }
                OutlinedButton(onClick = { model.openInStudio(current, original = false) },
                    enabled = !ui.busy && text.text.isNotBlank()) {
                    Text(l("Доработать в студии", "Refine in studio", "Доопрацювати у студії"))
                }
                if (base.original.isNotBlank()) {
                    OutlinedButton(onClick = { model.openInStudio(current, original = true) }, enabled = !ui.busy) {
                        Text(l("Повторить по исходнику", "Regenerate from original", "Повторити за оригіналом"))
                    }
                }
                OutlinedButton(onClick = { model.show(Screen.COMPARE) }, enabled = text.text.isNotBlank()) {
                    Text(l("Сравнить", "Compare", "Порівняти"))
                }
                OutlinedButton(onClick = { revisions = true }, enabled = savedRevisions.isNotEmpty() && !ui.busy) {
                    Text(l("Версии", "Revisions", "Версії") + " (${savedRevisions.size})")
                }
                if (ui.archive.prompts.any { it.id == base.id }) {
                    OutlinedButton(onClick = { model.favorite(base) }, enabled = !ui.busy) {
                        Text(if (base.favorite) l("Убрать из избранного", "Remove favorite", "Вилучити з обраного")
                            else l("В избранное", "Favorite", "До обраного"))
                    }
                }
            }
        }
        if (ui.busy) RunProgress(ui)
        filling?.let { fill ->
            TemplateValuesDialog(fill, { filling = null }, { values ->
                runCatching { fillTemplate(fill.template.body, values) }.onSuccess {
                    clipboard?.setPrimaryClip(ClipData.newPlainText("PromptForge", it))
                    model.status("copied")
                }.onFailure { model.status("text_limit") }
                filling = null
            }, l("Копировать результат", "Copy result", "Копіювати результат"))
        }
        if (checking) {
            val hints = remember(text.text) { checkPrompt(text.text) }
            val tidy = remember(text.text, format) { tidyPrompt(text.text, format) }
            AlertDialog(onDismissRequest = { checking = false },
                title = { Text(l("Локальная проверка", "Local check", "Локальна перевірка")) },
                text = {
                    Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(l("Простые признаки без AI и расходов. Это подсказки, а не оценка качества.",
                            "Simple signals, no AI and no cost. These are hints, not a quality score.",
                            "Прості ознаки без AI та витрат. Це підказки, а не оцінка якості."),
                            style = MaterialTheme.typography.bodySmall)
                        if (hints.isEmpty()) Text(l("Явных пробелов не найдено.", "No obvious gaps found.", "Явних прогалин не знайдено."))
                        hints.forEach { Text("• " + it.title.local()) }
                        if (tidy != text.text) Text(l("Можно убрать повторы и пустые строки", "Repeats and blank lines can be removed",
                            "Можна прибрати повтори й порожні рядки") + " · ~${tokenEstimate(text.text)} → ~${tokenEstimate(tidy)}")
                    }
                },
                confirmButton = {
                    if (tidy != text.text) TextButton(onClick = {
                        model.updateDraft { it.copy(text = TextFieldValue(tidy)) }
                        checking = false
                    }, enabled = !ui.busy) { Text(l("Убрать лишнее", "Tidy up", "Прибрати зайве")) }
                },
                dismissButton = { TextButton(onClick = { checking = false }) { Text(l("Закрыть", "Close", "Закрити")) } })
        }
        if (variantDialog) AlertDialog(onDismissRequest = { variantDialog = false },
            title = { Text(l("Выберите вариант", "Choose a variant", "Виберіть варіант")) },
            text = {
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 450.dp)) {
                    items(variants.size) { index ->
                        ListItem(headlineContent = { Text("${index + 1} · ~${tokenEstimate(variants[index])} " + l("ток.", "tokens", "ток.")) },
                            supportingContent = { Text(variants[index].take(150), maxLines = 3) },
                            modifier = Modifier.clickable { variantDialog = false; model.openVariant(base, variants[index], index + 1) })
                    }
                }
            }, confirmButton = { TextButton(onClick = { variantDialog = false }) { Text(l("Закрыть", "Close", "Закрити")) } })
        if (discard) Confirm(l("Сбросить правки?", "Discard edits?", "Скинути правки?"),
            l("Редактор вернётся к исходному состоянию открытого промпта.", "The editor will return to the opened prompt.", "Редактор повернеться до початкового стану відкритого промпту."),
            l("Сбросить", "Discard", "Скинути"), { discard = false }) {
                model.discardEditorChanges()
                discard = false
            }
        pendingRevision?.let { revision ->
            Confirm(l("Загрузить прежнюю версию?", "Load earlier version?", "Завантажити попередню версію?"),
                l("Текущие правки будут заменены текстом выбранной версии.", "The selected version will replace the current edits.", "Текст вибраної версії замінить поточні правки."),
                l("Загрузить", "Load", "Завантажити"), { pendingRevision = null }) {
                model.updateDraft { it.copy(text = TextFieldValue(revision.body), format = revision.format ?: it.format) }
                pendingRevision = null
            }
        }
        if (templateDialog) {
            var name by remember { mutableStateOf(title.trim()) }
            EditDialog(l("Шаблон из редактора", "Template from editor", "Шаблон із редактора"),
                { templateDialog = false }, name.isNotBlank(), {
                    model.addEditorTemplate(name, current)
                    templateDialog = false
                }) {
                Field(name, { name = it }, l("Название шаблона", "Template name", "Назва шаблону"), limit = 120)
            }
        }
        if (base.notes.isNotEmpty()) Panel {
            Section(l("Итоги этапов", "Stage summaries", "Підсумки етапів"))
            base.notes.forEach { note ->
                Text(note.stage.title.local(), fontWeight = FontWeight.SemiBold)
                SelectionContainer { Text(note.summary, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        base.savingsFor(text.text)?.let { savings ->
            Panel {
                val related = l("Оценка для результата оптимизации", "Estimated optimization result", "Оцінка результату оптимізації")
                Text(when {
                    savings > 0 -> "$related · " + l("на ~$savings ток. меньше", "~$savings fewer tokens", "на ~$savings ток. менше")
                    savings < 0 -> "$related · " + l("на ~${-savings.toLong()} ток. больше", "~${-savings.toLong()} more tokens", "на ~${-savings.toLong()} ток. більше")
                    else -> "$related · " + l("размер примерно одинаковый", "about the same size", "приблизно той самий розмір")
                })
            }
        }
        if (revisions) AlertDialog(onDismissRequest = { revisions = false }, title = { Text(l("Предыдущие редакции", "Previous revisions", "Попередні редакції")) },
            text = {
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 450.dp)) {
                    items(savedRevisions.size) { index ->
                        val revision = savedRevisions[index]
                        ListItem(headlineContent = { Text(displayTime(revision.time)) },
                            supportingContent = { Text(revision.body.take(150), maxLines = 3) },
                            trailingContent = {
                                TextButton(onClick = {
                                    if (dirty) pendingRevision = revision
                                    else model.updateDraft { it.copy(text = TextFieldValue(revision.body), format = revision.format ?: it.format) }
                                    revisions = false
                                }) {
                                    Text(l("В редактор", "Load", "До редактора"))
                                }
                            })
                    }
                }
            }, confirmButton = { TextButton(onClick = { revisions = false }) { Text(l("Закрыть", "Close", "Закрити")) } })
        if (exportDialog) AlertDialog(onDismissRequest = { exportDialog = false }, title = { Text(l("Формат файла", "File format", "Формат файлу")) },
            text = {
                Column {
                    listOf(Format.TEXT, Format.MARKDOWN, Format.JSON, Format.YAML, Format.XML).forEach { item ->
                        TextButton(onClick = { exportDialog = false; model.exportPrompt(current, item, export) }) { Text(item.name) }
                    }
                }
            }, confirmButton = { TextButton(onClick = { exportDialog = false }) { Text(l("Отмена", "Cancel", "Скасувати")) } })
    }
}

private class MarkdownColor(private val primary: Color, private val accent: Color) : VisualTransformation {
    private val spans = Regex("(?m)^#{1,6} .+$|\u0060[^\u0060\\n]+\u0060|\\*\\*[^*\\n]+\\*\\*|^> .+$")
    override fun filter(text: AnnotatedString): TransformedText {
        val styled = AnnotatedString.Builder(text)
        if (text.length <= 40_000) {
            spans.findAll(text.text).forEach { match ->
                val style = when {
                    match.value.startsWith("#") -> SpanStyle(color = primary, fontWeight = FontWeight.Bold)
                    match.value.startsWith("\u0060") -> SpanStyle(color = accent, fontFamily = FontFamily.Monospace)
                    match.value.startsWith(">") -> SpanStyle(color = accent, fontStyle = FontStyle.Italic)
                    else -> SpanStyle(fontWeight = FontWeight.Bold)
                }
                styled.addStyle(style, match.range.first, match.range.last + 1)
            }
        }
        return TransformedText(styled.toAnnotatedString(), OffsetMapping.Identity)
    }
}

@Composable
fun displayTime(time: Long): String = java.text.DateFormat.getDateTimeInstance(
    java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT,
    java.util.Locale.forLanguageTag(LocalLanguage.current.name.lowercase())
).format(java.util.Date(time))
