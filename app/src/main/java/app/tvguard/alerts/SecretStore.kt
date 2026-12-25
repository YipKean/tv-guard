package app.tvguard.alerts

import app.tvguard.scan.readStored
import app.tvguard.scan.writeStored
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps one webhook URL or bot token in a file, encrypted. */
class SecretStore(
    private val file: File,
    private val loadKey: () -> SecretKey,
    private val recordError: (Exception) -> Unit,
) {
    fun save(secret: String) {
        // The cipher picks a new random start value each time. Android's key store accepts no other way.
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, loadKey()) }
        val encrypted = cipher.iv + cipher.doFinal(secret.toByteArray())
        val content = JSONObject().put(ENCRYPTED_KEY, Base64.getEncoder().encodeToString(encrypted))
        writeStored(file, FORMAT_VERSION, content)
    }

    /** Null if nothing is saved, or if it can no longer be decrypted. The second case is recorded. */
    fun read(): String? = readStored(file, FORMAT_VERSION, recordError) {
        decrypt(Base64.getDecoder().decode(it.getString(ENCRYPTED_KEY)))
    }

    fun clear() {
        Files.deleteIfExists(file.toPath())
    }

    private fun decrypt(encrypted: ByteArray): String {
        val startValue = GCMParameterSpec(TAG_SIZE_IN_BITS, encrypted, 0, START_VALUE_SIZE)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, loadKey(), startValue) }
        return String(cipher.doFinal(encrypted, START_VALUE_SIZE, encrypted.size - START_VALUE_SIZE))
    }

    private companion object {
        const val FORMAT_VERSION = 1
        const val ENCRYPTED_KEY = "encrypted"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val START_VALUE_SIZE = 12
        const val TAG_SIZE_IN_BITS = 128
    }
}
