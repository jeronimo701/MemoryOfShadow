package com.govorun.echo.recognition

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/** Only explicitly known, signature-matched local companions may receive note audio. */
internal object ShadowRecognitionProvider {
    const val PACKAGE = "ru.nanospora.evashadow"
    const val SERVICE_ACTION = "ru.nanospora.evashadow.notebook.RECOGNITION"
    private const val PREFS = "shadow_note_provider"
    private const val CHOICE = "choice"

    enum class Choice { AUTO, FIRST, SECOND }
    enum class Availability { READY, MISSING, INCOMPATIBLE }

    internal enum class Companion(val packageId: String) {
        FIRST(PACKAGE),
        SECOND("ru.nanospora.evashadow2");
        val component get() = ComponentName(packageId, "$packageId.NoteRecognitionService")
        val permission get() = "$packageId.permission.NOTE_RECOGNITION"
        fun intent() = Intent("$packageId.notebook.RECOGNITION").setComponent(component)
    }

    fun choice(context: Context): Choice =
        runCatching { Choice.valueOf(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CHOICE, Choice.AUTO.name)!!) }
            .getOrDefault(Choice.AUTO)

    fun choose(context: Context, choice: Choice) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CHOICE, choice.name).apply()
    }

    private fun candidates(choice: Choice) = when (choice) {
        Choice.AUTO -> listOf(Companion.FIRST, Companion.SECOND)
        Choice.FIRST -> listOf(Companion.FIRST)
        Choice.SECOND -> listOf(Companion.SECOND)
    }

    private fun present(context: Context, candidate: Companion): Boolean =
        runCatching { context.packageManager.getApplicationInfo(candidate.packageId, 0).enabled }.getOrDefault(false)

    fun isPresent(context: Context): Boolean = candidates(choice(context)).any { present(context, it) }

    fun installedVersion(context: Context): String? =
        resolve(context)?.let { candidate ->
            runCatching { context.packageManager.getPackageInfo(candidate.packageId, 0).versionName }.getOrNull()
        }

    fun resolve(context: Context, choice: Choice = choice(context)): Companion? =
        candidates(choice).firstOrNull { candidate ->
            if (!present(context, candidate)) return@firstOrNull false
            runCatching {
                val pm = context.packageManager
                if (pm.checkSignatures(context.packageName, candidate.packageId) != PackageManager.SIGNATURE_MATCH) return@runCatching false
                val info = pm.getServiceInfo(candidate.component, 0)
                val permission = pm.getPermissionInfo(candidate.permission, 0)
                info.enabled && info.applicationInfo.enabled && info.exported &&
                    info.permission == candidate.permission && permission.packageName == candidate.packageId &&
                    (permission.protection and android.content.pm.PermissionInfo.PROTECTION_MASK_BASE) == android.content.pm.PermissionInfo.PROTECTION_SIGNATURE &&
                    context.checkSelfPermission(candidate.permission) == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
        }

    fun availability(context: Context, choice: Choice): Availability = when {
        resolve(context, choice) != null -> Availability.READY
        candidates(choice).any { present(context, it) } -> Availability.INCOMPATIBLE
        else -> Availability.MISSING
    }

    fun open(context: Context): Boolean = runCatching {
        val candidate = resolve(context) ?: candidates(choice(context)).firstOrNull {
            present(context, it) && context.packageManager.checkSignatures(context.packageName, it.packageId) == PackageManager.SIGNATURE_MATCH
        } ?: return@runCatching false
        val intent = context.packageManager.getLaunchIntentForPackage(candidate.packageId) ?: return@runCatching false
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
