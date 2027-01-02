package com.aiyu.findex.core.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aiyu.findex.core.model.AppSettings
import com.aiyu.findex.core.model.SharePermission
import com.aiyu.findex.core.model.SortBy
import com.aiyu.findex.core.model.SortSpec
import com.aiyu.findex.core.model.ThemeMode
import com.aiyu.findex.core.update.UpdateChannel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "settings")

/** App configuration only. Records and lists belong in the Room database. */
@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val amoled = booleanPreferencesKey("amoled")
        val showHidden = booleanPreferencesKey("show_hidden")
        val gridView = booleanPreferencesKey("grid_view")
        val deletePermanently = booleanPreferencesKey("delete_permanently")
        val sortBy = stringPreferencesKey("sort_by")
        val sortAscending = booleanPreferencesKey("sort_ascending")
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val autoUpdate = booleanPreferencesKey("auto_update")
        val updateChannel = stringPreferencesKey("update_channel")
        val lastNotifiedUpdateVersion = stringPreferencesKey("last_notified_update_version")
        val dismissedUpdateVersion = stringPreferencesKey("dismissed_update_version")
        val storageHistory = booleanPreferencesKey("storage_history")
        val textWrap = booleanPreferencesKey("text_wrap")
        val analytics = booleanPreferencesKey("analytics")
        val ratingSince = longPreferencesKey("rating_since")
        val opens = intPreferencesKey("opens")
        val ratingAsks = intPreferencesKey("rating_asks")
        val rated = booleanPreferencesKey("rated")
        val homeHidden = stringSetPreferencesKey("home_hidden")
        val homeOrder = stringPreferencesKey("home_order")
        val tabBrowsing = booleanPreferencesKey("tab_browsing")
        val photoNames = booleanPreferencesKey("photo_names")
        val builtInViewers = booleanPreferencesKey("built_in_viewers")
        val cleanupReminder = booleanPreferencesKey("cleanup_reminder")
        val vaultAutoLockMinutes = intPreferencesKey("vault_auto_lock_minutes")
        val shareAccess = stringSetPreferencesKey("share_access")
        val shareIdleMinutes = intPreferencesKey("share_idle_minutes")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            themeMode = p[Keys.themeMode].toEnum(ThemeMode.SYSTEM),
            dynamicColor = p[Keys.dynamicColor] ?: true,
            amoled = p[Keys.amoled] ?: false,
            showHidden = p[Keys.showHidden] ?: false,
            gridView = p[Keys.gridView] ?: false,
            deletePermanently = p[Keys.deletePermanently] ?: false,
            sort = SortSpec(p[Keys.sortBy].toEnum(SortBy.NAME), p[Keys.sortAscending] ?: true),
            onboardingDone = p[Keys.onboardingDone] ?: false,
            autoUpdate = p[Keys.autoUpdate] ?: true,
            updateChannel = p[Keys.updateChannel]?.let { n -> UpdateChannel.entries.firstOrNull { it.name == n } },
            storageHistory = p[Keys.storageHistory] ?: true,
            textWrap = p[Keys.textWrap] ?: true,
            analytics = p[Keys.analytics] ?: true,
            ratingSince = p[Keys.ratingSince] ?: 0,
            opens = p[Keys.opens] ?: 0,
            ratingAsks = p[Keys.ratingAsks] ?: 0,
            rated = p[Keys.rated] ?: false,
            homeHidden = p[Keys.homeHidden].orEmpty(),
            homeOrder = p[Keys.homeOrder]?.split(',').orEmpty(),
            tabBrowsing = p[Keys.tabBrowsing] ?: true,
            photoNames = p[Keys.photoNames] ?: true,
            builtInViewers = p[Keys.builtInViewers] ?: true,
            cleanupReminder = p[Keys.cleanupReminder] ?: false,
            vaultAutoLockMinutes = p[Keys.vaultAutoLockMinutes] ?: 1,
            shareAccess = p[Keys.shareAccess]?.mapNotNull { n -> SharePermission.entries.firstOrNull { it.name == n } }?.toSet()
                ?: SharePermission.DEFAULT,
            shareIdleMinutes = p[Keys.shareIdleMinutes] ?: 5
        )
    }

    val lastNotifiedUpdateVersion: Flow<String?> = context.dataStore.data.map { it[Keys.lastNotifiedUpdateVersion] }
    /** The release the user answered "Not now" to; the global dialog stays quiet until a newer one. */
    val dismissedUpdateVersion: Flow<String?> = context.dataStore.data.map { it[Keys.dismissedUpdateVersion] }

    suspend fun setThemeMode(mode: ThemeMode) = edit { it[Keys.themeMode] = mode.name }
    suspend fun setDynamicColor(enabled: Boolean) = edit { it[Keys.dynamicColor] = enabled }
    suspend fun setAmoled(enabled: Boolean) = edit { it[Keys.amoled] = enabled }
    suspend fun setShowHidden(enabled: Boolean) = edit { it[Keys.showHidden] = enabled }
    suspend fun setGridView(enabled: Boolean) = edit { it[Keys.gridView] = enabled }
    suspend fun setDeletePermanently(enabled: Boolean) = edit { it[Keys.deletePermanently] = enabled }
    suspend fun setAutoUpdate(enabled: Boolean) = edit { it[Keys.autoUpdate] = enabled }
    suspend fun setUpdateChannel(channel: UpdateChannel) = edit { it[Keys.updateChannel] = channel.name }
    suspend fun setLastNotifiedUpdateVersion(version: String) = edit { it[Keys.lastNotifiedUpdateVersion] = version }
    /** Null forgets the dismissal, e.g. when the user checks for updates by hand. */
    suspend fun setDismissedUpdateVersion(version: String?) = edit {
        if (version == null) it.remove(Keys.dismissedUpdateVersion) else it[Keys.dismissedUpdateVersion] = version
    }
    suspend fun setStorageHistory(enabled: Boolean) = edit { it[Keys.storageHistory] = enabled }
    suspend fun countOpen(now: Long) = edit {
        if (it[Keys.ratingSince] == null) it[Keys.ratingSince] = now
        it[Keys.opens] = (it[Keys.opens] ?: 0) + 1
    }
    /** The dialog was shown and closed: the wait for the next ask starts again. */
    suspend fun ratingAsked(now: Long) = edit {
        it[Keys.ratingAsks] = (it[Keys.ratingAsks] ?: 0) + 1
        it[Keys.ratingSince] = now
        it[Keys.opens] = 0
    }
    suspend fun setRated() = edit { it[Keys.rated] = true }
    suspend fun setAnalytics(enabled: Boolean) = edit { it[Keys.analytics] = enabled }
    suspend fun setTextWrap(enabled: Boolean) = edit { it[Keys.textWrap] = enabled }
    suspend fun setHomeShown(name: String, shown: Boolean) = edit {
        it[Keys.homeHidden] = it[Keys.homeHidden].orEmpty().let { hidden -> if (shown) hidden - name else hidden + name }
    }
    suspend fun setHomeOrder(names: List<String>) = edit { it[Keys.homeOrder] = names.joinToString(",") }
    suspend fun setTabBrowsing(enabled: Boolean) = edit { it[Keys.tabBrowsing] = enabled }
    suspend fun setPhotoNames(enabled: Boolean) = edit { it[Keys.photoNames] = enabled }
    suspend fun setBuiltInViewers(enabled: Boolean) = edit { it[Keys.builtInViewers] = enabled }
    suspend fun setCleanupReminder(enabled: Boolean) = edit { it[Keys.cleanupReminder] = enabled }
    suspend fun setVaultAutoLockMinutes(minutes: Int) = edit { it[Keys.vaultAutoLockMinutes] = minutes }
    suspend fun setShareAccess(access: Set<SharePermission>) = edit { it[Keys.shareAccess] = access.map { p -> p.name }.toSet() }
    suspend fun setShareIdleMinutes(minutes: Int) = edit { it[Keys.shareIdleMinutes] = minutes }
    suspend fun setOnboardingDone() = edit { it[Keys.onboardingDone] = true }
    suspend fun setSort(sort: SortSpec) = edit {
        it[Keys.sortBy] = sort.by.name
        it[Keys.sortAscending] = sort.ascending
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
        this?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default
}

