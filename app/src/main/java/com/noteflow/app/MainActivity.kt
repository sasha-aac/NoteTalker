package com.noteflow.app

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
import com.noteflow.app.reminders.ReminderScheduler
import com.noteflow.app.ui.NoteFlowNavHost
import com.noteflow.app.ui.theme.NoteFlowTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var pendingNoteId by mutableStateOf(-1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        pendingNoteId = readNoteId(intent)
        setContent {
            NoteFlowTheme {
                NoteFlowNavHost(
                    openNoteId = pendingNoteId,
                    onOpenNoteHandled = { pendingNoteId = -1L },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingNoteId = readNoteId(intent)
    }

    private fun readNoteId(intent: Intent?): Long =
        intent?.getLongExtra(ReminderScheduler.EXTRA_NOTE_ID, -1L) ?: -1L
}
