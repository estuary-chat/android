package chat.estuary.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import chat.estuary.prefs.AppPrefs
import chat.estuary.prefs.AppPrefsStore
import chat.estuary.resources.Res
import chat.estuary.resources.settings_background
import chat.estuary.resources.settings_start_at_login
import chat.estuary.resources.settings_start_at_login_summary
import chat.estuary.resources.settings_start_at_login_windows
import chat.estuary.prefs.TaskbarBadge
import chat.estuary.resources.prefs_taskbar_badge
import chat.estuary.resources.prefs_taskbar_badge_chats
import chat.estuary.resources.prefs_taskbar_badge_dot
import chat.estuary.resources.prefs_taskbar_badge_messages
import chat.estuary.resources.prefs_taskbar_badge_off
import chat.estuary.ui.settings.ChoiceRow
import chat.estuary.ui.settings.PasscodeLockRows
import chat.estuary.ui.settings.PlatformSettings
import chat.estuary.ui.settings.SectionTitle
import chat.estuary.ui.settings.SettingsCard
import chat.estuary.ui.settings.SwitchRow
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/**
 * The desktop's settings rows: starting with the computer, and the app lock with a passcode of
 * Estuary's own. Nothing to ask for at start-up: the app keeps running in the tray.
 */
internal class DesktopPlatformSettings(private val app: DesktopApp) : PlatformSettings {

    /**
     * Starting with the computer (the installed app only). From the MSIX, Windows holds the switch
     * (its Startup settings open instead), so it's read again every few seconds while shown.
     */
    @Composable
    override fun BackgroundSection() {
        if (!StartAtLogin.available) return
        var on by remember { mutableStateOf(StartAtLogin.isOn()) }
        if (StartAtLogin.byWindows) {
            LaunchedEffect(Unit) {
                while (true) {
                    delay(2000)
                    on = StartAtLogin.isOn()
                }
            }
        }
        SectionTitle(stringResource(Res.string.settings_background))
        SettingsCard {
            SwitchRow(
                title = stringResource(Res.string.settings_start_at_login),
                summary = stringResource(
                    if (StartAtLogin.byWindows) Res.string.settings_start_at_login_windows else Res.string.settings_start_at_login_summary,
                ),
                checked = on,
                onChange = { wanted -> if (StartAtLogin.set(wanted)) on = wanted },
            )
        }
    }

    @Composable
    override fun AppLockRows(prefs: AppPrefs, store: AppPrefsStore) = PasscodeLockRows(app.appLock, prefs, store)

    /** The unread count on the taskbar (Dock) icon: TaskbarBadge.kt. */
    @Composable
    override fun BadgeRow(prefs: AppPrefs, store: AppPrefsStore) {
        if (!java.awt.Taskbar.isTaskbarSupported()) return
        val label: @Composable (TaskbarBadge) -> String = {
            stringResource(
                when (it) {
                    TaskbarBadge.UnreadChats -> Res.string.prefs_taskbar_badge_chats
                    TaskbarBadge.UnreadMessages -> Res.string.prefs_taskbar_badge_messages
                    TaskbarBadge.Dot -> Res.string.prefs_taskbar_badge_dot
                    TaskbarBadge.Off -> Res.string.prefs_taskbar_badge_off
                },
            )
        }
        ChoiceRow(
            title = stringResource(Res.string.prefs_taskbar_badge),
            summary = label(prefs.taskbarBadge),
            options = TaskbarBadge.entries,
            selected = prefs.taskbarBadge,
            label = label,
            onSelect = { choice -> store.update { it.copy(taskbarBadge = choice) } },
        )
    }
}
