@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.notetalker.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.filled.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.notetalker.app.data.local.BlockType
import com.notetalker.app.data.local.ImageWrap
import com.notetalker.app.ui.common.formatReminder
import com.notetalker.app.ui.home.CheckGlyph
import com.notetalker.app.ui.theme.MutedText
import com.notetalker.app.ui.theme.OnSurfaceText
import kotlinx.coroutines.delay
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.io.File

class EditorEnv(
    val vm: EditorViewModel,
    val editing: Boolean,
    val zoom: Float,
    val enterEdit: () -> Unit,
    val onCaret: (Long, Int) -> Unit,
    val onReminderClick: () -> Unit,
)

private val BodyColor = OnSurfaceText
private val HintColor = Color(0xFF8A8A8C)

private fun bodyStyle(zoom: Float) = TextStyle(color = BodyColor, fontSize = (16f * zoom).sp, lineHeight = (24f * zoom).sp)
private fun titleStyle(zoom: Float) =
    TextStyle(color = BodyColor, fontSize = (22f * zoom).sp, lineHeight = (30f * zoom).sp, fontWeight = FontWeight.Medium)

// ---------------------------------------------------------------------------------------------
// Text field used for the title, text paragraphs and checklist items
// ---------------------------------------------------------------------------------------------

@Composable
fun NoteTextField(
    key: Long,
    text: String,
    onTextChange: (String) -> Unit,
    env: EditorEnv,
    style: TextStyle,
    hint: String?,
    modifier: Modifier = Modifier,
    highlight: IntRange? = null,
    onBackspaceEmpty: (() -> Unit)? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    tapEnters: Boolean = true,
) {
    var tfv by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    if (tfv.text != text) tfv = TextFieldValue(text, TextRange(text.length))
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val req = env.vm.focusRequest

    LaunchedEffect(req) {
        if (req != null && req.key == key) {
            env.enterEdit()
            delay(60)
            runCatching { focus.requestFocus() }
            tfv = tfv.copy(selection = TextRange(if (req.atStart) 0 else tfv.text.length))
            keyboard?.show()
            env.vm.consumeFocus()
        }
    }

    BasicTextField(
        value = tfv,
        onValueChange = { new ->
            val changed = new.text != tfv.text
            tfv = new
            if (changed) onTextChange(new.text)
            if (key > 0) env.onCaret(key, new.selection.start)
        },
        readOnly = !env.editing,
        textStyle = style,
        cursorBrush = SolidColor(Color(0xFF8AB4F8)),
        visualTransformation = if (highlight != null) SpeakingTransformation(highlight) else VisualTransformation.None,
        modifier = modifier
            .focusRequester(focus)
            .onFocusChanged {
                if (key > 0 && it.isFocused) env.onCaret(key, tfv.selection.start)
                onFocusChange?.invoke(it.isFocused)
            }
            .onPreviewKeyEvent { e ->
                if (onBackspaceEmpty != null && e.type == KeyEventType.KeyDown &&
                    e.key == Key.Backspace && tfv.text.isEmpty()
                ) {
                    onBackspaceEmpty(); true
                } else false
            }
            .tapToEdit(tapEnters && !env.editing) { env.enterEdit() },
        decorationBox = { inner ->
            Box {
                if (text.isEmpty() && hint != null && env.editing) Text(hint, style = style.copy(color = HintColor))
                inner()
            }
        },
    )
}

// ---------------------------------------------------------------------------------------------
// Title, reminder / label chips
// ---------------------------------------------------------------------------------------------

