package app.cookidont

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.cookidont.core.Theme
import app.cookidont.ui.ListScreen
import app.cookidont.ui.MarketTheme
import app.cookidont.ui.SignInScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val model: CookidontModel = viewModel()
            val saved by model.saved.collectAsStateWithLifecycle()
            val dark = if (saved.theme == Theme.AUTO) isSystemInDarkTheme() else saved.theme == Theme.DARK
            val signedIn by model.signedIn.collectAsStateWithLifecycle()
            // The clock and the navigation buttons have to suit what lies under them, not the phone's
            // theme. Below the list that is our bar, which is dark in the light theme and light in the dark one.
            val darkBelow = dark != (signedIn && saved.list != null)
            LaunchedEffect(dark, darkBelow) {
                fun bar(dark: Boolean) = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(bar(dark), bar(darkBelow))
            }
            MarketTheme(dark) {
                if (signedIn) {
                    LifecycleResumeEffect(Unit) { model.sync(); onPauseOrDispose {} }
                    ListScreen(model, dark)
                } else SignInScreen(model)
            }
        }
    }
}
