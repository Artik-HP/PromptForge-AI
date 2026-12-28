package app.promptforge.studio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun Page(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        content()
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun Panel(content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
fun Heading(title: String, note: String? = null, help: HelpTopic? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            if (help != null) TopicHelp(help)
        }
        if (note != null) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Section(title: String, explanation: String? = null, help: HelpTopic? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (help != null) TopicHelp(help) else if (explanation != null) HelpButton(title, explanation)
    }
}

@Composable
fun HelpButton(title: String, explanation: String) {
    var show by remember { mutableStateOf(false) }
    TextButton(onClick = { show = true }, modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) {
        Text("?", fontWeight = FontWeight.Bold)
    }
    if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text(title) }, text = { Text(explanation) },
        confirmButton = { TextButton(onClick = { show = false }) { Text(l("Понятно", "Done", "Зрозуміло")) } })
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, title: String, modifier: Modifier = Modifier,
    lines: Int = 1, maxLines: Int = if (lines == 1) 1 else 10, limit: Int = MAX_TEXT,
    type: KeyboardType = KeyboardType.Text, enabled: Boolean = true, help: HelpTopic? = null
) {
    // A value that is already too long can still be shortened step by step.
    val change = { next: String -> if (next.length <= limit || next.length < value.length) onChange(next) }
    OutlinedTextField(value, change, modifier.fillMaxWidth(),
        label = { Text(title) }, minLines = lines, maxLines = maxLines, enabled = enabled, singleLine = maxLines == 1,
        trailingIcon = help?.let { topic -> { TopicHelp(topic, insert = if (enabled && value.isBlank()) change else null) } },
        keyboardOptions = KeyboardOptions(keyboardType = type), shape = RoundedCornerShape(14.dp))
}

@Composable
fun <T> Choice(
    title: String, current: String, items: List<T>, itemLabel: (T) -> String, modifier: Modifier = Modifier,
    enabled: Boolean = true, itemNote: ((T) -> String)? = null, help: HelpTopic? = null, select: (T) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    if (help != null) {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Choice(title, current, items, itemLabel, Modifier.weight(1f), enabled, itemNote, null, select)
            TopicHelp(help)
        }
        return
    }
    OutlinedButton(onClick = { open = true }, modifier = modifier.fillMaxWidth().heightIn(min = 54.dp),
        enabled = enabled, shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(current, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium)
        }
        Text("⌄", Modifier.padding(start = 6.dp))
    }
    if (open) {
        var search by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { open = false }, title = { Text(title) }, text = {
            Column {
                if (items.size > 8) Field(search, { search = it }, l("Поиск", "Search", "Пошук"))
                LazyColumn(Modifier.heightIn(max = 350.dp)) {
                    items(items.filter { itemLabel(it).contains(search, ignoreCase = true) }) { item ->
                        ListItem(headlineContent = { Text(itemLabel(item)) },
                            supportingContent = itemNote?.let { note -> { Text(note(item)) } },
                            modifier = Modifier.clickable { select(item); open = false })
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { open = false }) { Text(l("Закрыть", "Close", "Закрити")) } })
    }
}

@Composable
fun Toggle(text: String, checked: Boolean, enabled: Boolean = true, help: HelpTopic? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (help != null) TopicHelp(help)
        Switch(checked, change, enabled = enabled)
    }
}

@Composable
fun Confirm(title: String, body: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },
        text = { Text(body, Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = confirm) { Text(action) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(l("Отмена", "Cancel", "Скасувати")) } })
}