@Composable
fun TitleRow(env: EditorEnv, onTitleChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = env.vm.content
    if (c.titleHidden || (!env.editing && c.title.isEmpty())) return
    val highlight = env.vm.highlightFor(ContentOps.TITLE_KEY)
    Row(modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.Top) {
        NoteTextField(
            key = ContentOps.TITLE_KEY,
            text = c.title,
            onTextChange = onTitleChange,
            env = env,
            style = titleStyle(env.zoom),
            hint = "Title",
            highlight = highlight,
            modifier = Modifier.weight(1f),
        )
        if (env.editing && c.title.isEmpty()) {
            Icon(
                Icons.Filled.Cancel,
                contentDescription = "Remove title",
                tint = Color.White.copy(alpha = 0.4f),
                modifier = Modifier
                    .padding(start = 10.dp, top = 3.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .clickable { env.vm.hideTitle() },
            )
        }
    }
}

@Composable
fun MetaChips(env: EditorEnv, modifier: Modifier = Modifier) {
    val meta = env.vm.meta
    if (meta.reminderAt == null && meta.tags.isEmpty()) return
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        meta.reminderAt?.let {
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)).clickable { env.onReminderClick() }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Alarm, null, tint = OnSurfaceText, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(formatReminder(it), color = OnSurfaceText, fontSize = 12.sp)
            }
        }
        meta.tags.forEach {
            Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)).padding(horizontal = 10.dp, vertical = 5.dp)) {
                Text(it.name, color = OnSurfaceText, fontSize = 12.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Images
// ---------------------------------------------------------------------------------------------

@Composable
fun ImageBlockView(b: EditorBlock, env: EditorEnv, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    val path = b.imagePath ?: return
    val ratio = remember(path) { env.vm.aspect(path) }
    Box(modifier.clip(RoundedCornerShape(8.dp))) {
        AsyncImage(
            model = File(path),
            contentDescription = "Image",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f / ratio),
        )
        if (env.editing) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(Color(0x99000000)).clickable { menu = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.MoreVert, "Image options", tint = Color.White, modifier = Modifier.size(20.dp)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!env.vm.content.isChecklist) {
                        DropdownMenuItem(
                            text = { Text(if (b.wrap == ImageWrap.INLINE) "Inline  ✓" else "Inline") },
                            onClick = { menu = false; env.vm.setImageWrap(b.key, ImageWrap.INLINE) },
                        )
                        DropdownMenuItem(
                            text = { Text(if (b.wrap == ImageWrap.LEFT) "Wrap text, image left  ✓" else "Wrap text, image left") },
                            onClick = { menu = false; env.vm.setImageWrap(b.key, ImageWrap.LEFT) },
                        )
                        DropdownMenuItem(
                            text = { Text(if (b.wrap == ImageWrap.RIGHT) "Wrap text, image right  ✓" else "Wrap text, image right") },
                            onClick = { menu = false; env.vm.setImageWrap(b.key, ImageWrap.RIGHT) },
                        )
                    }
                    DropdownMenuItem(text = { Text("Remove image") }, onClick = { menu = false; env.vm.removeImage(b.key) })
                }
            }
        }
    }
}

