package com.govorun.echo.recognition

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.govorun.echo.BuildConfig
import java.security.MessageDigest

/** Finds the installed Govorun and checks that it is signed by the real owner. */
internal object GovorunProvider {
    const val SERVICE_ACTION = "com.govorun.api.RECOGNITION_SERVICE"
    const val SMART_ACTION = "com.govorun.api.smart.v1.BIND"
    const val PACKAGE = "com.govorun.lite"
    private const val DEBUG_PACKAGE = "com.govorun.lite.debug"
    private const val PRODUCTION_SIGNER = "190e293847873495c5b79d203650bae2b9f7c90ba1a27648fa203ab88cff6d42"

    fun installedVersion(context: Context): String? = null

    fun requiresUpdate(version: String?): Boolean {
        val parts = version?.split('.') ?: return false
        val major = parts.getOrNull(0)?.toIntOrNull() ?: return false
        val minor = parts.getOrNull(1)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: return false
        val patch = parts.getOrNull(2)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
        return major < 2 || major == 2 && (minor < 1 || minor == 1 && patch < 1)
    }

    // Legacy integration is disabled in the local-only fork.
    fun resolve(context: Context, action: String = SERVICE_ACTION): ComponentName? = null
}
