package com.shizhang.ledger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shizhang.ledger.domain.repository.LedgerRepository
import com.shizhang.ledger.data.backup.BackupManager
import com.shizhang.ledger.data.backup.LegacyBackupImporter
import com.shizhang.ledger.presentation.LedgerViewModel
import com.shizhang.ledger.presentation.navigation.LedgerApp
import com.shizhang.ledger.presentation.theme.LedgerTheme
import com.shizhang.ledger.service.CaptureRuntime
import com.shizhang.ledger.service.NotificationCaptureConnection

class MainActivity : ComponentActivity() {
    private val viewModel: LedgerViewModel by viewModels {
        val container = (application as LedgerApplication).container
        LedgerViewModelFactory(
            repository = container.repository,
            backupManager = BackupManager(this, container.database),
            legacyBackupImporter = LegacyBackupImporter(this, container.database),
            captureRuntime = container.captureRuntime,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
            LedgerTheme(snapshot.settings.themeMode) {
                LedgerApp(snapshot, viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Avoid cycling a healthy binding on every resume. If an overlay update or force-stop
        // left access granted without a live listener, restore only the binding, not permission.
        val app = application as LedgerApplication
        if (!app.container.captureRuntime.state.value.connected) {
            NotificationCaptureConnection.requestReconnect(this)
        }
    }
}

private class LedgerViewModelFactory(
    private val repository: LedgerRepository,
    private val backupManager: BackupManager,
    private val legacyBackupImporter: LegacyBackupImporter,
    private val captureRuntime: CaptureRuntime,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(LedgerViewModel::class.java))
        return LedgerViewModel(repository, backupManager, legacyBackupImporter, captureRuntime) as T
    }
}
