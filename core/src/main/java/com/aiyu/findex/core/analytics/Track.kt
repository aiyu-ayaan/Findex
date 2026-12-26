package com.aiyu.findex.core.analytics

import com.aiyu.findex.core.model.FileOperation
import io.github.aiyuayaan.dwell.Dwell

/**
 * Every Dwell event and field, in one place; each one is described in the Dwell admin app. Only app usage goes out:
 * never file names, paths, contents, server addresses or anything the user typed. Nothing is recorded without
 * consent ([UsageStats]).
 */
object Track {
    /** [route] is a navigation route pattern; only the screen's own name is sent, never an argument. */
    fun screen(route: String) = send("screen_viewed", "screen" to screenName(route))

    fun operation(operation: FileOperation) = send("file_operation", "type" to nameOf(operation))

    internal fun screenName(route: String) =
        route.substringBefore('/').substringBefore('?').substringAfterLast('.').removeSuffix("Route")

    // Written out: class names are not kept in the released app.
    private fun nameOf(operation: FileOperation) = when (operation) {
        is FileOperation.Copy -> "copy"
        is FileOperation.Move -> "move"
        is FileOperation.Delete -> "delete"
        is FileOperation.Trash -> "trash"
        is FileOperation.Restore -> "restore"
        is FileOperation.Compress -> "compress"
        is FileOperation.Extract -> "extract"
        is FileOperation.Clean -> "clean"
        is FileOperation.BatchRename -> "batch_rename"
        is FileOperation.ImageTransform -> "image_compress"
        is FileOperation.VaultImport -> "vault_add"
        is FileOperation.VaultExport -> "vault_export"
        is FileOperation.VaultDelete -> "vault_delete"
    }

    private fun send(name: String, field: Pair<String, Any>) = Dwell.track(name, mapOf(field))
}
