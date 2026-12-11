package com.govorun.echo.record

import android.app.Activity
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.Intent
import android.os.Bundle
import com.govorun.echo.AppEntry
import com.govorun.echo.CapturePurpose

/** System-invoked, visible voice note. Never reads assist extras or records before unlock. */
class AssistActivity : Activity() {
    private var unlockPending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!permitted()) { finish(); return }
        if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
            unlockPending = true
        } else openRecorder()
    }

    private fun permitted() = intent.action == Intent.ACTION_ASSIST &&
        getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true

    private fun openRecorder() {
        if (permitted() && getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true) {
            val state = RecordingBus.state.value
            val busy = state is RecordingState.Recording || state is RecordingState.Starting
            val entry = AppEntry.recording(this, existingOnly = busy, purpose = CapturePurpose.NOTE)
                .putExtra(AppEntry.WIDGET_RECORDING_EXTRA, true)
                .putExtra(AppEntry.ASSIST_RECORDING_EXTRA, true)
                .putExtra("recording_mode", RecordingService.MODE_NOTE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(entry) }
        }
        finish()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !unlockPending) return
        unlockPending = false
        val keyguard = getSystemService(KeyguardManager::class.java) ?: return finish()
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = openRecorder()
            override fun onDismissCancelled() = finish()
            override fun onDismissError() = finish()
        })
    }
}
