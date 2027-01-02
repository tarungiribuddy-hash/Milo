package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.local.TransactionEntity
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.BudgetsScreen
import com.example.ui.screens.CaptureHubScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LockScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplitScreen
import com.example.ui.screens.TransactionEditorSheet
import com.example.ui.screens.TransactionsScreen
import com.example.integrations.notifications.ReportPeriod
import com.example.widgets.DEST_BUDGETS
import com.example.widgets.DEST_SPLIT
import com.example.widgets.DEST_VOICE

object Routes {
    const val HOME = "home"
    const val TRANSACTIONS = "transactions"
    const val BUDGETS = "budgets"
    const val REPORTS = "reports"
    const val SETTINGS = "settings"
    const val CAPTURE = "capture/{tab}"
    const val SPLIT = "split"
    const val ACCOUNTS = "accounts"

    fun captureRoute(tab: Int): String = "capture/$tab"
}

private data class BottomNavDest(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private val primaryDestinations = listOf(
    BottomNavDest(Routes.HOME, "Home", Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    BottomNavDest(Routes.TRANSACTIONS, "Ledger", Icons.Filled.AccountBalanceWallet, Icons.Outlined.AccountBalanceWallet, "nav_transactions"),
    BottomNavDest(Routes.BUDGETS, "Budgets", Icons.Filled.PieChart, Icons.Outlined.PieChart, "nav_budgets"),
    BottomNavDest(Routes.REPORTS, "Reports", Icons.Filled.Assessment, Icons.Outlined.Assessment, "nav_reports"),
    BottomNavDest(Routes.SETTINGS, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings")
)

@Composable
fun AboutMoneyRoot(
    uiState: MainUiState,
    viewModel: MainViewModel,
    widgetDestination: String?,
    onWidgetDestinationHandled: () -> Unit,
    reportPeriodDeepLink: String? = null,
    onReportPeriodHandled: () -> Unit = {}
) {
    if (uiState.isLocked) {
        LockScreen(
            lockoutUntilMillis = uiState.preferences.pinLockoutUntilMillis,
            failedAttempts = uiState.preferences.failedPinAttempts,
            biometricEnabled = uiState.preferences.biometricUnlockEnabled,
            onBiometricAuthenticated = { viewModel.unlockWithBiometric() },
            onVerifyPin = { pin -> viewModel.tryUnlockWithPin(pin) }
        )
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val snackbarHostState = remember { SnackbarHostState() }
    var editingTransaction by remember { mutableStateOf<TransactionEntity?>(null) }
    var showTransactionSheet by remember { mutableStateOf(false) }
    var reportsInitialTab by remember { mutableIntStateOf(0) }
    var reportsInitialPeriod by remember { mutableStateOf(ReportPeriod.MONTH) }
    var reportsPeriodSignal by remember { mutableIntStateOf(0) }

    LaunchedEffect(uiState.statusBannerMessage) {
        val msg = uiState.statusBannerMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    // Handle widget deep links (Budget, Split, Voice)
    LaunchedEffect(widgetDestination) {
        when (widgetDestination) {
            DEST_BUDGETS -> {
                navController.navigate(Routes.BUDGETS) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                }
                onWidgetDestinationHandled()
            }
            DEST_SPLIT -> {
                navController.navigate(Routes.SPLIT) { launchSingleTop = true }
                onWidgetDestinationHandled()
            }
            DEST_VOICE -> {
                navController.navigate(Routes.captureRoute(0)) { launchSingleTop = true }
                onWidgetDestinationHandled()
            }
        }
    }

    // Handle weekly / month-end / year-end report notification deep links
    LaunchedEffect(reportPeriodDeepLink) {
        val period = ReportPeriod.fromExtra(reportPeriodDeepLink)
        if (period != null) {
            reportsInitialTab = 0
            reportsInitialPeriod = period
            reportsPeriodSignal++
            navController.navigate(Routes.REPORTS) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
            }
            onReportPeriodHandled()
        }
    }

    val showPrimaryNav = primaryDestinations.any { it.route == currentRoute }

    fun navigateTop(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                if (currentRoute == Routes.HOME || currentRoute == Routes.TRANSACTIONS) {
                    FloatingActionButton(
                        onClick = {
                            editingTransaction = null
                            showTransactionSheet = true
                        },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("fab_add_transaction")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add transaction")
                    }
                }
            },
            bottomBar = {
                if (showPrimaryNav && !useNavRail) {
                    NavigationBar {
                        primaryDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTop(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label, maxLines = 1) },
                                modifier = Modifier.testTag(dest.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showPrimaryNav && useNavRail) {
                    NavigationRail {
                        primaryDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTop(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME
                    ) {
                        composable(Routes.HOME) {
                            HomeScreen(
                                uiState = uiState,
                                onPrevMonth = { viewModel.shiftMonth(-1) },
                                onNextMonth = { viewModel.shiftMonth(1) },
                                onOpenManualAdd = {
                                    editingTransaction = null
                                    showTransactionSheet = true
                                },
                                onOpenVoice = { navController.navigate(Routes.captureRoute(0)) },
                                onOpenOcr = { navController.navigate(Routes.captureRoute(1)) },
                                onOpenUpiAlerts = { navController.navigate(Routes.captureRoute(2)) },
                                onOpenGmail = { navController.navigate(Routes.captureRoute(3)) },
                                onOpenReviewInbox = { navController.navigate(Routes.captureRoute(4)) },
                                onOpenBudgets = { navigateTop(Routes.BUDGETS) },
                                onOpenSplit = { navController.navigate(Routes.SPLIT) },
                                onOpenTax = {
                                    reportsInitialTab = 2
                                    navigateTop(Routes.REPORTS)
                                },
                                onOpenAccounts = { navController.navigate(Routes.ACCOUNTS) },
                                onOpenTransactions = { navigateTop(Routes.TRANSACTIONS) },
                                onSelectTransaction = { txn ->
                                    editingTransaction = txn
                                    showTransactionSheet = true
                                }
                            )
                        }

                        composable(Routes.TRANSACTIONS) {
                            TransactionsScreen(
                                uiState = uiState,
                                onSelectTransaction = { txn ->
                                    editingTransaction = txn
                                    showTransactionSheet = true
                                },
                                onOpenManualAdd = {
                                    editingTransaction = null
                                    showTransactionSheet = true
                                }
                            )
                        }

                        composable(Routes.BUDGETS) {
                            BudgetsScreen(
                                uiState = uiState,
                                onPrevMonth = { viewModel.shiftMonth(-1) },
                                onNextMonth = { viewModel.shiftMonth(1) },
                                onSaveBudget = { viewModel.saveBudget(it) },
                                onDeleteBudget = { viewModel.deleteBudget(it) }
                            )
                        }

                        composable(Routes.REPORTS) {
                            ReportsScreen(
                                uiState = uiState,
                                initialTab = reportsInitialTab,
                                initialPeriod = reportsInitialPeriod,
                                periodSignal = reportsPeriodSignal,
                                onPrevMonth = { viewModel.shiftMonth(-1) },
                                onNextMonth = { viewModel.shiftMonth(1) },
                                onSelectMonth = { viewModel.setMonth(it) },
                                onOpenAccounts = { navController.navigate(Routes.ACCOUNTS) }
                            )
                        }

                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                uiState = uiState,
                                viewModel = viewModel,
                                onOpenAccounts = { navController.navigate(Routes.ACCOUNTS) },
                                onOpenSplit = { navController.navigate(Routes.SPLIT) },
                                onOpenCaptureUpi = { navController.navigate(Routes.captureRoute(2)) },
                                onOpenGmailImport = { navController.navigate(Routes.captureRoute(3)) }
                            )
                        }

                        composable(
                            route = Routes.CAPTURE,
                            arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 })
                        ) { entry ->
                            val tab = entry.arguments?.getInt("tab") ?: 0
                            CaptureHubScreen(
                                uiState = uiState,
                                viewModel = viewModel,
                                initialTab = tab,
                                onBack = { navController.popBackStack() },
                                onSelectTransaction = { txn ->
                                    editingTransaction = txn
                                    showTransactionSheet = true
                                }
                            )
                        }

                        composable(Routes.SPLIT) {
                            SplitScreen(
                                uiState = uiState,
                                onBack = { navController.popBackStack() },
                                onSaveSplit = { viewModel.saveSplit(it) },
                                onDeleteSplit = { viewModel.deleteSplit(it) }
                            )
                        }

                        composable(Routes.ACCOUNTS) {
                            AccountsScreen(
                                uiState = uiState,
                                onBack = { navController.popBackStack() },
                                onSaveAccount = { viewModel.saveAccount(it) },
                                onDeleteAccount = { viewModel.deleteAccount(it) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTransactionSheet) {
        TransactionEditorSheet(
            existing = editingTransaction,
            currencyCode = uiState.preferences.currency.code,
            accounts = uiState.accounts,
            onDismiss = { showTransactionSheet = false },
            onSave = { txn -> viewModel.saveTransaction(txn) },
            onDelete = { id -> viewModel.deleteTransaction(id) }
        )
    }
}
