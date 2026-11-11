@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.notetalker.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.notetalker.app.data.local.NoteWithDetails
import com.notetalker.app.ui.common.formatReminder
import com.notetalker.app.ui.theme.CardOutline
import com.notetalker.app.ui.theme.MutedText
import com.notetalker.app.ui.theme.OnSurfaceText
import com.notetalker.app.ui.theme.SelectionBlue
import com.notetalker.app.ui.theme.noteColor
import java.io.File

/** Small square checkbox glyph used on cards and in the editor. */
@Composable
fun CheckGlyph(checked: Boolean, size: androidx.compose.ui.unit.Dp = 14.dp, tint: Color = Color(0xFFC4C7C5)) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(2.dp))
            .then(
                if (checked) Modifier.background(tint)
                else Modifier.border(BorderStroke(1.5.dp, tint), RoundedCornerShape(2.dp))
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(Icons.Filled.Check, null, tint = Color(0xFF1F1F21), modifier = Modifier.size(size - 3.dp))
    }
}

@Composable
fun NoteCard(
    note: NoteWithDetails,
    query: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val preview = remember(note, query) { buildPreview(note, query) }
    val bg = noteColor(note.note.colorIndex)
    val borderColor = when {
        selected -> SelectionBlue
        note.note.colorIndex == 0 -> CardOutline
        else -> bg
    }
    val shape = RoundedCornerShape(10.dp)

    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(BorderStroke(if (selected) 2.dp else 1.dp, borderColor), shape),
    ) {
        Column {
            preview.imagePath?.let {
                AsyncImage(
                    model = File(it),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
                )
            }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (preview.title.isNotBlank()) {
                    Text(
                        highlight(preview.title, query),
                        color = OnSurfaceText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 22.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (preview.body != null) {
                    if (preview.title.isNotBlank()) androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
                    Text(
                        highlight(preview.body, query),
                        color = OnSurfaceText.copy(alpha = 0.92f),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    )
                }
                if (preview.lines.isNotEmpty()) {
                    if (preview.title.isNotBlank()) androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
                    preview.lines.forEach { line ->
                        if (line.ellipsis) {
                            Text("…", color = OnSurfaceText, fontSize = 14.sp)
                        } else {
                            Row(
                                Modifier.padding(start = (line.indent * 16).dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(Modifier.padding(top = 3.dp)) { CheckGlyph(line.checked) }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    highlight(line.text, query),
                                    color = if (line.checked) MutedText else OnSurfaceText.copy(alpha = 0.92f),
                                    textDecoration = if (line.checked) TextDecoration.LineThrough else null,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                )
                            }
                        }
                    }
                }
                if (preview.checkedCount > 0) {
                    Text(
                        "+ ${preview.checkedCount} checked item${if (preview.checkedCount == 1) "" else "s"}",
                        color = MutedText,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (note.note.reminderAt != null || note.tags.isNotEmpty()) {
                    FlowRow(
                        Modifier.padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        note.note.reminderAt?.let { at ->
                            Chip {
                                Icon(Icons.Outlined.Alarm, null, tint = OnSurfaceText, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(formatReminder(at), color = OnSurfaceText, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                        note.tags.forEach { tag ->
                            Chip {
                                Text(
                                    highlight(tag.name, query), color = OnSurfaceText, fontSize = 11.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(SelectionBlue),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Check, null, tint = Color(0xFF1F1F21), modifier = Modifier.size(16.dp)) }
        }
    }
}

@Composable
private fun Chip(content: @Composable () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x33FFFFFF))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}
