package com.aiyu.findex.core.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.aiyu.findex.core.db.SyncJobDao
import com.aiyu.findex.core.operation.OperationStrings
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface FolderSyncEntryPoint {
    fun syncJobDao(): SyncJobDao
    fun folderSync(): FolderSync
    fun operationStrings(): OperationStrings
}

/**
 * Runs one [com.aiyu.findex.core.db.SyncJobEntity] as a WorkManager foreground (dataSync) worker.
 * Not through `OperationManager`: a periodic worker fires in the background, where Android 12+
 * refuses `startForegroundService`; `setForeground` is the allowed way to run long work there.
 */
class FolderSyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_JOB_ID, -1)
        val ep = EntryPointAccessors.fromApplication(applicationContext, FolderSyncEntryPoint::class.java)
        val dao = ep.syncJobDao()
        val job = dao.byId(id) ?: return Result.success()
        val strings = ep.operationStrings()
        runCatching { setForeground(foregroundInfo(strings, job.name, 0)) }
        var lastShown = 0L
        val outcome = ep.folderSync().run(job) { _, done ->
            val now = System.currentTimeMillis()
            if (now - lastShown > 1_000) {
                lastShown = now
                notificationManager().notify(NOTIFICATION_ID, notification(strings, job.name, done))
            }
        }
        dao.recordRun(job.id, System.currentTimeMillis(), outcome.uploaded, outcome.downloaded, outcome.deleted, outcome.conflicts, outcome.failed, outcome.error)
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val ep = EntryPointAccessors.fromApplication(applicationContext, FolderSyncEntryPoint::class.java)
        val name = ep.syncJobDao().byId(inputData.getLong(KEY_JOB_ID, -1))?.name.orEmpty()
        return foregroundInfo(ep.operationStrings(), name, 0)
    }

    private fun notificationManager() = applicationContext.getSystemService(NotificationManager::class.java)

    private fun notification(strings: OperationStrings, name: String, done: Int) =
        NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(strings.syncTitle(name))
            .setContentText(strings.syncProgress(done))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .build()

    private fun foregroundInfo(strings: OperationStrings, name: String, done: Int): ForegroundInfo {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager().createNotificationChannel(NotificationChannel(CHANNEL_ID, strings.syncChannelName, NotificationManager.IMPORTANCE_LOW))
        }
        val n = notification(strings, name, done)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIFICATION_ID, n)
    }

    companion object {
        const val KEY_JOB_ID = "job_id"
        const val CHANNEL_ID = "findex_folder_sync"
        const val NOTIFICATION_ID = 1005
    }
}
