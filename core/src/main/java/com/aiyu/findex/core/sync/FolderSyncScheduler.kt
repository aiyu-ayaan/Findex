package com.aiyu.findex.core.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.aiyu.findex.core.db.SyncJobDao
import com.aiyu.findex.core.db.SyncJobEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Saves sync jobs and keeps one unique periodic [FolderSyncWorker] per scheduled job. */
@Singleton
class FolderSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: SyncJobDao
) {
    private val work get() = WorkManager.getInstance(context)

    val jobs: Flow<List<SyncJobEntity>> = dao.observeAll()

    /** Ids of jobs running right now. */
    val running: Flow<Set<Long>> = work.getWorkInfosByTagFlow(TAG).map { infos ->
        infos.filter { it.state == WorkInfo.State.RUNNING }.mapNotNull { info -> info.tags.firstNotNullOfOrNull { it.removePrefix(TAG_JOB).toLongOrNull() } }.toSet()
    }

    suspend fun job(id: Long): SyncJobEntity? = if (id > 0) dao.byId(id) else null

    suspend fun save(job: SyncJobEntity): Long {
        val id = dao.upsert(job).let { if (job.id != 0L) job.id else it }
        schedule(job.copy(id = id))
        return id
    }

    suspend fun delete(id: Long) {
        work.cancelUniqueWork(periodicName(id))
        work.cancelUniqueWork(nowName(id))
        dao.deleteFiles(id)
        dao.delete(id)
    }

    fun runNow(job: SyncJobEntity) {
        val request = OneTimeWorkRequestBuilder<FolderSyncWorker>()
            .setInputData(workDataOf(FolderSyncWorker.KEY_JOB_ID to job.id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(TAG).addTag(TAG_JOB + job.id)
            .build()
        work.enqueueUniqueWork(nowName(job.id), ExistingWorkPolicy.KEEP, request)
    }

    private fun schedule(job: SyncJobEntity) {
        if (job.intervalHours <= 0) {
            work.cancelUniqueWork(periodicName(job.id))
            return
        }
        val request = PeriodicWorkRequestBuilder<FolderSyncWorker>(job.intervalHours.toLong(), TimeUnit.HOURS)
            .setInputData(workDataOf(FolderSyncWorker.KEY_JOB_ID to job.id))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (job.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .setRequiresCharging(job.chargingOnly)
                    .build()
            )
            .addTag(TAG).addTag(TAG_JOB + job.id)
            .build()
        work.enqueueUniquePeriodicWork(periodicName(job.id), ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private fun periodicName(id: Long) = "folder_sync_$id"
    private fun nowName(id: Long) = "folder_sync_now_$id"

    companion object {
        private const val TAG = "folder_sync"
        private const val TAG_JOB = "folder_sync_job_"
    }
}
