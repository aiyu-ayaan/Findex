package com.aiyu.findex.ui.components

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.text.format.Formatter
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.aiyu.findex.ui.R
import io.github.aiyuayaan.dwell.Dwell
import io.github.aiyuayaan.dwell.feedback.DwellFeedbackDialog
import io.github.aiyuayaan.dwell.feedback.FeedbackDraft
import io.github.aiyuayaan.dwell.feedback.FeedbackOptions
import io.github.aiyuayaan.dwell.feedback.FeedbackTexts

/** The feedback form. What the user writes is sent with [deviceDetails], and the form says so. */
@Composable
fun FeedbackDialog(
    onDismiss: () -> Unit,
    onSent: (FeedbackDraft) -> Unit,
    options: FeedbackOptions = FeedbackOptions(),
    texts: FeedbackTexts = FeedbackTexts.defaults()
) {
    val context = LocalContext.current
    val details = remember { deviceDetails(context) }
    DwellFeedbackDialog(
        onDismiss = onDismiss,
        options = options,
        texts = texts,
        footer = {
            Text(
                stringResource(R.string.feedback_device_note, details),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        onSent = onSent,
        send = { kind, score, message -> Dwell.feedback(kind, score, withDetails(message, details)) }
    )
}

private const val MESSAGE_LIMIT = 5_000 // Dwell refuses longer ones

/** The user's own words come first: when both do not fit, the details stay out. */
internal fun withDetails(message: String?, details: String): String {
    val text = message.orEmpty().trim()
    val full = if (text.isEmpty()) "[$details]" else "$text\n\n[$details]"
    return if (full.length <= MESSAGE_LIMIT) full else text
}

/** Technical facts that a bug report needs. Nothing that identifies the person or the phone. Not translated: the developer reads it. */
private fun deviceDetails(context: Context): String {
    val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    val free = runCatching { Formatter.formatShortFileSize(context, Environment.getExternalStorageDirectory().usableSpace) }.getOrNull()
    return listOfNotNull(
        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "${Build.MANUFACTURER} ${Build.MODEL}",
        Build.SUPPORTED_ABIS.firstOrNull(),
        "RAM ${Formatter.formatShortFileSize(context, memory.totalMem)}",
        free?.let { "free storage $it" },
        context.resources.configuration.locales[0].toLanguageTag()
    ).joinToString(", ")
}
