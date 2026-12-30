@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.notetalker.app.ui.common

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.notetalker.app.data.local.TagEntity
import com.notetalker.app.ui.theme.MutedText
import com.notetalker.app.ui.theme.NoteColorNames
import com.notetalker.app.ui.theme.NoteColorValues
import com.notetalker.app.ui.theme.OnSurfaceText
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/** Returns a function that asks for the notification permission (API 33+) before a reminder is set. */
@Composable
fun rememberNotificationPermissionRequester(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

fun formatReminder(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

@Composable
fun ColorPickerDialog(selected: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Colour") },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                NoteColorValues.forEachIndexed { i, c ->
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(
                                width = if (i == selected) 3.dp else 1.dp,
                                color = if (i == selected) Color(0xFF8AB4F8) else Color(0xFF5F6368),
                                shape = CircleShape,
                            )
                            .clickable { onPick(i) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (i == selected) Icon(Icons.Filled.Check, NoteColorNames[i], tint = OnSurfaceText)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDialog(initial: Long?, onSet: (Long?) -> Unit, onDismiss: () -> Unit) {
    var stage by remember { mutableStateOf(0) }
    val start = remember { Calendar.getInstance().apply { timeInMillis = initial ?: (System.currentTimeMillis() + 3_600_000L) } }
    val dateState = rememberDatePickerState(
        initialSelectedDateMillis = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(start.get(Calendar.YEAR), start.get(Calendar.MONTH), start.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis,
    )
    val timeState = rememberTimePickerState(start.get(Calendar.HOUR_OF_DAY), start.get(Calendar.MINUTE), false)
    var error by remember { mutableStateOf<String?>(null) }

    if (stage == 0) {
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = { stage = 1 }) { Text("Next") } },
            dismissButton = {
                Row {
                    if (initial != null) TextButton(onClick = { onSet(null) }) { Text("Remove") }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            },
        ) { DatePicker(dateState) }
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Pick a time") },
            text = {
                Column {
                    TimePicker(timeState)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
                        .apply { timeInMillis = dateState.selectedDateMillis ?: System.currentTimeMillis() }
                    val at = Calendar.getInstance().apply {
                        clear()
                        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH),
                            timeState.hour, timeState.minute, 0)
                    }.timeInMillis
                    if (at <= System.currentTimeMillis()) error = "Choose a time in the future" else onSet(at)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { stage = 0 }) { Text("Back") } },
        )
    }
}

@Composable
fun TagPickerDialog(
    tags: List<TagEntity>,
    assignedIds: Set<Long>,
    onToggle: (TagEntity, Boolean) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Labels") },
        text = {
            Column {
                NameField(newName, { newName = it }, "Create new label") {
                    if (newName.isNotBlank()) { onCreate(newName); newName = "" }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.height(240.dp)) {
                    items(tags, key = { it.id }) { tag ->
                        val on = tag.id in assignedIds
                        Row(
                            Modifier.fillMaxWidth().clickable { onToggle(tag, !on) }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = on, onCheckedChange = { onToggle(tag, it) })
                            Text(tag.name, color = OnSurfaceText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
fun EditTagsDialog(
    tags: List<TagEntity>,
    onCreate: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Edit labels") },
        text = {
            Column {
                NameField(newName, { newName = it }, "Create new label") {
                    if (newName.isNotBlank()) { onCreate(newName); newName = "" }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.height(260.dp)) {
                    items(tags, key = { it.id }) { tag ->
                        var name by remember(tag.id, tag.name) { mutableStateOf(tag.name) }
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Label, null, tint = MutedText)
                            Spacer(Modifier.width(12.dp))
                            Box(Modifier.weight(1f)) {
                                NameField(name, { name = it }, "Label", onDone = { onRename(tag.id, name) })
                            }
                            IconButton(onClick = { onDelete(tag.id) }) {
                                Icon(Icons.Filled.Delete, "Delete label", tint = MutedText)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun NameField(value: String, onChange: (String) -> Unit, hint: String, onDone: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(BorderStroke(1.dp, Color(0xFF5F6368)), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (value.isEmpty()) Text(hint, color = MutedText, fontSize = 15.sp)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = OnSurfaceText, fontSize = 15.sp),
            cursorBrush = SolidColor(OnSurfaceText),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone() }),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun TtsSettingsDialog(
    rate: Float,
    pitch: Float,
    onRate: (Float) -> Unit,
    onPitch: (Float) -> Unit,
    onTest: () -> Unit,
    onDismiss: () -> Unit,
    extra: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {},
) {
    var r by remember(rate) { mutableStateOf(rate) }
    var p by remember(pitch) { mutableStateOf(pitch) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Read-aloud voice") },
        text = {
            // Scrollable: the sync section can expand and the dialog must still fit small screens.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Speed  %.1fx".format(r), color = OnSurfaceText, fontWeight = FontWeight.Medium)
                Slider(value = r, onValueChange = { r = it }, onValueChangeFinished = { onRate(r) }, valueRange = 0.5f..2.5f)
                Text("Pitch  %.1f".format(p), color = OnSurfaceText, fontWeight = FontWeight.Medium)
                Slider(value = p, onValueChange = { p = it }, onValueChangeFinished = { onPitch(p) }, valueRange = 0.5f..2f)
                TextButton(onClick = onTest) { Text("Test voice") }
                extra()
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text = remember {
        runCatching {
            context.assets.open("THIRD_PARTY_NOTICES.txt").bufferedReader().use { it.readText() }
        }.getOrDefault("Licence information is unavailable.")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Open-source licences") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(text, color = OnSurfaceText, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(title) },
        text = { Text(message, color = OnSurfaceText) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
