package app.cookidont

import android.app.Application
import android.app.UiModeManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.cookidont.core.Country
import app.cookidont.core.Lang
import app.cookidont.core.Theme
import app.cookidont.core.Words
import app.cookidont.data.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import java.io.IOException

class CookidontModel(app: Application) : AndroidViewModel(app) {
    private val cookidoo = (app as CookidontApp).cookidoo
    private val shopping = (app as CookidontApp).shopping
    private var syncJob: Job? = null

    val saved = shopping.saved
    val signedIn = MutableStateFlow(cookidoo.signedIn)
    val busy = MutableStateFlow(false)
    val problem = MutableStateFlow<((Words) -> String)?>(null)

    init {
        // A background send that got through makes any "no network" message stale.
        viewModelScope.launch { saved.map { it.fetchedAt }.distinctUntilChanged().drop(1).collect { problem.value = null } }
    }

    val attempt = MutableStateFlow(cookidoo.beginSignIn())

    fun finishSignIn(address: String) = viewModelScope.launch {
        try {
            cookidoo.finishSignIn(attempt.value, address)
            problem.value = null
            signedIn.value = true
            sync()
        } catch (_: IOException) {
            retrySignIn { it.signInFailed }
        } catch (_: SignedOutException) {
            retrySignIn { it.signInFailed }
        }
    }

    /** A fresh attempt each time: a sign-in address works only once. */
    fun retrySignIn(message: ((Words) -> String)? = null) {
        problem.value = message
        attempt.value = cookidoo.beginSignIn()
    }

    fun signOut() {
        syncJob?.cancel()
        SendTicksWorker.cancel(getApplication())
        cookidoo.signOut()
        shopping.forget()
        retrySignIn()
        signedIn.value = false
    }

    fun add(name: String) {
        if (shopping.add(name)) send()
    }

    fun rename(id: String, name: String) {
        shopping.rename(id, name)
        send()
    }

    fun remove(id: String) {
        shopping.remove(id)
        send()
    }

    fun toggle(ids: List<String>) {
        shopping.toggle(ids)
        send()
    }

    private fun send() {
        // The background job is the safety net: it outlives the app and waits for a
        // network. While the app is open, the quicker sync below usually wins.
        SendTicksWorker.schedule(getApplication())
        sync(wait = 1_500) // a run of changes becomes one request
    }

    fun finishTrip() = shopping.finishTrip()

    fun setLang(lang: Lang) = shopping.setLang(lang)

    fun setCountry(country: Country) = shopping.setCountry(country)

    fun setTheme(theme: Theme) {
        shopping.setTheme(theme)
        // Android 12 and later remember it too, so the start-up screen and the sign-in page match.
        if (Build.VERSION.SDK_INT >= 31) getApplication<Application>().getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (theme) {
                Theme.AUTO -> UiModeManager.MODE_NIGHT_AUTO
                Theme.LIGHT -> UiModeManager.MODE_NIGHT_NO
                Theme.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }

    fun setStaple(ref: String, staple: Boolean) = shopping.setStaple(ref, staple)

    fun sync(wait: Long = 0) {
        if (!signedIn.value) return
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            delay(wait)
            busy.value = true
            try {
                shopping.sync()
                problem.value = null
            } catch (_: SignedOutException) {
                retrySignIn { it.signInExpired }
                signedIn.value = false
            } catch (e: HttpException) {
                problem.value = { it.serverError(e.status) }
            } catch (_: IOException) {
                problem.value = { it.offline }
            } catch (_: SerializationException) {
                problem.value = { it.changed }
            } finally {
                busy.value = false
            }
        }
    }
}
