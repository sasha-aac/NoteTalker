package com.notetalker.app.ui.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.notetalker.app.ui.sync.QrScannerDialog
import com.notetalker.app.ui.sync.SyncSettingsSection
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.AddAlert
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.notetalker.app.data.SortMode
import com.notetalker.app.data.local.BlockType
import com.notetalker.app.data.local.NoteWithDetails
import com.notetalker.app.ui.common.ColorPickerDialog
import com.notetalker.app.ui.common.ConfirmDialog
import com.notetalker.app.ui.common.EditTagsDialog
import com.notetalker.app.ui.common.ReminderDialog
import com.notetalker.app.ui.common.TagPickerDialog
import com.notetalker.app.ui.common.TtsSettingsDialog
import com.notetalker.app.ui.common.rememberNotificationPermissionRequester
import com.notetalker.app.ui.theme.Accent
import com.notetalker.app.ui.theme.FabColor
import com.notetalker.app.ui.theme.MutedText
import com.notetalker.app.ui.theme.OnSurfaceText
import com.notetalker.app.ui.theme.SearchPill
import com.notetalker.app.ui.theme.WindowBackground
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyStaggeredGridState

private enum class Dialog { None, Color, Reminder, Tags, EditTags, Settings, Delete, Scan, Licenses }

/** Largest backup file that import will read (a plain-text notes backup is far smaller). */
private const val MAX_IMPORT_BYTES = 10 * 1024 * 1024

