package chat.estuary.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** SHA-256 of [bytes]. */
fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

/** [bytes] as lower-case hex. */
fun hex(bytes: ByteArray): String = bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

/** [count] bytes from the system's cryptographically secure random source. */
fun secureRandomBytes(count: Int): ByteArray = ByteArray(count).also { random.nextBytes(it) }

private val random by lazy { SecureRandom() }

/**
 * PBKDF2-HMAC-SHA256 of [password] with [salt]: [length] bytes after [iterations] rounds (slow on
 * purpose; runs off the main thread).
 */
suspend fun pbkdf2Sha256(password: String, salt: ByteArray, iterations: Int, length: Int): ByteArray =
    withContext(Dispatchers.Default) {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, length * 8)
        try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

/** Whether [a] and [b] are equal, taking as long whatever they hold (for secrets). */
fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
    if (a.size != b.size) return false
    var diff = 0
    for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
    return diff == 0
}
