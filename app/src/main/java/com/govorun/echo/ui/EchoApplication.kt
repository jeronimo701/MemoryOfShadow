package com.govorun.echo.ui

import android.app.Application
import com.govorun.echo.NetworkPolicy
import com.govorun.echo.backup.BackupFolder
import com.govorun.echo.smart.FairQueue
import com.govorun.echo.smart.GovorunSmart
import com.govorun.echo.smart.Smart
import com.govorun.echo.web.ComputerSession
import kotlinx.coroutines.*

class EchoApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onCreate() {
        super.onCreate()
        com.govorun.echo.record.TilePresentation.show = TileCaptureDialog::show
        NetworkPolicy.initialize(this)
        scope.launch {
            NetworkPolicy.changes.collect {
                BackupFolder.networkAvailable(this@EchoApplication)
            }
        }
    }
}