private fun noteText(d: NoteWithDetails): String = buildString {
    if (!d.note.titleHidden && d.note.title.isNotBlank()) appendLine(d.note.title)
    d.blocks.filter { it.type != BlockType.IMAGE && it.text.isNotBlank() }.forEach {
        if (d.note.isChecklist) append(if (it.checked) "[x] " else "[ ] ")
        appendLine(it.text)
    }
}.trim()

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onOpenNote: (Long) -> Unit,
    onNewNote: () -> Unit,
    vm: HomeViewModel = hiltViewModel(),
) {
    val notes by vm.notes.collectAsState()
    val filter by vm.filter.collectAsState()
    val query by vm.query.collectAsState()
    val searching by vm.searching.collectAsState()
    val selected by vm.selected.collectAsState()
    val tags by vm.tags.collectAsState()
    val grid by vm.gridView.collectAsState()
    val sort by vm.sortMode.collectAsState()
    val rate by vm.ttsRate.collectAsState()
    val pitch by vm.ttsPitch.collectAsState()
    val syncEnabled by vm.syncEnabled.collectAsState()
    val syncStatus by vm.syncStatus.collectAsState()
    val syncPaired by vm.syncPaired.collectAsState()

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var dialog by remember { mutableStateOf(Dialog.None) }
    val requestNotifications = rememberNotificationPermissionRequester()
    // The camera permission is requested only when the user actually starts scanning a pairing code.
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) dialog = Dialog.Scan
        else scope.launch { snackbar.showSnackbar("Camera permission is needed to scan the pairing code") }
    }
    val startScan = {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) dialog = Dialog.Scan else cameraPermission.launch(Manifest.permission.CAMERA)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val json = vm.exportAllNotes()
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            snackbar.showSnackbar("Notes exported (images are not included)")
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            // Read off the main thread and refuse oversized files instead of loading them whole into memory.
            val json: String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val input = context.contentResolver.openInputStream(uri) ?: return@withContext ""
                input.use {
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    var total = 0
                    while (true) {
                        val n = it.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_IMPORT_BYTES) return@withContext null
                        out.write(buffer, 0, n)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            }
            if (json == null) {
                snackbar.showSnackbar("That file is too large to be a notes backup")
                return@launch
            }
            if (json.isBlank()) {
                snackbar.showSnackbar("Nothing to import")
                return@launch
            }
            val count = vm.importNotes(json)
            snackbar.showSnackbar(if (count > 0) "Imported $count notes" else "No notes imported")
        }
    }

    val selectedNotes = notes.filter { it.note.id in selected }
    val selecting = selected.isNotEmpty()
    val canReorder = sort == SortMode.CUSTOM && !searching

    BackHandler(enabled = selecting) { vm.clearSelection() }
    BackHandler(enabled = searching && !selecting) { vm.stopSearch() }
    BackHandler(enabled = !searching && !selecting && filter != HomeFilter.Notes) { vm.setFilter(HomeFilter.Notes) }
    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = Color(0xFF2B2B2E), modifier = Modifier.width(300.dp)) {
                Text(
                    "NoteTalker",
                    color = OnSurfaceText,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.statusBarsPadding().padding(start = 28.dp, top = 24.dp, bottom = 16.dp),
                )
                val colors = NavigationDrawerItemDefaults.colors(
                    selectedContainerColor = Accent.copy(alpha = 0.22f),
                    unselectedContainerColor = Color.Transparent,
                    selectedTextColor = OnSurfaceText,
                    unselectedTextColor = OnSurfaceText,
                    selectedIconColor = OnSurfaceText,
                    unselectedIconColor = OnSurfaceText,
                )
                fun go(f: HomeFilter) { vm.setFilter(f); scope.launch { drawerState.close() } }
                NavigationDrawerItem(
                    label = { Text("Notes") },
                    icon = { Icon(Icons.Outlined.Lightbulb, null) },
                    selected = filter == HomeFilter.Notes,
                    onClick = { go(HomeFilter.Notes) },
                    colors = colors,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                Row(
                    Modifier.fillMaxWidth().padding(start = 28.dp, end = 16.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("LABELS", color = MutedText, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { dialog = Dialog.EditTags; scope.launch { drawerState.close() } }) { Text("Edit") }
                }
                Column(Modifier.weight(1f, fill = false)) {
                    tags.forEach { tag ->
                        NavigationDrawerItem(
                            label = { Text(tag.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = { Icon(Icons.Outlined.Label, null) },
                            selected = (filter as? HomeFilter.Tag)?.id == tag.id,
                            onClick = { go(HomeFilter.Tag(tag.id)) },
                            colors = colors,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                    NavigationDrawerItem(
                        label = { Text("Create new label") },
                        icon = { Icon(Icons.Outlined.Edit, null) },
                        selected = false,
                        onClick = { dialog = Dialog.EditTags; scope.launch { drawerState.close() } },
                        colors = colors,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                NavigationDrawerItem(
                    label = { Text("Archive") },
                    icon = { Icon(Icons.Outlined.Archive, null) },
                    selected = filter == HomeFilter.Archive,
                    onClick = { go(HomeFilter.Archive) },
                    colors = colors,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                NavigationDrawerItem(
                    label = { Text("Settings") },
                    icon = { Icon(Icons.Outlined.Settings, null) },
                    selected = false,
                    onClick = { dialog = Dialog.Settings; scope.launch { drawerState.close() } },
                    colors = colors,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                NavigationDrawerItem(
                    label = { Text("Open-source licences") },
                    icon = { Icon(Icons.Outlined.Info, null) },
                    selected = false,
                    onClick = { dialog = Dialog.Licenses; scope.launch { drawerState.close() } },
                    colors = colors,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                Spacer(Modifier.navigationBarsPadding().height(12.dp))
            }
        },
    ) {
        Box(Modifier.fillMaxSize().background(WindowBackground)) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                // ---------- top bar ----------
                val mode = when {
                    selecting -> 2
                    searching -> 1
                    else -> 0
                }
                AnimatedContent(targetState = mode, label = "topbar") { m ->
                    Box(
                        Modifier
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .fillMaxWidth()
                            .height(56.dp)
                            .clip(RoundedCornerShape(28.dp))
                            .background(SearchPill),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        when (m) {
                            2 -> SelectionBar(
                                count = selected.size,
                                allPinned = selectedNotes.isNotEmpty() && selectedNotes.all { it.note.pinned },
                                inArchive = filter == HomeFilter.Archive,
                                onClose = vm::clearSelection,
                                onPin = { vm.pinSelected(!(selectedNotes.all { it.note.pinned })) },
                                onReminder = { requestNotifications(); dialog = Dialog.Reminder },
                                onColor = { dialog = Dialog.Color },
                                onTags = { dialog = Dialog.Tags },
                                onArchive = {
                                    val unarchive = filter == HomeFilter.Archive
                                    val ids = vm.archiveSelected(!unarchive)
                                    scope.launch {
                                        val r = snackbar.showSnackbar(
                                            if (unarchive) "Note unarchived" else "Note archived",
                                            actionLabel = "Undo", duration = SnackbarDuration.Short,
                                        )
                                        if (r == SnackbarResult.ActionPerformed) vm.setArchived(ids, unarchive)
                                    }
                                },
                                onDelete = { dialog = Dialog.Delete },
                                onCopy = vm::duplicateSelected,
                                onSend = {
                                    val text = selectedNotes.joinToString("\n\n") { noteText(it) }
                                    context.startActivity(
                                        Intent.createChooser(
                                            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
                                            "Send note",
                                        )
                                    )
                                },
                            )
                            1 -> SearchBar(query, vm::setQuery, onBack = vm::stopSearch)
                            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                    Icon(Icons.Filled.Menu, "Menu", tint = OnSurfaceText)
                                }
                                Text(
                                    when (val f = filter) {
                                        HomeFilter.Notes -> "Search your notes"
                                        HomeFilter.Archive -> "Archive"
                                        is HomeFilter.Tag -> tags.firstOrNull { it.id == f.id }?.name ?: "Label"
                                    },
                                    color = if (filter == HomeFilter.Notes) MutedText else OnSurfaceText,
                                    fontSize = 17.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).clickable { vm.startSearch() }.padding(vertical = 14.dp),
                                )
                                IconButton(onClick = vm::toggleGrid) {
                                    Icon(
                                        if (grid) Icons.Outlined.GridView else Icons.Outlined.ViewAgenda,
                                        if (grid) "Grid view" else "List view",
                                        tint = OnSurfaceText,
                                    )
                                }
                                IconButton(onClick = { dialog = Dialog.Settings }) {
                                    Box(
                                        Modifier.size(32.dp).clip(CircleShape).background(Color(0xFF4A4A4E)),
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(Icons.Outlined.Settings, "Settings", tint = OnSurfaceText, modifier = Modifier.size(18.dp)) }
                                }
                            }
                        }
                    }
                }

                // ---------- note grid ----------
                val gridState = rememberLazyStaggeredGridState()
                var local by remember(notes) { mutableStateOf(notes) }
                val reorderState = rememberReorderableLazyStaggeredGridState(gridState) { from, to ->
                    val fromId = from.key as? Long ?: return@rememberReorderableLazyStaggeredGridState
                    val toId = to.key as? Long ?: return@rememberReorderableLazyStaggeredGridState
                    val fi = local.indexOfFirst { it.note.id == fromId }
                    val ti = local.indexOfFirst { it.note.id == toId }
                    if (fi < 0 || ti < 0 || local[fi].note.pinned != local[ti].note.pinned) {
                        return@rememberReorderableLazyStaggeredGridState
                    }
                    local = local.toMutableList().apply { add(ti, removeAt(fi)) }
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }

                val localState = androidx.compose.runtime.rememberUpdatedState(local)
                val currentOrder = { localState.value.map { it.note.id } }
                val sectioned = !searching && filter != HomeFilter.Archive
                val pinned = if (sectioned) local.filter { it.note.pinned } else emptyList()
                val others = if (sectioned) local.filter { !it.note.pinned } else local
                val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (notes.isEmpty()) {
                        EmptyState(filter, searching, query)
                    }
                    LazyVerticalStaggeredGrid(
                        columns = if (grid) StaggeredGridCells.Adaptive(170.dp) else StaggeredGridCells.Fixed(1),
                        state = gridState,
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 140.dp + bottomInset),
                        verticalItemSpacing = 8.dp,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (pinned.isNotEmpty()) {
                            item(key = "h-pinned", span = StaggeredGridItemSpan.FullLine) { SectionHeader("PINNED") }
                            items(pinned, key = { it.note.id }) { n -> NoteItem(n, query, selected, selecting, canReorder, reorderState, currentOrder, vm, haptic, onOpenNote) }
                        }
                        if (pinned.isNotEmpty() && others.isNotEmpty()) {
                            item(key = "h-others", span = StaggeredGridItemSpan.FullLine) { SectionHeader("OTHERS") }
                        }
                        items(others, key = { it.note.id }) { n -> NoteItem(n, query, selected, selecting, canReorder, reorderState, currentOrder, vm, haptic, onOpenNote) }
                    }
                }
            }

            if (!searching && filter != HomeFilter.Archive) {
                LargeFloatingActionButton(
                    onClick = onNewNote,
                    containerColor = FabColor,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
                ) { Icon(Icons.Filled.Add, "New note", modifier = Modifier.size(40.dp)) }
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp),
            )
        }
    }

    // ---------- dialogs ----------
    when (dialog) {
        Dialog.Color -> ColorPickerDialog(
            selected = selectedNotes.map { it.note.colorIndex }.distinct().singleOrNull() ?: -1,
            onPick = { vm.colorSelected(it) },
            onDismiss = { dialog = Dialog.None },
        )
        Dialog.Reminder -> ReminderDialog(
            initial = selectedNotes.singleOrNull()?.note?.reminderAt,
            onSet = { vm.reminderSelected(it); dialog = Dialog.None },
            onDismiss = { dialog = Dialog.None },
        )
        Dialog.Tags -> TagPickerDialog(
            tags = tags,
            assignedIds = tags.map { it.id }.filter { id -> selectedNotes.isNotEmpty() && selectedNotes.all { n -> n.tags.any { it.id == id } } }.toSet(),
            onToggle = { tag, on -> vm.setTagOnSelected(tag.id, on) },
            onCreate = vm::createTagForSelected,
            onDismiss = { dialog = Dialog.None },
        )
        Dialog.EditTags -> EditTagsDialog(
            tags = tags,
            onCreate = vm::createTag,
            onRename = vm::renameTag,
            onDelete = vm::deleteTag,
            onDismiss = { dialog = Dialog.None },
        )
        Dialog.Settings -> TtsSettingsDialog(
            rate = rate,
            pitch = pitch,
            onRate = vm::setRate,
            onPitch = vm::setPitch,
            onTest = vm::testVoice,
            onDismiss = { vm.stopVoice(); dialog = Dialog.None },
            extra = {
                Text("Sort notes by", color = OnSurfaceText, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                SortMode.entries.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.setSort(m) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = sort == m, onClick = { vm.setSort(m) })
                        Text(m.label, color = OnSurfaceText)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Backup & restore", color = OnSurfaceText, fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { exportLauncher.launch("notetalker-notes.json") },
                        modifier = Modifier.weight(1f),
                    ) { Text("Export") }
                    Button(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
                        modifier = Modifier.weight(1f),
                    ) { Text("Import") }
                }
                SyncSettingsSection(
                    enabled = syncEnabled,
                    status = syncStatus,
                    paired = syncPaired,
                    onToggle = { on ->
                        vm.setSyncEnabled(on)
                        if (on && !syncPaired) startScan()
                    },
                    onScan = startScan,
                    onSyncNow = vm::syncNow,
                    onUnpair = vm::unpairSync,
                )
            },
        )
        Dialog.Scan -> QrScannerDialog(
            onCode = { text -> vm.pairFromScan(text) },
            onDismiss = { dialog = Dialog.Settings },
        )
        Dialog.Delete -> ConfirmDialog(
            title = "Delete ${if (selected.size == 1) "note" else "${selected.size} notes"}?",
            message = "This can't be undone.",
            confirmLabel = "Delete",
            onConfirm = { vm.deleteSelected(); dialog = Dialog.None },
            onDismiss = { dialog = Dialog.None },
        )
        Dialog.Licenses -> com.notetalker.app.ui.common.LicensesDialog(onDismiss = { dialog = Dialog.None })
        Dialog.None -> Unit
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridItemScope.NoteItem(
    note: NoteWithDetails,
    query: String,
    selected: Set<Long>,
    selecting: Boolean,
    canReorder: Boolean,
    reorderState: sh.calvin.reorderable.ReorderableLazyStaggeredGridState,
    currentOrder: () -> List<Long>,
    vm: HomeViewModel,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    onOpenNote: (Long) -> Unit,
) {
    val id = note.note.id
    ReorderableItem(reorderState, key = id, enabled = canReorder) { _ ->
        val open = { if (selecting) vm.toggleSelected(id) else onOpenNote(id) }
        val mod = if (canReorder) {
            Modifier
                .clickable(onClick = open)
                .longPressDraggableHandle(
                    onDragStarted = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.select(id)
                    },
                    onDragStopped = { vm.reorder(currentOrder()) },
                )
        } else {
            Modifier.combinedClickable(
                onClick = open,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    vm.select(id)
                },
            )
        }
        NoteCard(note = note, query = query, selected = id in selected, modifier = mod)
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        color = MutedText,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun EmptyState(filter: HomeFilter, searching: Boolean, query: String) {
    val text = when {
        searching && query.isBlank() -> "Search by title, text or label"
        searching -> "No matching notes"
        filter == HomeFilter.Archive -> "Your archived notes appear here"
        filter is HomeFilter.Tag -> "No notes with this label yet"
        else -> "Notes you add appear here"
    }
    Column(
        Modifier.fillMaxSize().padding(bottom = 80.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Lightbulb, null, tint = Color(0xFF5F6368), modifier = Modifier.size(96.dp))
        Spacer(Modifier.height(16.dp))
        Text(text, color = MutedText, fontSize = 16.sp)
    }
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onBack: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = OnSurfaceText) }
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search your notes", color = MutedText, fontSize = 17.sp)
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = OnSurfaceText, fontSize = 17.sp),
                cursorBrush = SolidColor(OnSurfaceText),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {}),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, "Clear", tint = OnSurfaceText) }
        }
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    allPinned: Boolean,
    inArchive: Boolean,
    onClose: () -> Unit,
    onPin: () -> Unit,
    onReminder: () -> Unit,
    onColor: () -> Unit,
    onTags: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit,
    onSend: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Cancel selection", tint = OnSurfaceText) }
        Text("$count", color = OnSurfaceText, fontSize = 20.sp, modifier = Modifier.weight(1f))
        IconButton(onClick = onPin) {
            Icon(if (allPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, "Pin", tint = OnSurfaceText)
        }
        IconButton(onClick = onReminder) { Icon(Icons.Outlined.AddAlert, "Reminder", tint = OnSurfaceText) }
        IconButton(onClick = onColor) { Icon(Icons.Outlined.Palette, "Colour", tint = OnSurfaceText) }
        IconButton(onClick = onTags) { Icon(Icons.Outlined.Label, "Labels", tint = OnSurfaceText) }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Delete", tint = OnSurfaceText) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More", tint = OnSurfaceText) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(if (inArchive) "Unarchive" else "Archive") },
                    leadingIcon = { Icon(if (inArchive) Icons.Outlined.Unarchive else Icons.Outlined.Archive, null) },
                    onClick = { menu = false; onArchive() },
                )
                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
                DropdownMenuItem(text = { Text("Make a copy") }, onClick = { menu = false; onCopy() })
                DropdownMenuItem(text = { Text("Send") }, onClick = { menu = false; onSend() })
            }
        }
    }
}
