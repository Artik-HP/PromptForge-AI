package app.promptforge.studio

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun StudioScreen(ui: UiState, model: StudioViewModel) {
    // The run bar stays at the bottom; with the keyboard open it moves into the page so it cannot cover the text.
    val typing = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    Column(Modifier.fillMaxSize()) {
        Page(Modifier.weight(1f)) {
            Heading(Screen.STUDIO.title.local(), l("Опишите задачу — получите готовый промпт.", "Describe a task and get a finished prompt.", "Опишіть завдання — отримайте готовий промпт."))
            if (ui.busy) RunProgress(ui)
            StudioForm(ui, model, lines = 4)
            if (typing) StudioRun(ui, model)
        }
        if (!typing) Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (ui.busy || ui.loadingModels) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(ui.stage?.title?.local() ?: l("Подключение", "Connecting", "Підключення"), style = MaterialTheme.typography.labelMedium)
                }
                StudioRun(ui, model)
            }
        }
    }
}

@Composable
fun RunProgress(ui: UiState) {
    Panel {
        Section(ui.stage?.title?.local() ?: l("Готовлю промпт", "Preparing the prompt", "Готую промпт"))
        LinearProgressIndicator(Modifier.fillMaxWidth())
        if (ui.stream.isNotBlank()) Text(ui.stream.takeLast(2400), style = MaterialTheme.typography.bodySmall)
    }
}

fun Settings.replaceProvider(profile: ProviderProfile): Settings =
    copy(providers = providers.map { if (it.id == profile.id) profile else it })
