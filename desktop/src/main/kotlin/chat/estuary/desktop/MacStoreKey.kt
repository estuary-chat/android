package chat.estuary.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.security.SecureRandom
import java.util.Base64

/**
 * The store key on macOS: a generic password in the user's login Keychain, which keeps it
 * encrypted with the user's login. The item belongs to the app that made it: another app (and,
 * while Estuary isn't signed, a new build of Estuary) gets the system's "allow access" prompt.
 *
 * A key is made only on the first run. Once it's in the Keychain (`store-key.keychain` says so),
 * a Keychain that's locked or an item that's gone is an error, never a reason to make a new key,
 * which would leave the stored data unreadable.
 */
internal object MacStoreKey {
    private const val KEY_BYTES = 32
    private const val SERVICE = "Estuary store key"

    fun getOrCreate(dir: File): ByteArray {
        val marker = dir.resolve("store-key.keychain")
        // One item per data folder, as on Linux.
        val account = dir.absolutePath
        if (marker.isFile) {
            return when (val found = Keychain.find(SERVICE, account)) {
                is Keychain.Found -> decode(found.secret)
                Keychain.Missing -> error("The store key is no longer in the Keychain; the stored data can't be read")
                is Keychain.Failed -> error("The Keychain with the store key can't be read (${found.reason}); unlock it and start Estuary again")
            }
        }
        val key = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
        store(dir, key)
        return key
    }

    /** Puts [key] in place of the current one (a restored backup's). */
    fun replace(dir: File, key: ByteArray) = store(dir, key)

    private fun store(dir: File, key: ByteArray) {
        dir.mkdirs()
        Keychain.store(SERVICE, dir.absolutePath, encode(key))?.let { reason ->
            error("Can't keep the store key in the Keychain ($reason)")
        }
        dir.resolve("store-key.keychain").writeText("The store key is in the macOS Keychain.\n")
    }

    private fun encode(key: ByteArray) = Base64.getEncoder().encodeToString(key)

    private fun decode(text: String) = Base64.getDecoder().decode(text.trim()).also {
        check(it.size == KEY_BYTES) { "The store key is damaged" }
    }
}

/**
 * The Security framework's generic-password calls: the older SecKeychain ones, which take plain
 * strings (SecItem's take CoreFoundation dictionaries) and still work on current macOS.
 */
private object Keychain {
    sealed interface Lookup
    class Found(val secret: String) : Lookup
    data object Missing : Lookup
    class Failed(val reason: String) : Lookup

    /** errSecItemNotFound */
    private const val NOT_FOUND = -25300

    @Suppress("FunctionName")
    private interface Security : Library {
        fun SecKeychainAddGenericPassword(
            keychain: Pointer?,
            serviceNameLength: Int, serviceName: ByteArray,
            accountNameLength: Int, accountName: ByteArray,
            passwordLength: Int, passwordData: ByteArray,
            itemRef: Pointer?,
        ): Int

        fun SecKeychainFindGenericPassword(
            keychainOrArray: Pointer?,
            serviceNameLength: Int, serviceName: ByteArray,
            accountNameLength: Int, accountName: ByteArray,
            passwordLength: IntByReference?, passwordData: PointerByReference?,
            itemRef: PointerByReference?,
        ): Int

        fun SecKeychainItemModifyAttributesAndData(itemRef: Pointer, attrList: Pointer?, length: Int, data: ByteArray): Int

        fun SecKeychainItemFreeContent(attrList: Pointer?, data: Pointer?): Int
    }

    @Suppress("FunctionName")
    private interface CoreFoundation : Library {
        fun CFRelease(ref: Pointer)
    }

    private val security by lazy { Native.load("Security", Security::class.java) }
    private val coreFoundation by lazy { Native.load("CoreFoundation", CoreFoundation::class.java) }

    fun find(service: String, account: String): Lookup {
        val s = service.toByteArray()
        val a = account.toByteArray()
        val length = IntByReference()
        val data = PointerByReference()
        val status = security.SecKeychainFindGenericPassword(null, s.size, s, a.size, a, length, data, null)
        return when (status) {
            0 -> try {
                Found(String(data.value.getByteArray(0, length.value)))
            } finally {
                security.SecKeychainItemFreeContent(null, data.value)
            }
            NOT_FOUND -> Missing
            else -> Failed("OSStatus $status")
        }
    }

    /** Adds the password, or changes the one there; `null` once it's stored, else why not. */
    fun store(service: String, account: String, secret: String): String? {
        val s = service.toByteArray()
        val a = account.toByteArray()
        val p = secret.toByteArray()
        val item = PointerByReference()
        return when (val found = security.SecKeychainFindGenericPassword(null, s.size, s, a.size, a, null, null, item)) {
            0 -> try {
                security.SecKeychainItemModifyAttributesAndData(item.value, null, p.size, p)
                    .takeIf { it != 0 }?.let { "OSStatus $it" }
            } finally {
                coreFoundation.CFRelease(item.value)
            }
            NOT_FOUND -> security.SecKeychainAddGenericPassword(null, s.size, s, a.size, a, p.size, p, null)
                .takeIf { it != 0 }?.let { "OSStatus $it" }
            else -> "OSStatus $found"
        }
    }
}
