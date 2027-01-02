package com.aiyu.findex.core.util

import android.os.FileObserver
import com.aiyu.findex.core.network.SmbPath
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.transform

private const val CHANGES = FileObserver.CREATE or FileObserver.DELETE or FileObserver.MOVED_FROM or
    FileObserver.MOVED_TO or FileObserver.CLOSE_WRITE
private const val SETTLE_MS = 600L

/** Emits when something in the local folder [path] changes, at most every [SETTLE_MS]; servers report nothing. */
fun folderChanges(path: String): Flow<Unit> {
    if (path.isEmpty() || SmbPath.parse(path) != null) return emptyFlow()
    return callbackFlow {
        @Suppress("DEPRECATION") // The File constructor needs Android 10.
        val observer = object : FileObserver(path, CHANGES) {
            override fun onEvent(event: Int, name: String?) { trySend(Unit) }
        }
        observer.startWatching()
        awaitClose { observer.stopWatching() }
    }.conflate().transform {
        // Waits first: many files often arrive at once.
        delay(SETTLE_MS)
        emit(Unit)
    }
}
