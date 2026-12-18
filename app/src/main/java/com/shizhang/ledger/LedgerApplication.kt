package com.shizhang.ledger

import android.app.Application
import com.shizhang.ledger.data.local.LedgerDatabase
import com.shizhang.ledger.data.repository.RoomLedgerRepository
import com.shizhang.ledger.service.CaptureRuntime
import com.shizhang.ledger.worker.LedgerMaintenanceWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LedgerApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        applicationScope.launch {
            container.repository.ensureDefaults(System.currentTimeMillis())
        }
        val maintenance = PeriodicWorkRequestBuilder<LedgerMaintenanceWorker>(24, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "ledger_maintenance",
            ExistingPeriodicWorkPolicy.KEEP,
            maintenance,
        )
    }
}

class AppContainer(application: Application) {
    val database: LedgerDatabase = LedgerDatabase.open(application)
    val repository: RoomLedgerRepository = RoomLedgerRepository(database)
    val captureRuntime = CaptureRuntime()
}
