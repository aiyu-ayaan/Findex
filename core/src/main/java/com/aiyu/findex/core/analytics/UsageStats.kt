package com.aiyu.findex.core.analytics

import android.content.Context
import com.aiyu.findex.core.settings.SettingsRepository
import com.google.firebase.analytics.FirebaseAnalytics
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aiyuayaan.dwell.Dwell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts Dwell and keeps its consent, and Firebase Analytics, in line with Settings, "Usage statistics" (on by default).
 * Crash reports (Firebase Crashlytics) do not follow this setting.
 * Dwell reads `assets/dwell-services.json`; a build without that file records and sends nothing.
 */
@Singleton
class UsageStats @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository
) {
    /** Main thread, from Application.onCreate: Dwell asks to be started there. */
    fun start() {
        Dwell.start(context)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            settings.settings.map { it.analytics }.distinctUntilChanged().collect { on ->
                FirebaseAnalytics.getInstance(context).setAnalyticsCollectionEnabled(on)
                tell(on)
            }
        }
    }

    /** Dwell wants the answer only when it changes, not at each start. Not backed up: a new phone tells it again. */
    private fun tell(on: Boolean) {
        // Without the connect file the call goes nowhere and must not count as told.
        if (context.assets.list("")?.contains("dwell-services.json") != true) return
        val told = File(context.noBackupFilesDir, "dwell_consent")
        if (told.exists() && told.readText() == on.toString()) return
        Dwell.setConsent(on)
        told.writeText(on.toString())
    }
}
