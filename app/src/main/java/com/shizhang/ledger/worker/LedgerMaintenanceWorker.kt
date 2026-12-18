package com.shizhang.ledger.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.shizhang.ledger.LedgerApplication
import com.shizhang.ledger.domain.model.CaptureIssueType

class LedgerMaintenanceWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val application = applicationContext as? LedgerApplication ?: return Result.failure()
        return try {
            val container = application.container
            val now = System.currentTimeMillis()
            val problems = container.repository.integrityProblems()
            if (problems.isNotEmpty()) {
                container.repository.recordIssue(
                    channel = null,
                    packageName = application.packageName,
                    type = CaptureIssueType.DATA_INTEGRITY,
                    code = problems.joinToString("；").take(160),
                    now = now,
                )
            }
            container.database.ledgerDao()
                .deleteAcknowledgedIssues(now - 30L * 24L * 60L * 60L * 1000L)
            Result.success()
        } catch (_: Exception) {
            // WorkManager will retry with backoff. Core writes are still protected by Room transactions.
            Result.retry()
        }
    }
}
