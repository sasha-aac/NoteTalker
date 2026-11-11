package com.notetalker.app.reminders

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.notetalker.app.MainActivity
import com.notetalker.app.NoteTalkerApp
import com.notetalker.app.R
import com.notetalker.app.data.NoteRepository
import com.notetalker.app.data.local.BlockType
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {

    @Inject lateinit var repository: NoteRepository

    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getLongExtra(ReminderScheduler.EXTRA_NOTE_ID, -1L)
        if (noteId < 0) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val details = repository.get(noteId) ?: return@launch
                val title = details.note.title.ifBlank { "Note" }
                val body = details.blocks
                    .filter { it.type != BlockType.IMAGE && it.text.isNotBlank() }
                    .joinToString("\n") { it.text }
                    .take(240)

                val open = Intent(context, MainActivity::class.java)
                    .putExtra(ReminderScheduler.EXTRA_NOTE_ID, noteId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                val contentIntent = PendingIntent.getActivity(
                    context, noteId.toInt(), open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val notification = NotificationCompat.Builder(context, NoteTalkerApp.REMINDER_CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(body.lineSequence().firstOrNull().orEmpty())
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .build()

                val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                if (allowed) {
                    context.getSystemService(NotificationManager::class.java).notify(noteId.toInt(), notification)
                }
                repository.clearReminder(noteId)
            } finally {
                pending.finish()
            }
        }
    }
}
