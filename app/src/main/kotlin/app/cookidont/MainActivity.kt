package app.cookidont

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.cookidont.ui.ListScreen
import app.cookidont.ui.SheetTheme
import app.cookidont.ui.SignInScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SheetTheme {
                val model: CookidontModel = viewModel()
                val signedIn by model.signedIn.collectAsStateWithLifecycle()
                if (signedIn) {
                    LifecycleResumeEffect(Unit) { model.sync(); onPauseOrDispose {} }
                    ListScreen(model)
                } else SignInScreen(model)
            }
        }
    }
}
