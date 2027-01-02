package com.aiyu.findex.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingToolbarDefaults
import com.aiyu.findex.ui.explorer.SelectionActions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.search.ContentSearch
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.ShapeIcon
import com.aiyu.findex.ui.components.isMediaExtension
import com.aiyu.findex.ui.components.readableGutter
import com.aiyu.findex.ui.explorer.DeleteDialog
import com.aiyu.findex.ui.explorer.FileList
import com.aiyu.findex.ui.explorer.ItemAction
import com.aiyu.findex.ui.explorer.ItemActionSheet
import com.aiyu.findex.ui.explorer.FileFilter
import com.aiyu.findex.ui.explorer.FilterBanner
import com.aiyu.findex.ui.explorer.SortSheet
import com.aiyu.findex.ui.explorer.commonExtensions
import com.aiyu.findex.ui.explorer.MediaViewerDialog
import com.aiyu.findex.ui.theme.Dimens
import com.aiyu.findex.ui.util.openFile
import com.aiyu.findex.ui.util.openFileWithChooser
import com.aiyu.findex.ui.util.shareFiles
import com.aiyu.findex.ui.viewer.InAppViewers
import java.io.File

/** Name search across every indexed volume. Folders open in the Explorer; images open in the built-in viewer; other files open externally. */
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenArchive: (String) -> Unit,
    onOpenFile: (Any) -> Unit = {},
    viewModel: SearchViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var showSort by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<StorageItem?>(null) }
    var deletePaths by remember { mutableStateOf<List<String>?>(null) }
    var viewerInitialPath by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    val selecting = state.selection.isNotEmpty()
    LaunchedEffect(selecting) { if (selecting) keyboard?.hide() }
    BackHandler(enabled = viewerInitialPath == null && selecting) { viewModel.clearSelection() }

    fun open(item: StorageItem) {
        keyboard?.hide()
        when {
            // Read live state: a tap right after the long-press can land before this composition sees the selection.
            viewModel.uiState.value.selection.isNotEmpty() -> viewModel.toggle(item.path)
            item.isDirectory -> onOpenFolder(item.path)
            item.isArchive -> onOpenArchive(item.path)
            InAppViewers.opensMedia(item.extension) -> {
                viewModel.onOpened(item.path)
                viewerInitialPath = item.path
            }
            else -> {
                viewModel.onOpened(item.path)
                InAppViewers.routeFor(item)?.let(onOpenFile) ?: context.openFile(item.path, item.size)
            }
        }
    }

    Scaffold(
        topBar = {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = Dimens.xs, end = readableGutter(), top = Dimens.sm, bottom = Dimens.sm)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.weight(1f)
                    ) {
                        SearchBarDefaults.InputField(
                            query = state.query,
                            onQueryChange = viewModel::onQueryChange,
                            onSearch = { keyboard?.hide() },
                            expanded = false,
                            onExpandedChange = {},
                            placeholder = { Text(stringResource(R.string.search_hint)) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                if (state.query.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.onQueryChange("") }) {
                                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_clear_search))
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    }
                    IconButton(onClick = { keyboard?.hide(); showSort = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.sort_title)) }
                }
                FilterChip(
                    selected = state.inContents,
                    onClick = { viewModel.setInContents(!state.inContents) },
                    label = { Text(stringResource(R.string.search_in_contents)) },
                    leadingIcon = { Icon(if (state.inContents) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.Article, null) },
                    modifier = Modifier.padding(horizontal = readableGutter())
                )
                if (state.isSearching && state.results.isNotEmpty()) LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = readableGutter()))
                FilterBanner(state.filter, state.results.size, state.allResults.size, onClear = { viewModel.setFilter(FileFilter.NONE) })
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            when {
                state.query.isBlank() -> SearchMessage(
                    Icons.Rounded.Search,
                    stringResource(
                        when {
                            !state.inContents -> R.string.search_prompt
                            ContentSearch.canReadPdf -> R.string.search_contents_prompt
                            else -> R.string.search_contents_prompt_no_pdf
                        }
                    )
                )
                state.isSearching && state.results.isEmpty() -> LoadingIndicator(Modifier.align(Alignment.Center))
                state.results.isEmpty() && state.allResults.isNotEmpty() -> SearchMessage(Icons.Rounded.SearchOff, stringResource(R.string.bigfiles_empty))
                state.results.isEmpty() -> SearchMessage(Icons.Rounded.SearchOff, stringResource(R.string.search_no_results, state.query.trim()))
                else -> FileList(
                    items = state.results,
                    selection = state.selection,
                    state = rememberLazyListState(),
                    contentPadding = PaddingValues(
                        start = readableGutter(), end = readableGutter(), top = Dimens.xs,
                        // Room for the floating selection toolbar over the last rows.
                        bottom = padding.calculateBottomPadding() + 120.dp
                    ),
                    onClick = ::open,
                    onMore = { keyboard?.hide(); actionsFor = it },
                    onSelectionChange = viewModel::setSelection,
                    header = {},
                    subtitle = { state.snippets[it.path] ?: File(it.path).parent.orEmpty() }
                )
            }
            SelectionActions(
                selected = state.results.filter { it.path in state.selection },
                onClear = viewModel::clearSelection,
                onRoute = onOpenFile,
                onOpenArchive = onOpenArchive,
                onOpenFolder = onOpenFolder,
                onChanged = viewModel::refresh,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .offset(y = -FloatingToolbarDefaults.ScreenOffset)
            )
        }
    }

    if (showSort) {
        SortSheet(
            sort = state.sort,
            onSort = viewModel::setSort,
            filter = state.filter,
            onFilter = viewModel::setFilter,
            extensions = remember(state.allResults, state.filter.extensions) { state.allResults.commonExtensions(state.filter.extensions) },
            onDismiss = { showSort = false }
        )
    }
    actionsFor?.let { item ->
        ItemActionSheet(
            item = item,
            allowed = setOf(ItemAction.OPEN, ItemAction.OPEN_WITH, ItemAction.SHARE, ItemAction.SHOW_IN_FOLDER, ItemAction.DELETE),
            onDismiss = { actionsFor = null },
            onAction = { action ->
                actionsFor = null
                when (action) {
                    ItemAction.OPEN -> open(item)
                    ItemAction.OPEN_WITH -> {
                        viewModel.onOpened(item.path)
                        context.openFileWithChooser(item.path, item.size)
                    }
                    ItemAction.SHARE -> context.shareFiles(listOf(item.path))
                    ItemAction.SHOW_IN_FOLDER -> File(item.path).parent?.let(onOpenFolder)
                    ItemAction.DELETE -> deletePaths = listOf(item.path)
                    else -> Unit
                }
            }
        )
    }
    viewerInitialPath?.let { initialPath ->
        MediaViewerDialog(
            items = state.results,
            initialPath = initialPath,
            onDismiss = { viewerInitialPath = null },
            onDelete = { target -> deletePaths = listOf(target.path) }
        )
    }
    deletePaths?.let { paths ->
        DeleteDialog(paths.size, onConfirm = { permanent -> viewModel.delete(paths, permanent); deletePaths = null }, onDismiss = { deletePaths = null })
    }
}

@Composable
private fun SearchMessage(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(Dimens.xxl)
    ) {
        ShapeIcon(
            icon = icon,
            shape = MaterialShapes.Cookie9Sided,
            container = MaterialTheme.colorScheme.secondaryContainer,
            content = MaterialTheme.colorScheme.onSecondaryContainer,
            size = 96.dp,
            iconSize = 40.dp
        )
        Spacer(Modifier.height(Dimens.lg))
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
