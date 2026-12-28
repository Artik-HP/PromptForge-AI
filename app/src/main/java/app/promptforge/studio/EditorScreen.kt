package app.promptforge.studio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
        Heading(Screen.EDITOR.title.local(), l("Проверьте промпт и скопируйте его в свою нейросеть.", "Check the prompt and copy it into your AI.", "Перевірте промпт і скопіюйте його у свою нейромережу."))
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
        var templateBody by remember { mutableStateOf<String?>(null) }
        var discard by remember { mutableStateOf(false) }
        var variantDialog by remember { mutableStateOf(false) }
        val context = LocalContext.current
        val variants = remember(base.mode, format, text.text) { variantsOf(base, text.text, format) }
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
            val selection = text.selection
            if (!selection.collapsed) OutlinedButton(onClick = { model.prepare(false, current, selection.min until selection.max) }, enabled = !ui.busy) {
                Text(l("Улучшить выделение с AI", "Improve selection with AI", "Поліпшити виділене з AI"))
            }
            EditorTools(base, title, text.text, format, !ui.busy, base.generationOptions?.target ?: ui.options.target,
                save = { model.saveEditor(base, title, text.text, format, project) },
                copy = { value ->
                    clipboard?.setPrimaryClip(ClipData.newPlainText("PromptForge", value))
                    model.status("copied")
                },
                change = { value -> model.updateDraft { it.copy(text = TextFieldValue(value)) } },
                addTemplate = { templateBody = it },
                extra = listOf(MenuEntry(label("Поделиться", "Share", "Поділитися"),
                    label("Отправить текст в другое приложение.", "Send the text to another app.", "Надіслати текст в інший застосунок."), text.text.isNotBlank()) {
                    if (text.text.length > MAX_SHARE) model.status("share_limit")
                    else context.startActivity(Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.text), null))
                }) + editorEntries(current, ui.archive.prompts.any { it.id == base.id }, savedRevisions.size, variants.size, !ui.busy,
                    export = { exportDialog = true }, refine = { model.openInStudio(current, original = false) },
                    regenerate = { model.openInStudio(current, original = true) }, compare = { model.show(Screen.COMPARE) },
                    history = { revisions = true }, openVariant = { variantDialog = true }, favorite = { model.favorite(base) }))
        }
        ResultCard(base.copy(body = text.text))
        if (ui.busy) RunProgress(ui)
        if (variantDialog) VariantsDialog(variants, { variantDialog = false }) { value, number ->
            variantDialog = false; model.openVariant(base, value, number)
        }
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
        templateBody?.let { value ->
            var name by remember { mutableStateOf(title.trim()) }
            EditDialog(l("Шаблон из редактора", "Template from editor", "Шаблон із редактора"),
                { templateBody = null }, name.isNotBlank(), {
                    model.addEditorTemplate(name, current.copy(body = value))
                    templateBody = null
                }) {
                Field(name, { name = it }, l("Название шаблона", "Template name", "Назва шаблону"), limit = 120)
            }
        }
        if (revisions) RevisionsDialog(savedRevisions, { revisions = false }) { revision ->
            if (dirty) pendingRevision = revision
            else model.updateDraft { it.copy(text = TextFieldValue(revision.body), format = revision.format ?: it.format) }
            revisions = false
        }
        if (exportDialog) ExportDialog({ exportDialog = false }) { item -> model.exportPrompt(current, item, export) }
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
