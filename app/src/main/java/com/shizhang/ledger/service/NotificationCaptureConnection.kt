package com.shizhang.ledger.service

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

enum class ReconnectRequestResult {
    NOT_AUTHORIZED,
    REQUESTED,
    FAILED,
}

/**
 * Asks Android to bind the already-authorized listener again.
 *
 * Updating an app or an OEM reclaiming its process can leave notification access granted even
 * though the service is no longer connected. Android exposes requestRebind for exactly this
 * state. It is a request, not a guarantee: the system may still reject or later drop the binding.
 */
object NotificationCaptureConnection {
    fun listenerComponent(context: Context): ComponentName =
        ComponentName(context, PaymentNotificationListenerService::class.java)

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun requestReconnect(context: Context): ReconnectRequestResult {
        if (!hasAccess(context)) return ReconnectRequestResult.NOT_AUTHORIZED
        return try {
            NotificationListenerService.requestRebind(listenerComponent(context))
            ReconnectRequestResult.REQUESTED
        } catch (_: SecurityException) {
            ReconnectRequestResult.FAILED
        } catch (_: RuntimeException) {
            ReconnectRequestResult.FAILED
        }
    }
}
