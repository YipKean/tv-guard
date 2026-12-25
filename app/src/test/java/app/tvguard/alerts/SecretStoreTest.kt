package app.tvguard.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class SecretStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val key = newKey()
    private val errors = mutableListOf<Exception>()
    private val file by lazy { folder.root.resolve("webhook.json") }

    @Test
    fun `a new store reads what an earlier one saved`() {
        assertNull(store().read())
        store().save(SECRET)

        assertEquals(SECRET, store().read())
        assertEquals(emptyList<Exception>(), errors)
    }

    @Test
    fun `the file is encrypted, and different every time`() {
        store().save(SECRET)
        val first = file.readText()
        store().save(SECRET)

        assertFalse("made-up-token" in first)
        assertNotEquals(first, file.readText())
    }

    @Test
    fun `a lost key is recorded and counts as nothing saved`() {
        store().save(SECRET)

        assertNull(store(newKey()).read())
        assertEquals(1, errors.size)
        assertFalse("made-up-token" in errors.single().stackTraceToString())
    }

    @Test
    fun `clear removes the file, and can be repeated`() {
        store().save(SECRET)
        store().clear()
        store().clear()

        assertNull(store().read())
        assertTrue(folder.root.list().orEmpty().isEmpty())
    }

    private fun store(usedKey: SecretKey = key) = SecretStore(file, { usedKey }, errors::add)

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").generateKey()

    private companion object {
        const val SECRET = "https://discord.com/api/webhooks/1/made-up-token"
    }
}
