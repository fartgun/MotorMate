package uk.motormate.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import uk.motormate.app.data.ThemeChoice
import uk.motormate.app.ui.AppRoot
import uk.motormate.app.ui.AppViewModel
import uk.motormate.app.ui.MotorTheme
import uk.motormate.app.ui.UiState
import uk.motormate.app.ui.isDark
import uk.motormate.core.EntryType

/** The app's only Activity: the window Android gives us. Everything inside it is Compose. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()
    private val quickAdd = mutableStateOf<EntryType?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readShortcut(intent)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val theme = (state as? UiState.Ready)?.settings?.theme ?: ThemeChoice.DARK
            val dark = isDark(theme)
            LaunchedEffect(dark) {
                val clear = android.graphics.Color.TRANSPARENT
                val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(style, style)
            }
            MotorTheme(theme) { AppRoot(model, state, quickAdd.value) { quickAdd.value = null } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShortcut(intent)
    }

    private fun readShortcut(intent: Intent) {
        quickAdd.value = EntryType.entries.firstOrNull { it.name == intent.getStringExtra(QUICK_ADD) }
    }

    companion object { const val QUICK_ADD = "quickAdd" }
}
