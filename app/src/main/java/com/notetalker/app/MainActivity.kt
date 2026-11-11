package com.notetalker.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import com.notetalker.app.reminders.ReminderScheduler
import com.notetalker.app.sync.SyncManager
import com.notetalker.app.ui.NoteTalkerNavHost
import com.notetalker.app.ui.theme.NoteTalkerTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var syncManager: SyncManager

    private var pendingNoteId by mutableStateOf(-1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        pendingNoteId = readNoteId(intent)
        setContent {
            NoteTalkerTheme {
                NoteTalkerNavHost(
                    openNoteId = pendingNoteId,
                    onOpenNoteHandled = { pendingNoteId = -1L },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncManager.requestSync()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingNoteId = readNoteId(intent)
    }

    private fun readNoteId(intent: Intent?): Long =
        intent?.getLongExtra(ReminderScheduler.EXTRA_NOTE_ID, -1L) ?: -1L
}
