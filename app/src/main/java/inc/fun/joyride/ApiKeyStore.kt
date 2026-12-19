package inc.`fun`.joyride

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties.*
import android.util.Base64
import java.security.Key
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/** The user's own Gemini API key, encrypted with an Android Keystore key. There is no account and no sign-in. */
class ApiKeyStore(context: Context) {
    private val store = context.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val alias = "joyride.apikey"
    val signedIn get() = store.contains("gemini_key")

    private fun key(): Key {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keys.getKey(alias, null) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
                .setBlockModes(BLOCK_MODE_GCM).setEncryptionPaddings(ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    fun save(apiKey: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(apiKey.trim().toByteArray())
        check(store.edit().putString("gemini_key", Base64.encodeToString(bytes, Base64.NO_WRAP)).commit())
    }

    /** The saved key, or null if none is saved or it can no longer be decrypted. */
    fun read(): String? = runCatching {
        val data = Base64.decode(store.getString("gemini_key", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOf(12)))
        String(cipher.doFinal(data, 12, data.size - 12))
    }.getOrNull()

    /** Models to try. A model saved in settings ("gemini_model") replaces the built-in list. */
    fun models(): List<String> = store.getString("gemini_model", null)?.takeIf { it.isNotBlank() }?.let { listOf(it.trim()) }
        ?: inc.`fun`.joyride.skydive.LiveTools.DEFAULT_MODELS

    fun signOut() {
        store.edit().clear().apply()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias) }
    }
}
