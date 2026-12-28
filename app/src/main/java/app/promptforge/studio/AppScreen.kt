package app.promptforge.studio

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
fun AppScreen(ui: UiState, model: StudioViewModel) {
    val language = LocalLanguage.current
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    Page {
        Heading(Screen.APP.title.local(), l(
            "Промпт, по которому AI-агент создаст программу с нуля и доведёт её до нормальной версии: план, каркас, данные, функции, интерфейс, тесты и выпуск.",
            "A prompt that lets an AI agent build an app from scratch to a solid release: plan, skeleton, data, features, interface, tests and release.",
            "Промпт, за яким AI-агент створить програму з нуля й доведе її до нормальної версії: план, каркас, дані, функції, інтерфейс, тести й випуск."), help = HelpTopic.APP)
        AppForm(ui.app, model::app)
        AppResult(ui.app, ui.busy, model::openApp, model::refineApp, { model.saveAppPhases(language) }) { text ->
            if (text.length > MAX_SHARE) model.status("share_limit")
            else {
                clipboard?.setPrimaryClip(ClipData.newPlainText("PromptForge", text))
                model.status("copied")
            }
        }
    }
}