/** An image with the following paragraph flowing around it (view mode) or beside it (edit mode). */
@Composable
private fun WrappedImageText(image: EditorBlock, text: EditorBlock, env: EditorEnv, style: TextStyle, highlight: IntRange?) {
    val left = image.wrap == ImageWrap.LEFT
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val total = maxWidth
        val imgW = total * 0.42f
        val gap = 12.dp
        if (env.editing) {
            Row(verticalAlignment = Alignment.Top) {
                if (left) { ImageBlockView(image, env, Modifier.width(imgW)); Spacer(Modifier.width(gap)) }
                NoteTextField(text.key, text.text, { env.vm.setText(text.key, it) }, env, style, "Note",
                    Modifier.weight(1f), highlight)
                if (!left) { Spacer(Modifier.width(gap)); ImageBlockView(image, env, Modifier.width(imgW)) }
            }
        } else {
            val ratio = remember(image.imagePath) { env.vm.aspect(image.imagePath ?: "") }
            val imgH = imgW * ratio
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val textW = total - imgW - gap
            val layout = remember(text.text, style, textW) {
                measurer.measure(
                    AnnotatedString(text.text), style,
                    constraints = Constraints(maxWidth = with(density) { textW.roundToPx() }),
                )
            }
            val limit = with(density) { imgH.roundToPx() } + 4
            var n = 0
            while (n < layout.lineCount && layout.getLineBottom(n) <= limit) n++
            val splitAt = when {
                n >= layout.lineCount -> text.text.length
                n == 0 -> 0
                else -> layout.getLineEnd(n - 1)
            }
            val part1 = text.text.substring(0, splitAt)
            val part2 = text.text.substring(splitAt)
            fun sub(range: IntRange?, from: Int, len: Int): IntRange? {
                if (range == null) return null
                val s = range.first - from
                val e = range.last - from
                return if (e < 0 || s >= len) null else s.coerceAtLeast(0)..e.coerceAtMost(len - 1)
            }
            SelectionContainer(Modifier.tapToEdit(true) { env.vm.requestFocus(text.key) }) {
                Column {
                    Row(verticalAlignment = Alignment.Top) {
                        if (left) { ImageBlockView(image, env, Modifier.width(imgW)); Spacer(Modifier.width(gap)) }
                        Text(speakingAnnotated(part1, sub(highlight, 0, part1.length)), style = style, modifier = Modifier.weight(1f))
                        if (!left) { Spacer(Modifier.width(gap)); ImageBlockView(image, env, Modifier.width(imgW)) }
                    }
                    if (part2.isNotEmpty()) {
                        Text(
                            speakingAnnotated(part2, sub(highlight, splitAt, part2.length)),
                            style = style, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Text note body
// ---------------------------------------------------------------------------------------------

@Composable
fun TextBody(env: EditorEnv, onTitleChange: (String) -> Unit, onZoom: (Float) -> Unit, modifier: Modifier = Modifier) {
    val c = env.vm.content
    val style = bodyStyle(env.zoom)
    val scroll = rememberScrollState()
    Column(
        modifier
            .fillMaxSize()
            .pinchZoom(true, onZoom)
            .verticalScroll(scroll)
            .padding(horizontal = 20.dp),
    ) {
        TitleRow(env, onTitleChange)
        Spacer(Modifier.height(6.dp))
        val blocks = c.blocks
        var i = 0
        while (i < blocks.size) {
            val b = blocks[i]
            val next = blocks.getOrNull(i + 1)
            if (b.type == BlockType.IMAGE && b.wrap != ImageWrap.INLINE && next?.type == BlockType.TEXT) {
                androidx.compose.runtime.key(b.key) {
                    WrappedImageText(b, next, env, style, env.vm.highlightFor(next.key))
                }
                i += 2
            } else if (b.type == BlockType.IMAGE) {
                androidx.compose.runtime.key(b.key) {
                    ImageBlockView(b, env, Modifier.fillMaxWidth().padding(vertical = 6.dp))
                }
                i++
            } else {
                androidx.compose.runtime.key(b.key) {
                    val isOnly = blocks.size == 1
                    NoteTextField(
                        key = b.key,
                        text = b.text,
                        onTextChange = { env.vm.setText(b.key, it) },
                        env = env,
                        style = style,
                        hint = if (isOnly || b.text.isEmpty() && i == blocks.lastIndex) "Note" else null,
                        highlight = env.vm.highlightFor(b.key),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                i++
            }
        }
        Spacer(Modifier.height(12.dp))
        MetaChips(env)
        // Tapping the empty area below the text starts editing the last paragraph.
        Spacer(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    blocks.lastOrNull { it.type == BlockType.TEXT }?.let { env.vm.requestFocus(it.key) }
                },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Checklist body
// ---------------------------------------------------------------------------------------------

@Composable
fun ListBody(env: EditorEnv, onTitleChange: (String) -> Unit, onZoom: (Float) -> Unit, modifier: Modifier = Modifier) {
    val vm = env.vm
    val c = vm.content
    val style = bodyStyle(env.zoom)
    val unchecked = ContentOps.uncheckedRows(c.blocks)
    val checked = ContentOps.checkedRows(c.blocks)
    val images = c.blocks.filter { it.type == BlockType.IMAGE }
    // The library keeps the drag callbacks from the composition in which a drag handle first appeared,
    // so [rows] must be one state object for the lifetime of the list (not re-created when the
    // content changes), otherwise a drop would read a stale order and the item would snap back.
    val rowsState = remember { mutableStateOf(unchecked) }
    val syncedFrom = remember { arrayOf(unchecked) }
    if (syncedFrom[0] != unchecked) {
        syncedFrom[0] = unchecked
        rowsState.value = unchecked
    }
    var rows by rowsState
    var checkedExpanded by rememberSaveable { mutableStateOf(true) }
    var focusedRow by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val fi = rows.indexOfFirst { it.key == from.key }
        val ti = rows.indexOfFirst { it.key == to.key }
        if (fi >= 0 && ti >= 0) rows = rows.toMutableList().apply { add(ti, removeAt(fi)) }
    }
    // Commits the visual order of [rows] to the note once a drag ends.
    val commitMove = { key: Long ->
        val children = vm.childKeys(key)
        val i = rows.indexOfFirst { it.key == key }
        if (i >= 0) {
            val prev = rows.subList(0, i).lastOrNull { it.key !in children }?.key
            vm.moveItem(key, prev)
        }
        // Re-sync the visible order with the (possibly unchanged) model.
        rows = ContentOps.uncheckedRows(vm.content.blocks)
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().pinchZoom(true, onZoom),
        contentPadding = PaddingValues(start = 8.dp, end = 12.dp, bottom = 200.dp),
    ) {
        item(key = "title") {
            Column(Modifier.padding(start = 12.dp)) {
                TitleRow(env, onTitleChange)
                Spacer(Modifier.height(3.dp))
            }
        }
        items(images, key = { "img-${it.key}" }) { img ->
            ImageBlockView(img, env, Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 8.dp))
        }
        items(rows, key = { it.key }) { row ->
            ReorderableItem(reorder, key = row.key) { isDragging ->
                ItemRow(
                    row = row, env = env, style = style, context = false, showHandle = true,
                    isDragging = isDragging, focused = focusedRow == row.key,
                    onFocus = { f -> if (f) focusedRow = row.key else if (focusedRow == row.key) focusedRow = null },
                    handleModifier = Modifier.draggableHandle(
                        onDragStopped = { commitMove(row.key) },
                    ),
                    rowModifier = Modifier.longPressDraggableHandle(
                        onDragStopped = { commitMove(row.key) },
                    ),
                )
            }
        }
        item(key = "add") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { env.enterEdit(); vm.addItem(null) }
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(24.dp))
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, null, tint = MutedText, modifier = Modifier.size(22.dp))
                }
                Text("List item", color = MutedText, fontSize = (16f * env.zoom).sp)
            }
        }
        if (checked.isNotEmpty()) {
            item(key = "checked-header") {
                Row(
                    Modifier.fillMaxWidth().clickable { checkedExpanded = !checkedExpanded }.padding(start = 12.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.width(24.dp))
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            if (checkedExpanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                            if (checkedExpanded) "Collapse" else "Expand", tint = OnSurfaceText,
                        )
                    }
                    val n = ContentOps.checkedCount(c.blocks)
                    Text("$n Checked item${if (n == 1) "" else "s"}", color = OnSurfaceText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
            if (checkedExpanded) {
                items(checked, key = { "c-${it.block.key}" }) { cr ->
                    ItemRow(
                        row = cr.block, env = env, style = style, context = cr.context, showHandle = false,
                        isDragging = false, focused = false, onFocus = {}, handleModifier = Modifier, rowModifier = Modifier,
                    )
                }
            }
        }
        item(key = "chips") {
            Column(Modifier.padding(start = 12.dp, top = 16.dp)) { MetaChips(env) }
        }
    }
}

@Composable
private fun ItemRow(
    row: EditorBlock,
    env: EditorEnv,
    style: TextStyle,
    context: Boolean,
    showHandle: Boolean,
    isDragging: Boolean,
    focused: Boolean,
    onFocus: (Boolean) -> Unit,
    handleModifier: Modifier,
    rowModifier: Modifier,
) {
    val vm = env.vm
    val rowStyle = when {
        row.checked -> style.copy(color = MutedText, textDecoration = TextDecoration.LineThrough)
        context -> style.copy(color = MutedText)
        else -> style
    }
    Row(
        rowModifier
            .fillMaxWidth()
            .background(if (isDragging) Color(0x22FFFFFF) else Color.Transparent)
            .padding(start = (4 + row.indent * 32).dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(24.dp).heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
            if (showHandle) {
                Icon(Icons.Filled.DragIndicator, "Reorder", tint = MutedText, modifier = handleModifier.size(22.dp))
            }
        }
        Box(
            Modifier
                .size(40.dp)
                .clickable(enabled = !context) { vm.setChecked(row.key, !row.checked) },
            contentAlignment = Alignment.Center,
        ) { CheckGlyph(row.checked, size = 18.dp, tint = if (context) MutedText.copy(alpha = 0.6f) else Color(0xFFC4C7C5)) }
        Box(Modifier.weight(1f).padding(top = 8.dp, bottom = 8.dp, end = 4.dp)) {
            if (context) {
                Text(row.text, style = rowStyle)
            } else {
                NoteTextField(
                    key = row.key,
                    text = row.text,
                    onTextChange = { vm.setItemText(row.key, it) },
                    env = env,
                    style = rowStyle,
                    hint = "List item",
                    highlight = vm.highlightFor(row.key),
                    onBackspaceEmpty = { vm.deleteItem(row.key, focusPrevious = true) },
                    onFocusChange = onFocus,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (focused && env.editing && !row.checked) {
            if (row.indent == 0) {
                Icon(
                    Icons.AutoMirrored.Filled.FormatIndentIncrease, "Make sub-item", tint = MutedText,
                    modifier = Modifier.size(40.dp).clickable { vm.setIndent(row.key, 1) }.padding(9.dp),
                )
            } else {
                Icon(
                    Icons.AutoMirrored.Filled.FormatIndentDecrease, "Make top-level item", tint = MutedText,
                    modifier = Modifier.size(40.dp).clickable { vm.setIndent(row.key, 0) }.padding(9.dp),
                )
            }
            Icon(
                Icons.Filled.Close, "Delete item", tint = MutedText,
                modifier = Modifier.size(40.dp).clickable { vm.deleteItem(row.key) }.padding(9.dp),
            )
        }
    }
}
