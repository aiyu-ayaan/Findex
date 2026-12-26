package com.aiyu.findex.ui.viewer

import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import kotlinx.coroutines.withContext
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.aiyu.findex.core.viewer.DocBlock
import com.aiyu.findex.core.viewer.DocSpan
import com.aiyu.findex.core.viewer.OfficeDocuments
import com.aiyu.findex.core.viewer.ParsedDocument
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.navigation.DocumentViewerRoute
import com.aiyu.findex.ui.theme.Dimens
import com.aiyu.findex.ui.util.openFileWithChooser
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
class DocumentViewerViewModel @Inject constructor(savedStateHandle: SavedStateHandle) : ViewModel() {
    val path: String = savedStateHandle.toRoute<DocumentViewerRoute>().path

    /** Null while loading; a failure when the file is broken or encrypted. */
    val document: StateFlow<Result<ParsedDocument>?> = flow<Result<ParsedDocument>?> {
        emit(try { Result.success(OfficeDocuments.parse(File(path))) } catch (e: IOException) { Result.failure(e) })
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(onBack: () -> Unit, viewModel: DocumentViewerViewModel = hiltViewModel()) {
    val document by viewModel.document.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(File(viewModel.path).name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                actions = {
                    IconButton(onClick = { context.openFileWithChooser(viewModel.path) }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.action_open_in_another_app))
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            val result = document
            val doc = result?.getOrNull()
            when {
                result == null -> LoadingIndicator()
                doc == null -> Message(R.string.viewer_doc_error)
                doc.blocks.none { it !is DocBlock.Section } -> Message(R.string.viewer_doc_empty)
                else -> Column(Modifier.fillMaxSize()) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(if (doc.truncated) R.string.viewer_text_truncated else R.string.viewer_doc_note),
                            Modifier.padding(Dimens.lg, Dimens.sm), style = MaterialTheme.typography.labelLarge
                        )
                    }
                    DocumentBlocks(doc.blocks, image = { OfficeDocuments.imageBytes(File(viewModel.path), it) })
                }
            }
        }
    }
}

@Composable
private fun Message(text: Int) =
    Text(stringResource(text), Modifier.padding(Dimens.xl), color = MaterialTheme.colorScheme.onSurfaceVariant)

/** One lazy row: a block, or a single row of a table, so a sheet with thousands of rows scrolls well. */
private class Line(val block: DocBlock, val row: Int = 0, val table: TableLayout? = null)

private class TableLayout(val widths: List<Dp>) {
    /** Shared by all rows, so the table moves sideways as one. */
    val scroll = ScrollState(0)
}

private fun layoutOf(table: DocBlock.Table): TableLayout {
    val sample = table.rows.take(200)
    return TableLayout(List(table.rows.maxOf { it.size }) { column ->
        val longest = sample.maxOf { row -> row.getOrNull(column)?.lineSequence()?.maxOf { it.length } ?: 0 }
        (longest.coerceIn(4, 28) * 8 + 24).dp
    })
}

/** The reading view shared by office documents, CSV and Markdown. */
@Composable
fun DocumentBlocks(
    blocks: List<DocBlock>,
    modifier: Modifier = Modifier,
    /** Reads a picture's bytes; called off the main thread. */
    image: (String) -> ByteArray? = { null }
) {
    val lines = remember(blocks) {
        blocks.flatMap { block ->
            if (block is DocBlock.Table) layoutOf(block).let { layout -> block.rows.indices.map { Line(block, it, layout) } } else listOf(Line(block))
        }
    }
    val sheets = remember(lines) { lines.mapIndexedNotNull { i, line -> (line.block as? DocBlock.Section)?.sheet?.let { it to i } } }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column(modifier.fillMaxSize()) {
        if (sheets.size > 1) LazyRow(contentPadding = PaddingValues(horizontal = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            items(sheets) { (name, index) -> AssistChip(onClick = { scope.launch { listState.scrollToItem(index) } }, label = { Text(name) }) }
        }
        LazyColumn(state = listState, contentPadding = PaddingValues(Dimens.lg), modifier = Modifier.fillMaxSize()) {
            items(lines) { line ->
                when (val block = line.block) {
                    is DocBlock.Paragraph -> ParagraphLine(block)
                    is DocBlock.Table -> TableRow(block, line.row, line.table!!)
                    is DocBlock.Section -> Text(
                        block.sheet ?: stringResource(R.string.viewer_doc_slide, block.slide),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = Dimens.lg, bottom = Dimens.sm).semantics { heading() }
                    )
                    DocBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = Dimens.md))
                    is DocBlock.Image -> Picture(block, image)
                }
            }
        }
    }
}

