package chat.estuary.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import chat.estuary.resources.Res
import chat.estuary.resources.shortcuts_edit_last
import chat.estuary.resources.shortcuts_escape
import chat.estuary.resources.shortcuts_list
import chat.estuary.resources.shortcuts_new_chat
import chat.estuary.resources.shortcuts_next_chat
import chat.estuary.resources.shortcuts_next_unread
import chat.estuary.resources.shortcuts_paste
import chat.estuary.resources.shortcuts_results
import chat.estuary.resources.shortcuts_row_options
import chat.estuary.resources.shortcuts_search
import chat.estuary.resources.shortcuts_search_chat
import chat.estuary.resources.shortcuts_send
import chat.estuary.resources.shortcuts_settings
import chat.estuary.resources.shortcuts_tabs
import chat.estuary.resources.shortcuts_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The keys and what they do, in the order the sheet lists them (see [Shortcut], [shortcutFor]). */
private val shortcuts: List<Pair<String, StringResource>> = listOf(
    "Ctrl+K" to Res.string.shortcuts_search,
    "Ctrl+F" to Res.string.shortcuts_search_chat,
    "Ctrl+N" to Res.string.shortcuts_new_chat,
    "Ctrl+," to Res.string.shortcuts_settings,
    "Ctrl+1 · 2 · 3" to Res.string.shortcuts_tabs,
    "Alt+↑ · Alt+↓" to Res.string.shortcuts_next_chat,
    "Alt+Shift+↑ · ↓" to Res.string.shortcuts_next_unread,
    "↑ · ↓ · Enter" to Res.string.shortcuts_results,
    "Enter" to Res.string.shortcuts_send,
    "↑" to Res.string.shortcuts_edit_last,
    "Esc" to Res.string.shortcuts_escape,
    "Ctrl+V" to Res.string.shortcuts_paste,
    "Shift+F10" to Res.string.shortcuts_row_options,
    "Ctrl+/ · F1" to Res.string.shortcuts_list,
)

/** The keyboard shortcuts (the desktop's), listed: Ctrl+/ or F1. */
@Composable
fun ShortcutsSheet(onDismiss: () -> Unit) {
    AppPopup(onDismissRequest = onDismiss, scrollable = true) {
        Text(
            stringResource(Res.string.shortcuts_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp),
        )
        shortcuts.forEach { (keys, what) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.widthIn(min = 132.dp),
                ) {
                    Text(
                        keys,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                Text(stringResource(what), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
