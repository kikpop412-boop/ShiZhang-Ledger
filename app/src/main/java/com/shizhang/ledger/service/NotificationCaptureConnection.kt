package com.shizhang.ledger.service

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

enum class ReconnectRequestResult {
    NOT_AUTHORIZED,
    REQUESTED,
    FAILED,
}

/**
 * Re-establishes an already-authorized listener binding.
 *
 * requestRebind only restores a listener that was previously unbound with requestUnbind. A
 * package update or force-stop can leave permission granted without entering that state. Asking
 * for a temporary unbind first preserves the user's notification-access grant but lets the
 * following rebind bind the component again.
 */
object NotificationCaptureConnection {
    fun listenerComponent(context: Context): ComponentName =
        ComponentName(context, PaymentNotificationListenerService::class.java)

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun requestReconnect(context: Context): ReconnectRequestResult {
        if (!hasAccess(context)) return ReconnectRequestResult.NOT_AUTHORIZED
        return try {
            val component = listenerComponent(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // The component-level API became public in Android 14. Older releases expose
                // requestRebind directly and do not require this temporary unbind step.
                NotificationListenerService.requestUnbind(component)
            }
            NotificationListenerService.requestRebind(component)
            ReconnectRequestResult.REQUESTED
        } catch (_: SecurityException) {
            ReconnectRequestResult.FAILED
        } catch (_: RuntimeException) {
            ReconnectRequestResult.FAILED
        }
    }
}
