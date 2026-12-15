package chat.estuary.desktop

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.nucleusframework.notification.common.NotificationHandle
import dev.nucleusframework.notification.common.NotificationManager
import dev.nucleusframework.notification.common.NotificationResult
import dev.nucleusframework.notification.common.notification
import java.io.File
import javax.imageio.ImageIO

/**
 * The system's own notifications, through Nucleus: toasts in Windows' notification centre, the
 * desktop's notifications on Linux (Freedesktop, over D-Bus), User Notifications on macOS.
 *
 * Windows shows toasts only from an app with an identity: the MSIX's package, or for the installed
 * app (MSI, EXE) a Start menu shortcut carrying the app's id (its AUMID). Nucleus puts that id on
 * the installer's own shortcut, Estuary › Estuary, making it if it's missing. A run from Gradle
 * finds that shortcut only once an installed Estuary has run; until then, and wherever the system
 * has no notifications, [show] shows nothing and says so.
 */
internal object SystemNotifications {
    private const val APP_ID = "chat.estuary.desktop"

    /** How Estuary was installed, as Nucleus names it; `null` for a run from Gradle. */
    private val installedAs: String? by lazy {
        when {
            WindowsPackage.family != null -> "appx"
            DesktopPaths.launcher == null -> null
            DesktopPaths.isWindows -> "msi"
            DesktopPaths.isMac -> "dmg"
            System.getenv("APPIMAGE") != null -> "appimage"
            else -> "deb"
        }
    }

    /**
     * Before anything else of Nucleus loads (it reads these once), and before a window opens:
     * Windows groups the app's windows under the id it's given here.
     */
    fun prepare() {
        System.setProperty("nucleus.app.id", APP_ID)
        System.setProperty("nucleus.app.aumid", APP_ID)
        // Windows: where the shortcut is (Start menu › Programs › Estuary › Estuary.lnk).
        System.setProperty("nucleus.app.name", if (DesktopPaths.isWindows) "Estuary\\Estuary" else "Estuary")
        installedAs?.let { System.setProperty("nucleus.executable.type", it) }
        // Installers before 0.7.1 made no Start menu entry: its folder, for the shortcut to go in.
        if (DesktopPaths.isWindows && installedAs == "msi") {
            System.getenv("APPDATA")?.let { File(it, "Microsoft\\Windows\\Start Menu\\Programs\\Estuary").mkdirs() }
        }
        runCatching { NotificationManager.initialize() }
            .onFailure { System.err.println("System notifications unavailable: $it") }
    }

    /**
     * Shows [title] over [text]; [onClick] runs (on the AWT thread) when it's clicked. Its handle
     * takes it away again; `null` when it wasn't shown.
     */
    fun show(title: String, text: String, onClick: () -> Unit): NotificationHandle? {
        val result = runCatching {
            if (!NotificationManager.isAvailable()) return null
            notification(title = title, message = text, smallIcon = linuxIcon, onActivated = onClick) {
                linux { category = "im.received" }
            }.send()
        }.getOrElse { NotificationResult.Failure(it.toString()) }
        return when (result) {
            is NotificationResult.Success -> result.handle
            is NotificationResult.Failure -> {
                System.err.println("Notification not shown: ${result.reason}")
                null
            }
        }
    }

    /**
     * Linux: the app's icon, as a file (Freedesktop notifications take a path or an icon name, and
     * Estuary's isn't in the icon theme). Windows and macOS show the app's own.
     */
    private val linuxIcon: String? by lazy {
        if (!DesktopPaths.isLinux) return@lazy null
        runCatching {
            val file = DesktopPaths.cacheDir.resolve("notification-icon.png")
            if (!file.isFile) {
                file.parentFile.mkdirs()
                val image = estuaryIcon().toAwtImage(Density(1f), LayoutDirection.Ltr, Size(128f, 128f))
                ImageIO.write(image as java.awt.image.RenderedImage, "png", file)
            }
            file.toURI().toString()
        }.getOrNull()
    }
}
