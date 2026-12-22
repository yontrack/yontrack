package net.nemerosa.ontrack.service.security

import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

object SecurityUtils {

    /**
     * Converts a string into 128-bit AES key.
     */
    fun toAes128Key(s: String): SecretKey {
        try {
            // turn secretKey into 256 bit hash
            val digest = MessageDigest.getInstance("SHA-256")
            digest.reset()
            digest.update(s.toByteArray(Charsets.UTF_8))

            // Due to the stupid US export restriction JDK only ships 128bit version.
            return SecretKeySpec(digest.digest(), 0, 128 / 8, "AES")
        } catch (e: NoSuchAlgorithmException) {
            throw Error(e)
        }
    }
}
