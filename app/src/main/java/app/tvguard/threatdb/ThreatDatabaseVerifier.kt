package app.tvguard.threatdb

import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.SignatureException
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Opens a file made by scripts/sign-threat-db.sh: a signature on the first line, then the exact signed list. */
class ThreatDatabaseVerifier(private val publicKey: PublicKey) {
    /** Nothing in the list is read before its signature is accepted. */
    fun open(signedFile: ByteArray): ThreatDatabase {
        val lineEnd = signedFile.indexOf('\n'.code.toByte())
        if (lineEnd < 0) throw InvalidThreatDatabaseException("The downloaded file has no signature line")
        val signature = signedFile.copyOfRange(0, lineEnd)
        val list = signedFile.copyOfRange(lineEnd + 1, signedFile.size)
        if (!isSigned(list, signature)) {
            throw InvalidThreatDatabaseException("The downloaded file is not signed with TV Guard's key")
        }
        return ThreatDatabaseParser.parse(list.decodeToString())
    }

    private fun isSigned(list: ByteArray, signature: ByteArray): Boolean = try {
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(publicKey)
            update(list)
            verify(Base64.getDecoder().decode(signature))
        }
    } catch (e: IllegalArgumentException) {
        throw InvalidThreatDatabaseException("The signature is not valid Base64", e)
    } catch (e: SignatureException) {
        throw InvalidThreatDatabaseException("The signature is damaged", e)
    }

    companion object {
        fun readPublicKey(pem: String): PublicKey {
            val encodedKey = pem.lines().filterNot { it.startsWith("-----") }.joinToString("")
            return KeyFactory.getInstance(
                "EC",
            ).generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(encodedKey)))
        }
    }
}
