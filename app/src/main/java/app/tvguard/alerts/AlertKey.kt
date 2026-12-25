package app.tvguard.alerts

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** The key that encrypts webhook URLs and bot tokens. Android keeps it, and the app can use it but not read it. */
object AlertKey {
    private const val KEY_STORE = "AndroidKeyStore"
    private const val NAME = "alerts"

    fun load(): SecretKey {
        val keyStore = KeyStore.getInstance(KEY_STORE).apply { load(null) }
        return keyStore.getKey(NAME, null) as SecretKey? ?: create()
    }

    private fun create(): SecretKey {
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val rules = KeyGenParameterSpec.Builder(NAME, purposes)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEY_STORE).apply { init(rules) }.generateKey()
    }
}
