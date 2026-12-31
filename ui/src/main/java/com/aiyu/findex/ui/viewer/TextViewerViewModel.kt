@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.aiyu.findex.ui.viewer

import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.aiyu.findex.core.settings.SettingsRepository
import com.aiyu.findex.core.viewer.NotTextException
import com.aiyu.findex.core.viewer.ParsedDocument
import com.aiyu.findex.core.viewer.PlainFormats
import com.aiyu.findex.core.viewer.SaveResult
import com.aiyu.findex.core.viewer.TextChunks
import com.aiyu.findex.core.viewer.TextDocument
import com.aiyu.findex.core.viewer.TextDocuments
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.navigation.TextViewerRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

sealed interface TextViewerState {
    data object Loading : TextViewerState
    /** [errorRes] is a string resource id. */
    data class Failed(val errorRes: Int) : TextViewerState
    data class Ready(
        val doc: TextDocument,
        val baseText: String,
        val chunks: TextChunks? = null,
        val conflict: Boolean = false
    ) : TextViewerState
}

internal data class LoadedTextViewer(
    val state: TextViewerState.Ready,
    val preview: ParsedDocument?
)

internal suspend fun loadTextViewer(
    path: String,
    documents: TextDocuments,
    parse: (extension: String, text: String) -> ParsedDocument? = PlainFormats::parse
): LoadedTextViewer {
    val doc = documents.load(path)
    val chunks = if (doc.readOnly) withContext(Dispatchers.Default) { TextChunks(doc.text) } else null
    // Read-only files exceed the single-layout budget, so skip Markdown/CSV block parsing and show chunked text.
    val preview = if (doc.readOnly) null else withContext(Dispatchers.Default) {
        parse(File(path).extension, doc.text)
    }
    return LoadedTextViewer(TextViewerState.Ready(doc, doc.text, chunks = chunks), preview)
}

@HiltViewModel
class TextViewerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val documents: TextDocuments,
    private val settings: SettingsRepository
) : ViewModel() {
    val route: TextViewerRoute = savedStateHandle.toRoute<TextViewerRoute>()

    val editor = TextFieldState()
    private val _state = MutableStateFlow<TextViewerState>(TextViewerState.Loading)
    val state: StateFlow<TextViewerState> = _state.asStateFlow()

    val wrap: StateFlow<Boolean> = settings.settings.map { it.textWrap }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _preview = MutableStateFlow<ParsedDocument?>(null)
    /** The reading view of a CSV or Markdown file; null while the text itself is shown. */
    val preview: StateFlow<ParsedDocument?> = _preview.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            _state.value = try {
                val loaded = loadTextViewer(route.path, documents)
                if (!loaded.state.doc.readOnly) {
                    editor.edit { replace(0, length, loaded.state.doc.text) }
                    editor.undoState.clearHistory()
                }
                _preview.value = loaded.preview
                loaded.state
            } catch (e: NotTextException) {
                TextViewerState.Failed(R.string.viewer_text_not_text)
            } catch (e: Exception) {
                TextViewerState.Failed(R.string.viewer_text_error)
            }
        }
    }

    val hasPreview: Boolean = PlainFormats.parse(File(route.path).extension, "") != null

    private suspend fun parsed(text: String) = withContext(Dispatchers.Default) { PlainFormats.parse(File(route.path).extension, text) }

    fun togglePreview() {
        val doc = (_state.value as? TextViewerState.Ready)?.doc ?: return
        if (doc.readOnly) return
        viewModelScope.launch { _preview.value = if (_preview.value == null) parsed(editor.text.toString()) else null }
    }

    fun toggleWrap() { viewModelScope.launch { settings.setTextWrap(!wrap.value) } }

    fun save(force: Boolean = false, then: () -> Unit = {}) {
        val s = _state.value as? TextViewerState.Ready ?: return
        if (s.doc.readOnly) return
        val text = editor.text.toString()
        viewModelScope.launch {
            when (val r = documents.save(route.path, text, s.doc, force)) {
                SaveResult.Saved -> {
                    val fresh = runCatching { documents.load(route.path) }.getOrNull()
                    // A file that grew past the edit limit stays editable until it is opened again.
                    _state.value = TextViewerState.Ready(fresh?.copy(readOnly = false) ?: s.doc, text)
                    _messages.send(R.string.viewer_text_saved)
                    then()
                }
                SaveResult.Conflict -> _state.update { (it as? TextViewerState.Ready)?.copy(conflict = true) ?: it }
                is SaveResult.Failed -> _messages.send(R.string.viewer_text_error)
            }
        }
    }

    fun dismissConflict() = _state.update { (it as? TextViewerState.Ready)?.copy(conflict = false) ?: it }
}
