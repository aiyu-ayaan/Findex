@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.aiyu.findex.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiyu.findex.core.viewer.TextChunks
import com.aiyu.findex.ui.LocalSnackbarHostState
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.theme.Dimens
import com.aiyu.findex.ui.util.openFileWithChooser
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextViewerScreen(onBack: () -> Unit, viewModel: TextViewerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wrap by viewModel.wrap.collectAsStateWithLifecycle()
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources by rememberUpdatedState(LocalResources.current)
    var confirmLeave by remember { mutableStateOf(false) }
    val editor = viewModel.editor
    // Reading the text here makes the guard and FAB follow every keystroke.
    val dirty = (state as? TextViewerState.Ready)?.let { !it.doc.readOnly && editor.text.toString() != it.baseText } == true

    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it)) } }
    // Predictive back stays enabled when clean: the handler only exists while there is something to lose.
    BackHandler(enabled = dirty) { confirmLeave = true }

    Scaffold(
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text(File(viewModel.route.path).name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                navigationIcon = { IconButton(onClick = { if (dirty) confirmLeave = true else onBack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                actions = {
                    val ready = state as? TextViewerState.Ready
                    if (ready != null && !ready.doc.readOnly && viewModel.hasPreview) {
                        IconButton(onClick = viewModel::togglePreview) {
                            if (preview != null) Icon(Icons.Rounded.Edit, stringResource(R.string.viewer_text_edit))
                            else Icon(Icons.AutoMirrored.Rounded.MenuBook, stringResource(R.string.viewer_text_preview))
                        }
                    }
                    if (ready != null && preview == null) {
                        if (!ready.doc.readOnly) {
                            IconButton(onClick = { editor.undoState.undo() }, enabled = editor.undoState.canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.viewer_text_undo)) }
                            IconButton(onClick = { editor.undoState.redo() }, enabled = editor.undoState.canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.viewer_text_redo)) }
                        }
                        IconToggleButton(checked = wrap, onCheckedChange = { viewModel.toggleWrap() }) { Icon(Icons.AutoMirrored.Rounded.WrapText, stringResource(R.string.viewer_text_wrap)) }
                    }
                    IconButton(onClick = { context.openFileWithChooser(viewModel.route.path) }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.action_open_in_another_app))
                    }
                }
            )
        },
        floatingActionButton = {
            AnimatedVisibility(dirty, enter = scaleIn(), exit = scaleOut()) {
                FloatingActionButton(onClick = { viewModel.save() }) { Icon(Icons.Rounded.Save, stringResource(R.string.viewer_text_save)) }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = state) {
                TextViewerState.Loading -> LoadingIndicator(Modifier.align(Alignment.Center))
                is TextViewerState.Failed -> Text(stringResource(s.errorRes), Modifier.align(Alignment.Center).padding(Dimens.xl), color = MaterialTheme.colorScheme.onSurfaceVariant)
                is TextViewerState.Ready -> Column(Modifier.fillMaxSize()) {
                    val note = when {
                        s.doc.truncated || preview?.truncated == true -> R.string.viewer_text_truncated
                        s.doc.readOnly && preview == null -> R.string.viewer_text_read_only
                        else -> null
                    }
                    if (note != null) {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(note), Modifier.padding(Dimens.lg, Dimens.sm), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                    val style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
                    val shown = preview
                    when {
                        shown != null -> DocumentBlocks(shown.blocks)
                        s.doc.readOnly -> s.chunks?.let { LargeText(it, wrap, style) }
                        else -> BasicTextField(
                            state = editor,
                            lineLimits = TextFieldLineLimits.MultiLine(),
                            textStyle = style,
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .let { if (wrap) it else it.horizontalScroll(rememberScrollState()) }
                                .padding(start = Dimens.lg, top = Dimens.lg, end = Dimens.lg, bottom = Dimens.xxxl + Dimens.xxl)
                        )
                    }
                    if (s.conflict) {
                        AlertDialog(
                            onDismissRequest = viewModel::dismissConflict,
                            title = { Text(stringResource(R.string.viewer_text_conflict_title)) },
                            text = { Text(stringResource(R.string.viewer_text_conflict_body)) },
                            confirmButton = { TextButton(onClick = { viewModel.dismissConflict(); viewModel.save(force = true) }) { Text(stringResource(R.string.viewer_text_overwrite)) } },
                            dismissButton = { TextButton(onClick = viewModel::dismissConflict) { Text(stringResource(R.string.cancel)) } }
                        )
                    }
                }
            }
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.viewer_text_unsaved_title)) },
            text = { Text(stringResource(R.string.viewer_text_unsaved_body)) },
            confirmButton = { TextButton(onClick = { confirmLeave = false; viewModel.save(then = onBack) }) { Text(stringResource(R.string.viewer_text_save)) } },
            dismissButton = {
                Row2(
                    { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.cancel)) } },
                    { TextButton(onClick = { confirmLeave = false; onBack() }) { Text(stringResource(R.string.viewer_text_discard)) } }
                )
            }
        )
    }
}

/** Lays out only the visible part; one text field with a whole large file runs out of memory. */
@Composable
private fun LargeText(chunks: TextChunks, wrap: Boolean, style: TextStyle) {
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().let { m -> if (wrap) m else m.horizontalScroll(rememberScrollState()) }, contentPadding = PaddingValues(Dimens.lg)) {
            items(chunks.size) { i -> Text(chunks[i], style = style) }
        }
    }
}

@Composable
private fun Row2(a: @Composable () -> Unit, b: @Composable () -> Unit) = androidx.compose.foundation.layout.Row { a(); b() }
