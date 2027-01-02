package com.aiyu.findex.ui.home

import com.aiyu.findex.core.model.ActiveOperation
import com.aiyu.findex.core.model.Bookmark
import com.aiyu.findex.core.model.CategoryStat
import com.aiyu.findex.core.model.FileCategory
import com.aiyu.findex.core.model.RecentFile
import com.aiyu.findex.core.model.StorageDrive
import com.aiyu.findex.core.network.NetworkServer
import com.aiyu.findex.core.network.NetworkStatus

data class HomeUiState(
    val drives: List<StorageDrive> = emptyList(),
    /** Saved SMB shares; the Network tab only shows when there is at least one. */
    val networkDrives: List<NetworkServer> = emptyList(),
    /** Last probe per server id; missing means not probed yet. */
    val networkStatus: Map<Long, NetworkStatus> = emptyMap(),
    val categoryStats: Map<FileCategory, CategoryStat> = emptyMap(),
    val bookmarks: List<Bookmark> = emptyList(),
    val recentFolders: List<Bookmark> = emptyList(),
    val recents: List<RecentFile> = emptyList(),
    val activeOperation: ActiveOperation? = null,
    /** Names of hidden [FileCategory] and [HomeTool] entries; null until the setting is read. */
    val hidden: Set<String>? = null,
    /** All categories and quick tools, hidden ones too, in the user's order. */
    val categories: List<FileCategory> = FileCategory.entries,
    val tools: List<HomeTool> = HomeTool.entries,
    /** [TAB_DEVICE] or [TAB_NETWORK]. */
    val selectedTabIndex: Int = TAB_DEVICE,
) {
    val hasNetworkDrives: Boolean get() = networkDrives.isNotEmpty()
}

const val TAB_DEVICE = 0
const val TAB_NETWORK = 1
