package chat.estuary.platform

import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** One file of a ZIP archive: [name] in it, with the file at [path] or [bytes] as its content. */
class ZipItem(val name: String, val path: String? = null, val bytes: ByteArray? = null)

/** Writes [items] as a ZIP archive to the file at [path]. */
suspend fun writeZip(path: String, items: List<ZipItem>) = withContext(ioDispatcher) {
    ZipOutputStream(File(path).outputStream().buffered()).use { zip ->
        for (item in items) {
            zip.putNextEntry(ZipEntry(item.name))
            when {
                item.path != null -> File(item.path).inputStream().use { it.copyTo(zip) }
                item.bytes != null -> zip.write(item.bytes)
            }
            zip.closeEntry()
        }
    }
}

/** Whether there's a file at [path]. */
fun isFile(path: String): Boolean = File(path).isFile

/** The usual file extension for [mimeType] ("jpg" for image/jpeg), if known. */
expect fun extensionForMimeType(mimeType: String): String?

/** Writes [text] (UTF-8) to the file at [path]. */
suspend fun writeText(path: String, text: String) = withContext(ioDispatcher) { File(path).writeText(text) }

/** The paths of the files directly in the folder at [dir] (none if it isn't there). */
fun listFiles(dir: String): List<String> = File(dir).listFiles().orEmpty().map { it.path }

/** Renames the file at [from] to [to] (same folder or disk); `false` if it couldn't. */
fun moveFile(from: String, to: String): Boolean = File(from).renameTo(File(to))

/** The size in bytes of the file at [path], or of everything under it if it's a folder. */
fun diskUsage(path: String): Long = File(path).walkTopDown().filter { it.isFile }.sumOf { it.length() }

/** Deletes the folder at [path] and everything in it. */
fun deleteTree(path: String) {
    File(path).deleteRecursively()
}

/** The text (UTF-8) of the file at [path]. */
suspend fun readText(path: String): String = withContext(ioDispatcher) { File(path).readText() }

/**
 * Extracts the files of the ZIP archive at [zip] whose plain names (folders dropped) [accept]
 * allows into [dir], by plain name, so nothing lands outside [dir]. Returns the names written.
 */
suspend fun unzipFlat(zip: String, dir: String, accept: (String) -> Boolean): List<String> = withContext(ioDispatcher) {
    val written = ArrayList<String>()
    ZipInputStream(File(zip).inputStream().buffered()).use { input ->
        while (true) {
            val entry = input.nextEntry ?: break
            if (entry.isDirectory) continue
            val name = entry.name.substringAfterLast('/').substringAfterLast('\\')
            if (name.isBlank() || name.startsWith(".") || !accept(name)) continue
            File(dir, name).outputStream().use { input.copyTo(it) }
            written += name
        }
    }
    written
}

/** Moves the folder at [from] to [to] (replacing it), copying if it can't simply be renamed. */
suspend fun moveTree(from: String, to: String) = withContext(ioDispatcher) {
    val target = File(to)
    target.deleteRecursively()
    target.parentFile?.mkdirs()
    if (!File(from).renameTo(target)) File(from).copyRecursively(target, overwrite = true)
    Unit
}
