package com.notetalker.app.ui.editor

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AddAlert
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.notetalker.app.data.local.BlockType
import com.notetalker.app.tts.PlaybackStatus
import com.notetalker.app.ui.common.ColorPickerDialog
import com.notetalker.app.ui.common.ConfirmDialog
import com.notetalker.app.ui.common.ReminderDialog
import com.notetalker.app.ui.common.TagPickerDialog
import com.notetalker.app.ui.common.rememberNotificationPermissionRequester
import com.notetalker.app.ui.theme.OnSurfaceText
import com.notetalker.app.ui.theme.noteColor

private enum class EDialog { None, Color, Reminder, Tags, Delete }

@Composable
fun EditorScreen(onBack: () -> Unit, vm: EditorViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val playback by vm.playback.collectAsState()
    val allTags by vm.allTags.collectAsState()
    val requestNotifications = rememberNotificationPermissionRequester()

    var editing by rememberSaveable { mutableStateOf(vm.isNew) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var dialog by remember { mutableStateOf(EDialog.None) }
    var caretKey by remember { mutableStateOf<Long?>(null) }
    var caretOffset by remember { mutableStateOf(0) }

    val toolbar = remember { SpeakTextToolbar(context) { vm.speakSelection(it) } }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.addImage(uri, caretKey, caretOffset)
    }

    fun leave() {
        vm.leave()
        onBack()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) vm.flush() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler { leave() }
    BackHandler(enabled = playback.status != PlaybackStatus.IDLE) { vm.stopPlayback() }
    BackHandler(enabled = zoom != 1f) { zoom = 1f }

    LaunchedEffect(editing) {
        if (!editing) {
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }

    if (!vm.loaded) {
        Box(Modifier.fillMaxSize().background(noteColor(0)))
        return
    }

    val c = vm.content
    val meta = vm.meta
    val env = EditorEnv(
        vm = vm,
        editing = editing,
        zoom = zoom,
        enterEdit = {
            if (!editing) {
                if (playback.status != PlaybackStatus.IDLE) vm.stopPlayback()
                editing = true
            }
        },
        onCaret = { key, off -> caretKey = key; caretOffset = off },
        onReminderClick = { requestNotifications(); dialog = EDialog.Reminder },
    )
    // Read playback so the highlighted word recomposes.
    @Suppress("UNUSED_VARIABLE") val tick = playback.highlightStart

    val onTitleChange: (String) -> Unit = { t ->
        if (t.contains('\n')) {
            vm.setTitle(t.replace("\n", ""))
            c.blocks.firstOrNull { it.type != BlockType.IMAGE }?.let { vm.requestFocus(it.key) }
        } else vm.setTitle(t)
    }
    val onZoom: (Float) -> Unit = { zoom = (zoom * it).coerceIn(0.6f, 4f) }

    CompositionLocalProvider(LocalTextToolbar provides toolbar, LocalContentColor provides OnSurfaceText) {
        Box(Modifier.fillMaxSize().background(noteColor(meta.colorIndex))) {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime)),
            ) {
                // ---------- top bar ----------
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Box(Modifier.weight(1f))
                    if (playback.status != PlaybackStatus.IDLE) {
                        IconButton(onClick = { vm.stopPlayback() }) { Icon(Icons.Filled.Stop, "Stop reading") }
                    }
                    IconButton(onClick = {
                        if (editing) editing = false
                        vm.togglePlayback()
                    }) {
                        Icon(
                            if (playback.status == PlaybackStatus.PLAYING) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (playback.status == PlaybackStatus.PLAYING) "Pause" else "Read aloud",
                        )
                    }
                    IconButton(onClick = { vm.togglePinned() }) {
                        Icon(if (meta.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, "Pin")
                    }
                    IconButton(onClick = { requestNotifications(); dialog = EDialog.Reminder }) {
                        Icon(Icons.Outlined.AddAlert, "Reminder")
                    }
                    IconButton(onClick = { vm.toggleArchived(); leave() }) {
                        Icon(if (meta.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, "Archive")
                    }
                }

                // ---------- body ----------
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (c.isChecklist) ListBody(env, onTitleChange, onZoom) else TextBody(env, onTitleChange, onZoom)
                }

                // ---------- bottom bar ----------
                var addMenu by remember { mutableStateOf(false) }
                var moreMenu by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(onClick = { addMenu = true }) { Icon(Icons.Outlined.AddBox, "Add") }
                        DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                            DropdownMenuItem(text = { androidx.compose.material3.Text("Add image") }, onClick = {
                                addMenu = false
                                editing = true
                                pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            })
                            if (!c.isChecklist) {
                                DropdownMenuItem(text = { androidx.compose.material3.Text("Checkboxes") }, onClick = {
                                    addMenu = false
                                    editing = true
                                    vm.setChecklist(true)
                                })
                            }
                        }
                    }
                    IconButton(onClick = { dialog = EDialog.Color }) { Icon(Icons.Outlined.Palette, "Colour") }
                    Box(Modifier.weight(1f))
                    if (editing) {
                        IconButton(onClick = { vm.undo() }, enabled = vm.canUndo) { Icon(Icons.AutoMirrored.Outlined.Undo, "Undo") }
                        IconButton(onClick = { vm.redo() }, enabled = vm.canRedo) { Icon(Icons.AutoMirrored.Outlined.Redo, "Redo") }
                    }
                    Box {
                        IconButton(onClick = { moreMenu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                            DropdownMenuItem(text = { androidx.compose.material3.Text("Delete") }, onClick = { moreMenu = false; dialog = EDialog.Delete })
                            DropdownMenuItem(text = { androidx.compose.material3.Text("Make a copy") }, onClick = { moreMenu = false; vm.duplicate() })
                            DropdownMenuItem(text = { androidx.compose.material3.Text("Send") }, onClick = {
                                moreMenu = false
                                context.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, vm.shareText()),
                                        "Send note",
                                    )
                                )
                            })
                            DropdownMenuItem(text = { androidx.compose.material3.Text("Labels") }, onClick = { moreMenu = false; dialog = EDialog.Tags })
                            if (c.titleHidden) {
                                DropdownMenuItem(text = { androidx.compose.material3.Text("Add title") }, onClick = { moreMenu = false; editing = true; vm.showTitle() })
                            }
                            DropdownMenuItem(
                                text = { androidx.compose.material3.Text(if (c.isChecklist) "Hide checkboxes" else "Show checkboxes") },
                                onClick = { moreMenu = false; vm.setChecklist(!c.isChecklist) },
                            )
                            if (c.isChecklist) {
                                DropdownMenuItem(text = { androidx.compose.material3.Text("Delete checked items") }, onClick = { moreMenu = false; vm.deleteChecked() })
                                DropdownMenuItem(text = { androidx.compose.material3.Text("Uncheck all items") }, onClick = { moreMenu = false; vm.uncheckAll() })
                            }
                        }
                    }
                }
            }
            SpeakToolbarPopup(toolbar)
        }
    }

    when (dialog) {
        EDialog.Color -> ColorPickerDialog(meta.colorIndex, onPick = { vm.setColor(it) }, onDismiss = { dialog = EDialog.None })
        EDialog.Reminder -> ReminderDialog(
            initial = meta.reminderAt,
            onSet = { vm.setReminder(it); dialog = EDialog.None },
            onDismiss = { dialog = EDialog.None },
        )
        EDialog.Tags -> TagPickerDialog(
            tags = allTags,
            assignedIds = meta.tags.map { it.id }.toSet(),
            onToggle = { tag, _ -> vm.toggleTag(tag) },
            onCreate = vm::createTag,
            onDismiss = { dialog = EDialog.None },
        )
        EDialog.Delete -> ConfirmDialog(
            title = "Delete note?",
            message = "This can't be undone.",
            confirmLabel = "Delete",
            onConfirm = { dialog = EDialog.None; vm.deleteNote(); onBack() },
            onDismiss = { dialog = EDialog.None },
        )
        EDialog.None -> Unit
    }
}
