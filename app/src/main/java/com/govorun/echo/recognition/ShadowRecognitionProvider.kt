package com.govorun.echo.recognition

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/** Only the two known, same-signature local Shadow companions. */
internal object ShadowRecognitionProvider {
    private data class Provider(val pkg: String) {
        val permission = "$pkg.permission.NOTE_RECOGNITION"
        val action = "$pkg.notebook.RECOGNITION"
        val component = ComponentName(pkg, "$pkg.NoteRecognitionService")
    }
    // Keep a working first generation as the default for existing notebook installs.
    private val providers = listOf(Provider("ru.nanospora.evashadow"), Provider("ru.nanospora.evashadow2"))

    enum class Engine { AUTO, FIRST, SECOND }
    const val SETTING = "transcription_provider"
    fun preferences(context: Context) = context.getSharedPreferences("shadow_recognition", Context.MODE_PRIVATE)
    fun selection(context: Context): Engine = runCatching {
        Engine.valueOf(preferences(context).getString(SETTING, "AUTO") ?: "AUTO")
    }.getOrDefault(Engine.AUTO)
    fun select(context: Context, engine: Engine) {
        preferences(context).edit().putString(SETTING, engine.name).apply()
    }
    private fun candidates(context: Context) = when (selection(context)) {
        Engine.AUTO -> providers
        Engine.FIRST -> listOf(providers[0])
        Engine.SECOND -> listOf(providers[1])
    }

    fun isPresent(context: Context): Boolean = candidates(context).any { version(context, it) != null }

    fun installedVersion(context: Context): String? =
        resolve(context)?.let { found -> providers.firstOrNull { it.component == found } }
            ?.let { version(context, it) }
            ?: candidates(context).firstNotNullOfOrNull { if (trusted(context, it)) version(context, it) else null }

    private fun version(context: Context, provider: Provider): String? =
        runCatching { context.packageManager.getPackageInfo(provider.pkg, 0).versionName }.getOrNull()

    fun resolve(context: Context): ComponentName? = candidates(context).firstNotNullOfOrNull { provider ->
        if (!trusted(context, provider) || context.checkSelfPermission(provider.permission) != PackageManager.PERMISSION_GRANTED)
            return@firstNotNullOfOrNull null
        runCatching {
            val info = context.packageManager.getServiceInfo(provider.component, 0)
            provider.component.takeIf { info.enabled && info.exported && info.permission == provider.permission }
        }.getOrNull()
    }

    fun bindIntent(component: ComponentName): Intent =
        Intent(providers.first { it.component == component }.action).setComponent(component)

    fun open(context: Context): Boolean = runCatching {
        val pkg = resolve(context)?.packageName
            ?: candidates(context).firstOrNull { trusted(context, it) }?.pkg ?: return@runCatching false
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return@runCatching false
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    private fun trusted(context: Context, provider: Provider): Boolean =
        context.packageManager.checkSignatures(context.packageName, provider.pkg) == PackageManager.SIGNATURE_MATCH
}
