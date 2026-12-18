package com.shizhang.ledger.presentation.navigation

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.shizhang.ledger.domain.model.PendingStatus
import com.shizhang.ledger.presentation.LedgerSnapshot
import com.shizhang.ledger.presentation.LedgerViewModel
import com.shizhang.ledger.presentation.screens.BillsScreen
import com.shizhang.ledger.presentation.screens.CyclesScreen
import com.shizhang.ledger.presentation.screens.HomeScreen
import com.shizhang.ledger.presentation.screens.PendingScreen
import com.shizhang.ledger.presentation.screens.SettingsScreen
import com.shizhang.ledger.presentation.screens.StatsScreen
import com.shizhang.ledger.service.NotificationCaptureConnection
import com.shizhang.ledger.service.ReconnectRequestResult

private const val HOME = "home"
private const val BILLS = "bills"
private const val PENDING = "pending"
private const val STATS = "stats"
private const val CYCLES = "cycles"
private const val SETTINGS = "settings"

private data class MainDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val destinations = listOf(
    MainDestination(HOME, "首页", Icons.Outlined.Home),
    MainDestination(BILLS, "账单", Icons.Outlined.ReceiptLong),
    MainDestination(PENDING, "待确认", Icons.Outlined.Notifications),
    MainDestination(STATS, "统计", Icons.Outlined.BarChart),
)

@Composable
fun LedgerApp(snapshot: LedgerSnapshot, viewModel: LedgerViewModel) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: HOME
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var notificationAccess by remember {
        mutableStateOf(NotificationCaptureConnection.hasAccess(context))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationAccess = NotificationCaptureConnection.hasAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (destinations.any { it.route == route }) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = androidx.compose.ui.unit.Dp.Hairline) {
                    destinations.forEach { destination ->
                        val pendingCount = snapshot.pending.count { it.status == PendingStatus.PENDING }
                        NavigationBarItem(
                            selected = route == destination.route,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                if (destination.route == PENDING && pendingCount > 0) {
                                    BadgedBox(badge = { Badge { Text(if (pendingCount > 99) "99+" else pendingCount.toString()) } }) {
                                        Icon(destination.icon, contentDescription = destination.label)
                                    }
                                } else {
                                    Icon(destination.icon, contentDescription = destination.label)
                                }
                            },
                            label = { Text(destination.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = HOME,
            modifier = Modifier.padding(padding),
        ) {
            composable(HOME) {
                HomeScreen(
                    snapshot = snapshot,
                    viewModel = viewModel,
                    onManageCycles = { navController.navigate(CYCLES) },
                    onSettings = { navController.navigate(SETTINGS) },
                    onOpenPending = {
                        navController.navigate(PENDING) {
                            popUpTo(HOME)
                            launchSingleTop = true
                        }
                    },
                    onOpenBills = {
                        navController.navigate(BILLS) {
                            popUpTo(HOME)
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(BILLS) { BillsScreen(snapshot, viewModel) }
            composable(PENDING) {
                PendingScreen(
                    snapshot = snapshot,
                    viewModel = viewModel,
                    notificationAccessGranted = notificationAccess,
                    onOpenNotificationSettings = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                    onReconnectNotificationListener = {
                        val message = when (NotificationCaptureConnection.requestReconnect(context)) {
                            ReconnectRequestResult.NOT_AUTHORIZED -> "请先在系统设置中允许拾账的通知使用权"
                            ReconnectRequestResult.REQUESTED -> "已请求系统重新连接；连接成功后状态会自动更新"
                            ReconnectRequestResult.FAILED -> "系统未能接受重连请求，请关闭后重新开启通知使用权"
                        }
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    },
                )
            }
            composable(STATS) { StatsScreen(snapshot, viewModel) }
            composable(CYCLES) {
                CyclesScreen(
                    snapshot = snapshot,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenCycle = { id ->
                        viewModel.selectCycle(id)
                        navController.navigate(HOME) {
                            popUpTo(HOME) { inclusive = true }
                        }
                    },
                )
            }
            composable(SETTINGS) { SettingsScreen(snapshot, viewModel) }
        }
    }
}
