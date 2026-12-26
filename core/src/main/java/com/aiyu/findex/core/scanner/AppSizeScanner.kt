package com.aiyu.findex.core.scanner

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** [dataBytes] includes the cache. */
data class AppSize(val packageName: String, val label: String, val appBytes: Long, val dataBytes: Long) {
    val bytes: Long get() = appBytes + dataBytes
}

/** How much space each installed app takes. Android only tells apps the user gave usage access. */
@Singleton
class AppSizeScanner @Inject constructor(@ApplicationContext private val context: Context) {

    fun hasAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED || (mode == AppOpsManager.MODE_DEFAULT &&
            context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED)
    }

    /** Largest first; empty without access. */
    suspend fun scan(): List<AppSize> = withContext(Dispatchers.IO) {
        if (!hasAccess()) return@withContext emptyList()
        val pm = context.packageManager
        val stats = context.getSystemService(StorageStatsManager::class.java)
        pm.getInstalledApplications(0).mapNotNull { app ->
            currentCoroutineContext().ensureActive()
            // An app can vanish, or sit on a removed card, between listing and asking.
            val s = runCatching { stats.queryStatsForPackage(app.storageUuid, app.packageName, Process.myUserHandle()) }.getOrNull()
                ?: return@mapNotNull null
            AppSize(app.packageName, app.loadLabel(pm).toString(), s.appBytes, s.dataBytes)
        }.sortedByDescending { it.bytes }
    }
}
