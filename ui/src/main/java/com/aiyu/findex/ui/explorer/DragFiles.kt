package com.aiyu.findex.ui.explorer

import android.content.ClipData
import android.content.ClipDescription
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.view.View
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.operation.TransferGate
import com.aiyu.findex.ui.util.contentUriFor

/** Takes files dropped on a folder: their paths, and the folder's. */
val LocalFileDrop = staticCompositionLocalOf<(List<String>, String) -> Unit> { { _, _ -> } }

private class DraggedFiles(val paths: List<String>)

/** Starts a drag of [items]: to folders inside Findex, and as files to other apps, which can't take folders. */
internal fun View.dragFiles(items: List<StorageItem>, label: String, container: Int, content: Int): Boolean {
    val files = items.filter { !it.isDirectory }.map { contentUriFor(it) }
    val types = items.filter { !it.isDirectory }.map { it.mimeType ?: "application/octet-stream" }.distinct()
    val clip = when {
        files.isEmpty() -> ClipData.newPlainText(label, label)
        else -> ClipData(ClipDescription(label, types.toTypedArray()), ClipData.Item(files.first())).apply { files.drop(1).forEach { addItem(ClipData.Item(it)) } }
    }
    val flags = if (files.isEmpty()) 0 else View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ
    return startDragAndDrop(clip, LabelShadow(this, label, container, content), DraggedFiles(items.map { it.path }), flags)
}

private fun View.contentUriFor(item: StorageItem) = context.contentUriFor(item.path, item.size)

/** A pill with [label] above the finger. */
private class LabelShadow(view: View, private val label: String, container: Int, content: Int) : View.DragShadowBuilder(view) {
    private val density = view.resources.displayMetrics.density
    private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = container }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = content; textSize = 16 * view.resources.displayMetrics.scaledDensity }
    private val width = text.measureText(label) + 40 * density
    private val height = 48 * density

    override fun onProvideShadowMetrics(size: Point, touch: Point) {
        size.set(width.toInt(), height.toInt())
        touch.set(size.x / 2, size.y + (16 * density).toInt())
    }

    override fun onDrawShadow(canvas: Canvas) {
        canvas.drawRoundRect(0f, 0f, width, height, height / 2, height / 2, background)
        canvas.drawText(label, 20 * density, height / 2 - (text.ascent() + text.descent()) / 2, text)
    }
}

/** Files dragged inside Findex can be dropped here to copy or move them into [folder]; the outline shows where they would land. */
internal fun Modifier.dropInto(folder: String, shape: Shape): Modifier = composed {
    val drop by rememberUpdatedState(LocalFileDrop.current)
    val path by rememberUpdatedState(folder)
    var hovered by remember { mutableStateOf(false) }
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { hovered = true }
            override fun onExited(event: DragAndDropEvent) { hovered = false }
            override fun onEnded(event: DragAndDropEvent) { hovered = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                hovered = false
                drop(event.dragged() ?: return false, path)
                return true
            }
        }
    }
    dragAndDropTarget(shouldStartDragAndDrop = { event -> event.dragged()?.let { TransferGate.canDrop(it, path) } == true }, target = target)
        .then(if (hovered) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
}

/** Null for a drag from another app or another window. */
private fun DragAndDropEvent.dragged() = (toAndroidDragEvent().localState as? DraggedFiles)?.paths
