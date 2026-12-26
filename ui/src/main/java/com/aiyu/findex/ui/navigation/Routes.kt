package com.aiyu.findex.ui.navigation

import kotlinx.serialization.Serializable

@Serializable object OnboardingRoute
@Serializable object HomeRoute
/** [path] opens or focuses a tab there; null resumes the open tabs. */
@Serializable data class ExplorerRoute(val path: String? = null)
@Serializable data class CategoryRoute(val category: String)
@Serializable object AnalyzerRoute
@Serializable object AppSizesRoute
@Serializable object CleanerRoute
@Serializable object CleanerHubRoute
@Serializable object WhatsAppRoute
@Serializable object SettingsRoute
@Serializable object RecycleBinRoute
@Serializable object TabsRoute
@Serializable object SearchRoute
@Serializable object DuplicatesRoute
/** Browses the contents of the archive at [path] without extracting it. */
@Serializable data class ArchiveRoute(val path: String)
@Serializable object NetworkRoute
@Serializable object ShareRoute
@Serializable object FolderSyncRoute
/** Rules page of a sync job: [jobId] 0 is a new job, prefilled with [source] when given. */
@Serializable data class FolderSyncEditRoute(val jobId: Long = 0, val source: String? = null)
@Serializable object AboutRoute
@Serializable object AcknowledgementsRoute
@Serializable object UpdatesRoute
@Serializable object LanguageRoute

// Next features (see development/docs/NEXT_FEATURES_DESIGN.md §0.4). Path lists travel via SelectionHandoff tokens.
@Serializable data class BatchRenameRoute(val token: String)
/** [importToken] set: unlock, then confirm and import the handed-off paths. */
@Serializable data class VaultRoute(val importToken: String? = null)
@Serializable object LargeFilesRoute
/** Dialog destination. */
@Serializable data class ImageCompressRoute(val token: String)
@Serializable data class TextViewerRoute(val path: String)
@Serializable data class PdfViewerRoute(val path: String)
/** Word, Excel and PowerPoint files, read only. */
@Serializable data class DocumentViewerRoute(val path: String)
/** Plays [path] with its folder, or playlist [playlistId] when set, as the queue. Neither: shows what is already playing. */
@Serializable data class AudioPlayerRoute(val path: String? = null, val playlistId: Long = 0)
@Serializable object PlaylistsRoute
@Serializable data class PlaylistRoute(val id: Long)
@Serializable object FavoritesRoute
@Serializable data class TaggedFilesRoute(val tagId: Long)
@Serializable object RecentChangesRoute
@Serializable object TelegramRoute
@Serializable object InstagramRoute
@Serializable object AppCleanerRoute
/** [path] opens the first pane there; null starts on primary storage. */
@Serializable data class DualPaneRoute(val path: String? = null)
