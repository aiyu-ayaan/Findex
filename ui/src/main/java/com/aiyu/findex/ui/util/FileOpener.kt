package com.aiyu.findex.ui.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.aiyu.findex.core.network.SmbContentProvider
import com.aiyu.findex.core.network.SmbPath
import com.aiyu.findex.ui.R
import java.io.File

/** Returns a content:// URI for a local file (via FileProvider) or SMB file (via SmbContentProvider). */
fun Context.contentUriFor(path: String, size: Long = -1L): Uri {
    SmbPath.parse(path)?.let { (serverId, inner) ->
        return SmbContentProvider.uriFor(this, serverId, inner, size)
    }
    return FileProvider.getUriForFile(this, "$packageName.fileprovider", File(path))
}

/** Opens a local or network file in the default app (streaming over SMB when remote). @return false when no app can handle it. */
fun Context.openFile(path: String, size: Long = -1L): Boolean {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(contentUriFor(path, size), SmbContentProvider.mimeTypeForName(path))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        startActivity(if (intent.type == APK_TYPE) installIntent(intent) else intent)
        true
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, R.string.error_no_app, Toast.LENGTH_SHORT).show()
        false
    }
}

private const val APK_TYPE = "application/vnd.android.package-archive"

internal enum class ApkOpen { SYSTEM, DEFAULT_APP, CHOOSER }

/**
 * [default] is what the system would start, [handlers] maps every app that opens APKs to "is a system app".
 * A [default] outside [handlers] is the system's own "Open with" dialog.
 */
internal fun apkOpen(default: String?, handlers: Map<String, Boolean>): ApkOpen = when {
    default == null || default !in handlers -> ApkOpen.SYSTEM
    handlers[default] == false -> ApkOpen.DEFAULT_APP
    handlers.values.any { system -> !system } -> ApkOpen.CHOOSER
    else -> ApkOpen.SYSTEM
}

/** Some systems (HarmonyOS) send every APK to their own installer. Name the user's default app, or ask when another installer is there. */
private fun Context.installIntent(view: Intent): Intent {
    val default = packageManager.resolveActivity(view, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
    val handlers = packageManager.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY)
        .associate { it.activityInfo.packageName to (it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0) }
    return when (apkOpen(default?.packageName, handlers)) {
        ApkOpen.SYSTEM -> view
        ApkOpen.DEFAULT_APP -> Intent(view).setClassName(default!!.packageName, default.name)
        ApkOpen.CHOOSER -> Intent.createChooser(view, getString(R.string.action_open_in_another_app)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** Opens the system app chooser so the user can pick another app to open a local or network file. */
fun Context.openFileWithChooser(path: String, size: Long = -1L): Boolean {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(contentUriFor(path, size), SmbContentProvider.mimeTypeForName(path))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val chooser = Intent.createChooser(intent, getString(R.string.action_open_in_another_app))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        startActivity(chooser)
        true
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, R.string.error_no_app, Toast.LENGTH_SHORT).show()
        false
    }
}

fun Context.shareFiles(paths: List<String>) {
    val valid = paths.filter { SmbPath.parse(it) != null || File(it).isFile }
    if (valid.isEmpty()) return
    val uris = ArrayList(valid.map { contentUriFor(it) })
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND)
            .putExtra(Intent.EXTRA_STREAM, uris.first())
            .setType(SmbContentProvider.mimeTypeForName(valid.first()))
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .setType("*/*")
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
