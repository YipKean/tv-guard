package app.tvguard.threatdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

class ThreatDatabaseVerifierTest {
    private val verifier = ThreatDatabaseVerifier(TestList.keys.public)
    private val signedFile = TestList.signed(TestList.json(version = 2))
    private val signatureLength = signedFile.indexOf('\n'.code.toByte())

    @Test
    fun `opens a list signed with our key`() {
        assertEquals(2, verifier.open(signedFile).version)
    }

    @Test
    fun `refuses a list signed with another key`() {
        assertRefused(TestList.signed(TestList.json(version = 2), TestList.newKeys()))
    }

    @Test
    fun `refuses a file with any byte of the list changed, or cut anywhere`() {
        for (position in signatureLength until signedFile.size) assertRefused(signedFile.withChangeAt(position))
        for (length in signedFile.indices) assertRefused(signedFile.copyOf(length))
    }

    // Changes the decoded bytes: the last Base64 letter has unused bits, so two spellings can mean one signature.
    @Test
    fun `refuses any change to the signature`() {
        val signature = Base64.getDecoder().decode(signedFile.copyOf(signatureLength))
        val list = signedFile.copyOfRange(signatureLength, signedFile.size)

        for (position in signature.indices) {
            assertRefused(Base64.getEncoder().encode(signature.withChangeAt(position)) + list)
        }
    }

    @Test
    fun `refuses files that are not a signed list`() {
        listOf("", "\n", "<html>404</html>", "<html>\n404</html>", TestList.json(version = 2), "AAAA\n{}")
            .forEach { assertRefused(it.toByteArray()) }
    }

    @Test
    fun `refuses a signed file with an unknown format`() {
        assertRefused(TestList.signed("""{"schemaVersion": 2}"""))
    }

    /** The file in threat-db/ is what boxes download. If this fails, run scripts/sign-threat-db.sh. */
    @Test
    fun `the published file is signed with the key in the app and matches the bundled list`() {
        val realVerifier =
            ThreatDatabaseVerifier(
                ThreatDatabaseVerifier.readPublicKey(File("src/main/assets/threat-db-key.pub").readText()),
            )
        val published = realVerifier.open(File("../threat-db/threat-db.signed").readBytes())

        assertEquals(ThreatDatabaseParser.parse(File("src/main/assets/threat-db.json").readText()), published)
        assertTrue(File("../threat-db/threat-db.signed").length() < ThreatDatabaseDownloader.MAX_SIZE_IN_BYTES)
    }

    private fun ByteArray.withChangeAt(position: Int) = clone().also { it[position] = (it[position] + 1).toByte() }

    private fun assertRefused(file: ByteArray) {
        assertThrows(InvalidThreatDatabaseException::class.java) { verifier.open(file) }
    }
}
