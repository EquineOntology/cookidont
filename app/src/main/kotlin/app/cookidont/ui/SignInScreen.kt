package app.cookidont.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cookidont.CookidontModel
import app.cookidont.data.Cookidoo

/** Cookidoo's own login page. The app reads only the address it ends on. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SignInScreen(model: CookidontModel) {
    val problem by model.problem.collectAsStateWithLifecycle()
    val attempt by model.attempt.collectAsStateWithLifecycle()
    val words = model.saved.collectAsStateWithLifecycle().value.lang.words
    var offline by remember(attempt) { mutableStateOf(false) }
    Scaffold { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            Text(problem?.invoke(words) ?: words.signIn, Modifier.padding(16.dp))
            if (offline) {
                Text(words.pageFailed, Modifier.padding(16.dp, 0.dp))
                Button({ model.retrySignIn() }, Modifier.padding(16.dp)) { Text(words.retry) }
            } else key(attempt) {
                // Without explicit size and clipping a WebView paints over the whole screen.
                AndroidView(modifier = Modifier.fillMaxSize().clipToBounds(), factory = { context ->
                    WebView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        var done = false
                        fun caught(url: String): Boolean {
                            if (!url.startsWith(Cookidoo.REDIRECT)) return false
                            if (!done) {
                                done = true
                                CookieManager.getInstance().removeAllCookies(null)
                                model.finishSignIn(url)
                            }
                            return true
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                                caught(request.url.toString())

                            override fun onReceivedError(v: WebView, request: WebResourceRequest, e: WebResourceError) {
                                if (!caught(request.url.toString()) && request.isForMainFrame) offline = true
                            }
                        }
                        loadUrl(attempt.url)
                    }
                }, onRelease = { it.destroy() })
            }
        }
    }
}
