package com.shizhang.ledger.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.shizhang.ledger.LedgerApplication
import com.shizhang.ledger.domain.model.CaptureIssueType
import com.shizhang.ledger.domain.model.ParseOutcome
import com.shizhang.ledger.parser.NotificationSnapshot
import com.shizhang.ledger.parser.PaymentParserRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class PaymentNotificationListenerService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registry = PaymentParserRegistry()

    private val app: LedgerApplication
        get() = application as LedgerApplication

    override fun onListenerConnected() {
        super.onListenerConnected()
        app.container.captureRuntime.update {
            it.copy(connected = true, lastMessage = "通知监听已连接；只处理微信和支付宝的支付通知")
        }
    }

    override fun onListenerDisconnected() {
        app.container.captureRuntime.update {
            it.copy(connected = false, lastMessage = "系统已断开通知监听；拾账无法捕获断开期间的通知")
        }
        super.onListenerDisconnected()
        scope.launch {
            // A disconnect is also delivered during an update, when this coroutine is cancelled.
            // For transient system/process disconnects, ask for one fresh binding after teardown.
            delay(1_500)
            NotificationCaptureConnection.requestReconnect(applicationContext)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val packageName = sbn.packageName ?: return
        val channel = registry.channelForPackage(packageName) ?: return
        val snapshot = NotificationSnapshot(
            packageName = packageName,
            notificationKey = sbn.key ?: "",
            title = notification.text(Notification.EXTRA_TITLE),
            text = notification.text(Notification.EXTRA_TEXT),
            bigText = notification.text(Notification.EXTRA_BIG_TEXT),
            subText = notification.text(Notification.EXTRA_SUB_TEXT),
            textLines = notification.extras
                ?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.map { it.toString() }
                .orEmpty(),
            postedAt = sbn.postTime.takeIf { it > 0 } ?: System.currentTimeMillis(),
        )
        scope.launch {
            val container = app.container
            val settings = container.repository.observeSettings().first()
            if (settings?.captureEnabled != true) return@launch
            val now = System.currentTimeMillis()
            when (val outcome = registry.parse(snapshot)) {
                null -> Unit
                is ParseOutcome.Transaction -> {
                    val result = container.repository.capture(outcome.value, now)
                    container.captureRuntime.update {
                        it.copy(
                            lastCaptureAt = now,
                            lastMessage = when (result) {
                                com.shizhang.ledger.domain.repository.CaptureWriteResult.INSERTED ->
                                    "已捕获一笔支付通知，等待你确认"
                                com.shizhang.ledger.domain.repository.CaptureWriteResult.COALESCED ->
                                    "已合并同一通知的重复更新"
                                com.shizhang.ledger.domain.repository.CaptureWriteResult.SUPPRESSED ->
                                    "同一通知已处理，未重复添加"
                            },
                        )
                    }
                }
                is ParseOutcome.Failed -> {
                    container.repository.recordIssue(
                        channel = outcome.channel,
                        packageName = outcome.packageName,
                        type = outcome.type,
                        code = outcome.issue,
                        now = now,
                    )
                    container.captureRuntime.update { it.copy(lastMessage = outcome.issue) }
                }
            }
        }
    }

    override fun onDestroy() {
        app.container.captureRuntime.update { it.copy(connected = false) }
        scope.cancel()
        super.onDestroy()
    }

    private fun Notification.text(key: String): String =
        extras?.getCharSequence(key)?.toString().orEmpty()
}
