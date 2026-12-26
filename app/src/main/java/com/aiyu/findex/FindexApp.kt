package com.aiyu.findex

import android.app.Application
import android.content.Context
import com.aiyu.findex.core.analytics.UsageStats
import com.aiyu.findex.core.settings.AppLocale
import com.aiyu.findex.ui.shortcuts.publishAppShortcuts
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class FindexApp : Application() {
    @Inject lateinit var usageStats: UsageStats

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate() {
        super.onCreate()
        usageStats.start()
        publishAppShortcuts()
    }
}
