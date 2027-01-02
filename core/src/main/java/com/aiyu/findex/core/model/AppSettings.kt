package com.aiyu.findex.core.model

import com.aiyu.findex.core.update.UpdateChannel

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** What a browser connected to "Share this phone" may do. */
enum class SharePermission {
    /** Photos, videos, audio, documents… sections. */
    MEDIA,
    /** Full folder browser over every storage volume. */
    FILES,
    /** Open, preview and download file contents. */
    DOWNLOAD,
    /** Upload files and create folders. */
    UPLOAD,
    /** Rename, and delete into the recycle bin. */
    MODIFY;

    companion object {
        val DEFAULT = setOf(MEDIA, FILES, DOWNLOAD)
    }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    /** Pure black backgrounds while the app is in dark theme. */
    val amoled: Boolean = false,
    val showHidden: Boolean = false,
    val gridView: Boolean = false,
    /** Delete dialogs start on "Delete permanently" instead of the recycle bin. */
    val deletePermanently: Boolean = false,
    val sort: SortSpec = SortSpec(),
    /** Set once the user leaves onboarding, so a declined notification prompt isn't shown again. */
    val onboardingDone: Boolean = false,
    val autoUpdate: Boolean = true,
    /** Null until chosen: the channel then follows the installed build (see UpdateChannel.forVersion). */
    val updateChannel: UpdateChannel? = null,
    /** Weekly junk scan that notifies when there is a lot to free. Opt-in. */
    val cleanupReminder: Boolean = false,
    /** Daily storage snapshots for the growth graph. */
    val storageHistory: Boolean = true,
    /** Usage statistics through Dwell and Firebase Analytics, not crash reports; feedback is sent only when the user writes it. */
    val analytics: Boolean = true,
    /** When to ask for a rating: time and launches since the first open or the last ask. */
    val ratingSince: Long = 0,
    val opens: Int = 0,
    val ratingAsks: Int = 0,
    val rated: Boolean = false,
    /** Names of the categories and quick tools the user took off Home. */
    val homeHidden: Set<String> = emptySet(),
    /** Names of the categories and quick tools in the user's order; missing ones follow in the default order. */
    val homeOrder: List<String> = emptyList(),
    /** More than one folder open at a time. Off hides every tab control; saved tabs stay. */
    val tabBrowsing: Boolean = true,
    /** Names under the previews in the photo and video grid. */
    val photoNames: Boolean = true,
    /** Open photos, videos, PDF, text and audio in Findex's own viewers; off uses the default app. */
    val builtInViewers: Boolean = true,
    /** Soft wrap in the text viewer. */
    val textWrap: Boolean = true,
    /** Minutes in the background before the vault locks; 0 = as soon as the app leaves. */
    val vaultAutoLockMinutes: Int = 1,
    val shareAccess: Set<SharePermission> = SharePermission.DEFAULT,
    /** Minutes without requests before the share server stops itself; 0 = never. */
    val shareIdleMinutes: Int = 5
)

/** [isImport]: [paths] are `content://` URIs another app shared ("Save to Findex"); pasting saves copies once. */
data class ClipboardContent(val paths: List<String>, val isCut: Boolean, val isImport: Boolean = false)

data class Bookmark(val path: String, val name: String)

data class RecentFile(val path: String, val name: String, val size: Long, val openedAt: Long)

data class TrashItem(
    val id: Long,
    val name: String,
    val originalPath: String,
    val trashPath: String,
    val size: Long,
    val isDirectory: Boolean,
    val deletedAt: Long
)