/** A broken-picture mark stands in for what Android can't decode, such as EMF and WMF drawings. */
@Composable
private fun Picture(block: DocBlock.Image, image: (String) -> ByteArray?) {
    var failed by remember(block) { mutableStateOf(false) }
    val bytes by produceState<ByteArray?>(null, block) {
        value = withContext(Dispatchers.IO) { image(block.id) }
        if (value == null) failed = true
    }
    Box(Modifier.fillMaxWidth().padding(vertical = Dimens.sm).heightIn(min = if (bytes == null && !failed) 200.dp else Dimens.minTouch), contentAlignment = Alignment.Center) {
        if (failed) Icon(Icons.Rounded.BrokenImage, block.description, tint = MaterialTheme.colorScheme.outline)
        else bytes?.let {
            AsyncImage(it, block.description, Modifier.fillMaxWidth().heightIn(max = 480.dp), contentScale = ContentScale.Fit, onError = { failed = true })
        }
    }
}

@Composable
private fun ParagraphLine(block: DocBlock.Paragraph) {
    val typography = MaterialTheme.typography
    if (block.code) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.sm)) {
            Text(block.text, Modifier.horizontalScroll(remember { ScrollState(0) }).padding(Dimens.md), style = typography.bodyMedium, fontFamily = FontFamily.Monospace)
        }
        return
    }
    val style = when (block.heading) {
        0 -> typography.bodyLarge
        1 -> typography.headlineMediumEmphasized
        2 -> typography.headlineSmallEmphasized
        3 -> typography.titleLargeEmphasized
        else -> typography.titleMediumEmphasized
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = Dimens.lg * block.indent, top = if (block.heading > 0) Dimens.md else Dimens.xs, bottom = Dimens.xs)) {
        if (block.quote) Box(Modifier.padding(end = Dimens.md).width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
        block.marker?.let { Text(it, Modifier.padding(end = Dimens.sm), style = style, color = MaterialTheme.colorScheme.primary) }
        Text(annotated(block.spans), style = style, modifier = if (block.heading > 0) Modifier.semantics { heading() } else Modifier)
    }
}

@Composable
private fun annotated(spans: List<DocSpan>): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    return remember(spans, colors) {
        val linkStyle = TextLinkStyles(SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline))
        buildAnnotatedString {
            spans.forEach { span ->
                val style = SpanStyle(
                    fontWeight = if (span.bold) FontWeight.Bold else null,
                    fontStyle = if (span.italic) FontStyle.Italic else null,
                    fontFamily = if (span.code) FontFamily.Monospace else null
                )
                // Only web and mail links: a document must not be able to start anything else.
                val url = span.link?.takeIf { Regex("(?i)^(https?|mailto):.*").matches(it) }
                withStyle(style) { if (url != null) withLink(LinkAnnotation.Url(url, linkStyle)) { append(span.text) } else append(span.text) }
            }
        }
    }
}

@Composable
private fun TableRow(table: DocBlock.Table, index: Int, layout: TableLayout) {
    val header = table.header && index == 0
    val border = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.horizontalScroll(layout.scroll).height(IntrinsicSize.Min)) {
        layout.widths.forEachIndexed { column, width ->
            Text(
                table.rows[index].getOrNull(column).orEmpty(),
                style = if (header) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .width(width)
                    .fillMaxHeight()
                    .then(if (header) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh) else Modifier)
                    .border(0.5.dp, border)
                    .padding(horizontal = Dimens.sm, vertical = Dimens.xs)
            )
        }
    }
}
