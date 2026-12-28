package app.cookidont.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class Tokens(val access: String, val refresh: String, val expiresAt: Long)

/** Tokens in a file encrypted with a key that never leaves the phone's keystore. */
class TokenStore(context: Context) {
    private val file = File(context.filesDir, "tokens.bin")

    fun load(): Tokens? {
        if (!file.exists()) return null
        return try {
            val bytes = AtomicFile(file).readFully()
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV))
            Json.decodeFromString(cipher.doFinal(bytes, IV, bytes.size - IV).decodeToString())
        } catch (_: GeneralSecurityException) {
            null // key gone, e.g. after a restore: sign in again
        }
    }

    fun save(tokens: Tokens) {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        file.writeAtomically(cipher.iv + cipher.doFinal(Json.encodeToString(tokens).encodeToByteArray()))
    }

    fun clear() = AtomicFile(file).delete()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
            generateKey()
        }
    }

    private companion object {
        const val ALIAS = "cookidoo-tokens"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV = 12
    }
}

internal fun File.writeAtomically(bytes: ByteArray) {
    val atomic = AtomicFile(this)
    val out = atomic.startWrite()
    try {
        out.write(bytes)
        atomic.finishWrite(out)
    } catch (e: java.io.IOException) {
        atomic.failWrite(out)
        throw e
    }
}
