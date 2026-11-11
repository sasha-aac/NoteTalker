package com.notetalker.app.ui.sync

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.notetalker.app.sync.SyncStatus
import com.notetalker.app.ui.theme.OnSurfaceText

/**
 * "Local Server Sync" toggle. The only extra control is how to pair (scan) or stop (unpair); the server
 * address and key arrive inside the desktop's QR code, so there are no text fields.
 */
@Composable
fun ColumnScope.SyncSettingsSection(
    enabled: Boolean,
    status: SyncStatus,
    paired: Boolean,
    onToggle: (Boolean) -> Unit,
    onScan: () -> Unit,
    onSyncNow: () -> Unit,
    onUnpair: () -> Unit,
) {
    Spacer(Modifier.height(12.dp))
    Row(
        Modifier.fillMaxWidth().clickable { onToggle(!enabled) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Local Server Sync", color = OnSurfaceText, fontWeight = FontWeight.Medium)
            Text("Sync notes with your own desktop. Off by default.", color = OnSurfaceText.copy(alpha = 0.7f), fontSize = 12.sp)
        }
        Switch(checked = enabled, onCheckedChange = onToggle)
    }
    AnimatedVisibility(
        visible = enabled,
        enter = expandVertically(),
        exit = shrinkVertically(),
    ) {
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(statusText(status, paired), color = OnSurfaceText.copy(alpha = 0.85f), fontSize = 13.sp)
            if (!paired) {
                Button(onClick = onScan) { Text("Scan QR code") }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onSyncNow) { Text("Sync now") }
                    TextButton(onClick = onUnpair) { Text("Unpair") }
                }
            }
        }
    }
}

private fun statusText(status: SyncStatus, paired: Boolean): String = when {
    !paired -> "Not paired. In the Firefox extension choose \"Pair phone\", then scan the code."
    status is SyncStatus.Syncing -> "Syncing..."
    status is SyncStatus.Synced ->
        "Last synced " + DateUtils.getRelativeTimeSpanString(status.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    status is SyncStatus.Error -> status.message
    else -> "Paired"
}
