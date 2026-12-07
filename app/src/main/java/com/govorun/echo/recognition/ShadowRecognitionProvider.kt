package com.govorun.echo.recognition

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** A pinned, local companion. Never discover alternatives or bind implicitly. */
internal object ShadowRecognitionProvider {
    const val PACKAGE = "ru.nanospora.evashadow"
    const val SERVICE_ACTION = "ru.nanospora.evashadow.notebook.RECOGNITION"
    const val PERMISSION = "ru.nanospora.evashadow.permission.NOTE_RECOGNITION"
    private const val CLASS = "ru.nanospora.evashadow.NoteRecognitionService"

    fun isPresent(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess

    fun installedVersion(context: Context): String? =
        runCatching {
            context.packageManager.getPackageInfo(PACKAGE, 0).versionName.takeIf { trusted(context) }
        }.getOrNull()

    fun resolve(context: Context): ComponentName? {
        if (!trusted(context)) return null
        val fixed = ComponentName(PACKAGE, CLASS)
        return runCatching {
            val info = context.packageManager.getServiceInfo(fixed, 0)
            fixed.takeIf { info.enabled && info.exported && info.permission == PERMISSION }
        }.getOrNull()
    }

    fun open(context: Context): Boolean = runCatching {
        if (!trusted(context)) return@runCatching false
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return@runCatching false
        if (context !is android.app.Activity) intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    private fun trusted(context: Context): Boolean =
        context.packageManager.checkSignatures(context.packageName, PACKAGE) == PackageManager.SIGNATURE_MATCH
}
