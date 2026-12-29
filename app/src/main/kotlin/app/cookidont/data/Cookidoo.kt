package app.cookidont.data

import android.net.Uri
import android.util.Base64
import app.cookidont.BuildConfig
import app.cookidont.core.RawDetails
import app.cookidont.core.RawList
import app.cookidont.core.RawTyped
import app.cookidont.core.number
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

class SignedOutException : Exception()
class HttpException(val status: Int) : IOException("HTTP $status")

@Serializable
data class Tick(
    val id: String,
    @SerialName("isOwned") val owned: Boolean,
    /** Milliseconds, as Cookidoo's own clients send it. */
    @SerialName("ownedTimestamp") val at: Long,
)

/** One sign-in attempt: open [url], then hand the final app address to [Cookidoo.finishSignIn]. */
class SignIn(val url: String, internal val state: String, internal val verifier: String)

/**
 * The few Cookidoo calls the app needs. Unofficial: the sign-in is the phone
 * app's public OAuth client with PKCE, as worked out by miaucl/cookidoo-api.
 */
class Cookidoo(private val store: TokenStore) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val refreshing = Mutex()

    val signedIn get() = store.load() != null

    fun beginSignIn(): SignIn {
        val verifier = random()
        val challenge = base64(MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray()))
        val state = random()
        val url = Uri.parse("$CIAM/authz-srv/authz").buildUpon().apply {
            mapOf(
                "response_type" to "code", "client_id" to CLIENT, "redirect_uri" to REDIRECT, "market" to "at",
                "scope" to "openid profile email offline offline_access", "state" to state,
                "code_challenge" to challenge, "code_challenge_method" to "S256", "ui_locales" to LANGUAGE,
            ).forEach { (k, v) -> appendQueryParameter(k, v) }
        }.build().toString()
        return SignIn(url, state, verifier)
    }

    suspend fun finishSignIn(attempt: SignIn, address: String) {
        val uri = Uri.parse(address)
        val code = uri.getQueryParameter("code")
        if (uri.getQueryParameter("state") != attempt.state || code.isNullOrEmpty()) throw SignedOutException()
        requestTokens(
            mapOf(
                "grant_type" to "authorization_code", "code" to code, "redirect_uri" to REDIRECT,
                "code_verifier" to attempt.verifier, "client_id" to CLIENT,
            ), previousRefresh = null,
        )
    }

    fun signOut() = store.clear()

    suspend fun readList(): RawList = json.decodeFromString(call("shopping/$LANGUAGE"))

    /** Standard English names by ingredient number, for ingredients the app does not know. */
    suspend fun readNames(recipe: String): Map<String, String> =
        json.decodeFromString<RawDetails>(call("recipes/recipe/$LANGUAGE/$recipe"))
            .ingredients.associate { number(it.id) to it.defaultTitle.orEmpty() }

    suspend fun tickRows(ticks: List<Tick>) {
        call("shopping/$LANGUAGE/owned-ingredients/ownership/edit", json.encodeToString(mapOf("ingredients" to ticks)))
    }

    suspend fun tickTyped(ticks: List<Tick>) {
        call("shopping/$LANGUAGE/additional-items/ownership/edit", json.encodeToString(mapOf("additionalItems" to ticks)))
    }

    /** The new items, with the ids Cookidoo gave them. */
    suspend fun add(names: List<String>): List<RawTyped> =
        json.decodeFromString<Reply>(
            call("shopping/$LANGUAGE/additional-items/add", json.encodeToString(mapOf("itemsValue" to names)), once = true)
        ).data

    suspend fun rename(names: Map<String, String>) {
        val items = names.map { (id, name) -> mapOf("id" to id, "name" to name) }
        call("shopping/$LANGUAGE/additional-items/edit", json.encodeToString(mapOf("additionalItems" to items)))
    }

    suspend fun remove(ids: Set<String>) {
        call("shopping/$LANGUAGE/additional-items/remove", json.encodeToString(mapOf("additionalItemIDs" to ids)))
    }

    private suspend fun call(path: String, body: String? = null, once: Boolean = false): String {
        val access = accessToken()
        return try {
            http("$SITE/$path", body, "application/json", access, once)
        } catch (e: HttpException) {
            if (e.status != 401) throw e
            http("$SITE/$path", body, "application/json", accessToken(rejected = access), once)
        }
    }

    /** One refresh at a time: the server may retire a refresh token once used. */
    private suspend fun accessToken(rejected: String? = null): String = refreshing.withLock {
        val now = store.load() ?: throw SignedOutException()
        if (now.access != rejected && System.currentTimeMillis() < now.expiresAt - 5 * 60_000) return now.access
        try {
            requestTokens(
                mapOf("grant_type" to "refresh_token", "refresh_token" to now.refresh, "client_id" to CLIENT), now.refresh,
            ).access
        } catch (e: HttpException) {
            // Only a clear refusal means signed out; a server fault does not.
            if (e.status !in listOf(400, 401, 403)) throw e
            store.clear()
            throw SignedOutException()
        }
    }

    private suspend fun requestTokens(form: Map<String, String>, previousRefresh: String?): Tokens {
        val body = form.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val reply = json.decodeFromString<TokenReply>(
            http("$CIAM/token-srv/token", body, "application/x-www-form-urlencoded")
        )
        val refresh = reply.refresh ?: previousRefresh ?: throw SignedOutException()
        return Tokens(reply.access, refresh, System.currentTimeMillis() + reply.seconds * 1000).also(store::save)
    }

    /** [once] stops Android from quietly repeating a request whose connection broke. */
    private suspend fun http(url: String, body: String?, type: String, bearer: String? = null, once: Boolean = false): String =
        withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 20_000
                c.instanceFollowRedirects = false // an API call that redirects is a login page, not data
                c.setRequestProperty("Accept", "application/json")
                bearer?.let { c.setRequestProperty("Authorization", "Bearer $it") }
                if (body != null) {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", type)
                    val bytes = body.encodeToByteArray()
                    if (once) c.setFixedLengthStreamingMode(bytes.size)
                    c.outputStream.use { it.write(bytes) }
                }
                if (c.responseCode !in 200..299) throw HttpException(c.responseCode)
                c.inputStream.use { it.readBytes().decodeToString() }
            } finally {
                c.disconnect()
            }
        }

    @Serializable
    private data class Reply(val data: List<RawTyped>)

    @Serializable
    private data class TokenReply(
        @SerialName("access_token") val access: String,
        @SerialName("refresh_token") val refresh: String? = null,
        @SerialName("expires_in") val seconds: Long = 43_200,
    )

    private fun random() = base64(ByteArray(48).also { SecureRandom().nextBytes(it) })
    private fun base64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    companion object {
        const val REDIRECT = "com.vorwerk.cookidoo://code-grant"
        private const val CIAM = BuildConfig.CIAM
        private const val SITE = BuildConfig.SITE
        private const val CLIENT = "mobile-android"
        private const val LANGUAGE = "de-AT"
    }
}
