package app.tvguard.threatdb

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/** Made-up malware lists, signed with a key that exists only while the tests run. */
object TestList {
    val keys: KeyPair = newKeys()

    fun newKeys(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    fun json(version: Int, vararg packageNames: String = arrayOf("com.example.fake")): String {
        val entries = packageNames.joinToString {
            """{"id": "$it", "type": "package_name", "value": "$it", "families": ["Made up"],
                "confidence": "high", "sourceIds": ["test"]}"""
        }
        return """{"schemaVersion": 1, "databaseVersion": $version,
            "sources": [{"id": "test", "name": "Test", "url": "https://example.com/"}], "entries": [$entries]}"""
    }

    fun signed(json: String, signingKeys: KeyPair = keys): ByteArray {
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(signingKeys.private)
            update(json.toByteArray())
            sign()
        }
        return Base64.getEncoder().encode(signature) + "\n$json".toByteArray()
    }
}