@Composable
fun Metric(text: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

fun categoryName(archive: Archive, key: String, language: Language): String =
    categories.firstOrNull { it.key == key }?.title?.get(language)
        ?: archive.categories.firstOrNull { it.id == key }?.title ?: categories.first().title[language]

@Composable
fun Glyph(name: String, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val u = size.width / 24
        fun point(x: Number, y: Number) = Offset(x.toFloat() * u, y.toFloat() * u)
        fun stroke(x: Number, y: Number, x2: Number, y2: Number) =
            drawLine(color, point(x, y), point(x2, y2), 1.7f * u, StrokeCap.Round)
        fun box(x: Number, y: Number, w: Number, h: Number) =
            drawRoundRect(color, point(x, y), Size(w.toFloat() * u, h.toFloat() * u),
                androidx.compose.ui.geometry.CornerRadius(2 * u), style = Stroke(1.65f * u))
        when (name) {
            "spark", "STUDIO" -> {
                val path = Path().apply {
                    moveTo(12 * u, 1 * u); lineTo(15 * u, 9 * u); lineTo(23 * u, 12 * u); lineTo(15 * u, 15 * u)
                    lineTo(12 * u, 23 * u); lineTo(9 * u, 15 * u); lineTo(1 * u, 12 * u); lineTo(9 * u, 9 * u); close()
                }
                drawPath(path, color)
            }
            "EDITOR" -> { stroke(6, 18, 18, 6); stroke(9, 21, 21, 9); stroke(18, 6, 21, 9); stroke(6, 18, 5, 22); stroke(5, 22, 9, 21); stroke(3, 6, 11, 6) }
            "HISTORY" -> { drawCircle(color, 8.5f * u, point(12, 12), style = Stroke(1.7f * u)); stroke(12, 7, 12, 12); stroke(12, 12, 16, 14) }
            "LIBRARY" -> { box(3, 4, 5, 16); box(10, 4, 5, 16); stroke(17, 5, 21, 20) }
            "MASTER" -> { box(4, 3, 16, 18); stroke(8, 8, 16, 8); stroke(8, 12, 16, 12); stroke(8, 16, 12, 16) }
            "APP" -> { box(3, 4, 18, 16); stroke(3, 8, 21, 8); stroke(8, 12, 6, 14); stroke(6, 14, 8, 16); stroke(16, 12, 18, 14); stroke(18, 14, 16, 16); stroke(13, 11, 11, 17) }
            "ASSISTANT" -> {
                box(3, 4, 18, 13)
                stroke(8, 17, 7, 21); stroke(7, 21, 12, 17)
                (8..16 step 4).forEach { drawCircle(color, 1.2f * u, point(it, 10.5)) }
            }
            "PROJECTS" -> { box(3, 7, 18, 13); stroke(4, 4, 11, 4); stroke(11, 4, 14, 7) }
            "COMPARE" -> { box(3, 5, 7, 14); box(14, 5, 7, 14) }
            "HOME" -> { stroke(3, 11, 12, 3); stroke(12, 3, 21, 11); box(6, 10, 12, 11); stroke(10, 21, 10, 15); stroke(10, 15, 14, 15); stroke(14, 15, 14, 21) }
            "TOOLS" -> { box(3, 3, 7, 7); box(14, 3, 7, 7); box(3, 14, 7, 7); box(14, 14, 7, 7) }
            "REPO" -> {
                drawCircle(color, 2.2f * u, point(7, 5), style = Stroke(1.6f * u))
                drawCircle(color, 2.2f * u, point(7, 19), style = Stroke(1.6f * u))
                drawCircle(color, 2.2f * u, point(17, 9), style = Stroke(1.6f * u))
                stroke(7, 7, 7, 17); stroke(17, 11, 17, 13); stroke(17, 13, 9, 17)
            }
            "ANALYTICS" -> { stroke(4, 20, 22, 20); stroke(7, 16, 7, 11); stroke(12, 16, 12, 7); stroke(17, 16, 17, 4) }
            "gear", "SETTINGS" -> {
                drawCircle(color, 7.1f * u, point(12, 12), style = Stroke(1.6f * u))
                drawCircle(color, 2.8f * u, point(12, 12), style = Stroke(1.6f * u))
                stroke(12, 2, 12, 5); stroke(12, 19, 12, 22); stroke(2, 12, 5, 12); stroke(19, 12, 22, 12)
                stroke(5, 5, 7, 7); stroke(17, 17, 19, 19); stroke(5, 19, 7, 17); stroke(17, 7, 19, 5)
            }
            "HELP" -> { drawCircle(color, 9 * u, point(12, 12), style = Stroke(1.6f * u)); stroke(10, 8, 14, 8); stroke(14, 8, 14, 11); stroke(14, 11, 12, 12); drawCircle(color, u, point(12, 16)) }
            else -> (5..19 step 7).forEach { drawCircle(color, 1.7f * u, point(it, 12)) }
        }
    }
}

fun priceLabel(model: Model): String = when {
    !model.known -> "— USD"
    model.free -> "0 USD"
    else -> "${model.inputRate!!.movePointRight(6).stripTrailingZeros().toPlainString()} / ${model.outputRate!!.movePointRight(6).stripTrailingZeros().toPlainString()} USD / 1M" +
        if (model.requestRate!!.signum() == 0) "" else " + ${model.requestRate.toPlainString()} USD / request"
}
