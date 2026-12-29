package com.lotto.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.lotto.app.ui.SessionEvent
import com.lotto.app.ui.SessionViewModel
import com.lotto.app.ui.components.EmptyState
import com.lotto.app.ui.components.ErrorRetryState
import com.lotto.app.ui.components.LoadingState
import com.lotto.app.ui.components.formatBaht
import com.lotto.app.ui.feature.betlist.BetListScreen
import com.lotto.app.ui.feature.fastentry.FastEntryScreen
import com.lotto.app.ui.feature.ledger.CustomerLedgerScreen
import com.lotto.app.ui.feature.more.MoreHubScreen
import com.lotto.app.ui.feature.prize.PrizeSummaryScreen
import com.lotto.app.ui.feature.ratelimit.RateLimitScreen
import com.lotto.app.ui.feature.riskcut.RiskCutScreen
import com.lotto.app.ui.feature.salessummary.SalesSummaryScreen
import com.lotto.app.ui.navigation.LottoRoute
import com.lotto.app.ui.theme.LottoColors
import com.lotto.app.ui.theme.LottoTheme
import com.lotto.app.ui.theme.TabularNumStyle
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalDate

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LottoTheme {
                LottoAppRoot(
                    onSetFlagSecure = { enabled ->
                        if (enabled) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LottoAppRoot(
    onSetFlagSecure: (Boolean) -> Unit,
    sessionViewModel: SessionViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val session by sessionViewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    var showPeriodSheet by remember { mutableStateOf(false) }

    // Apply FLAG_SECURE privacy toggle
    LaunchedEffect(session.privacySecureEnabled) {
        onSetFlagSecure(session.privacySecureEnabled)
    }

    // One-shot events (snackbars, ShareSheet)
    LaunchedEffect(Unit) {
        sessionViewModel.events.collect { ev ->
            when (ev) {
                is SessionEvent.ShowMessage -> snackbarHostState.showSnackbar(ev.message)
                is SessionEvent.ShareFile -> context.startActivity(ev.intent)
            }
        }
    }

    // SAF Launchers
    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> uri?.let { sessionViewModel.exportBackupToUri(context, it) } }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { sessionViewModel.restoreBackupFromUri(context, it) } }

    val importXlsmLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { sessionViewModel.importXlsmFromUri(context, it) } }

    val backStack by navController.currentBackStackEntryAsState()
    val routeName = backStack?.destination?.route.orEmpty()
    val isSubScreen = routeName.contains("RateLimit") || routeName.contains("SalesSummary") || routeName.contains("CustomerLedger")

    if (showPeriodSheet) {
        ModalBottomSheet(onDismissRequest = { showPeriodSheet = false }) {
            var code by remember { mutableStateOf(LocalDate.now().toString()) }
            var title by remember { mutableStateOf("งวดวันที่ ${LocalDate.now()}") }

            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text("จัดการงวดหวย", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("รหัสงวด") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("ชื่องวด") }, singleLine = true, modifier = Modifier.weight(1.3f))
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        sessionViewModel.createPeriod(code, title)
                        showPeriodSheet = false
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("+ สร้างงวดใหม่") }
                Spacer(Modifier.height(12.dp))
                session.periods.forEach { p ->
                    val active = p.id == session.activePeriod?.id
                    Card(
                        colors = CardDefaults.cardColors(containerColor = if (active) Color(0xFFDBEAFE) else Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clickable {
                                sessionViewModel.selectPeriod(p.id)
                                showPeriodSheet = false
                            },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(p.title, style = MaterialTheme.typography.titleMedium)
                                Text(p.periodCode, style = MaterialTheme.typography.labelMedium, color = LottoColors.TextSecondary)
                            }
                            Text(p.status.thaiLabel, style = MaterialTheme.typography.labelLarge, color = LottoColors.Primary)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = LottoColors.NavDark,
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                    ),
                    navigationIcon = {
                        if (isSubScreen) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ")
                            }
                        }
                    },
                    title = {
                        Column(modifier = Modifier.clickable { showPeriodSheet = true }) {
                            Text(session.activePeriod?.title ?: "Lotto Manager", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${session.totals.count} รายการ • ${formatBaht(session.totals.totalAmount)} บ. (แตะเปลี่ยนงวด)",
                                style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                                color = Color(0xFFCBD5E1),
                            )
                        }
                    },
                )
                if (session.isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        bottomBar = {
            if (!isSubScreen) {
                NavigationBar {
                    NavigationBarItem(
                        selected = routeName.contains("FastEntry") || routeName.isEmpty(),
                        onClick = { navController.navigate(LottoRoute.FastEntry) { launchSingleTop = true } },
                        icon = { Icon(Icons.Default.AddCircleOutline, contentDescription = "กรอกโพย") },
                        label = { Text("กรอกโพย") },
                    )
                    NavigationBarItem(
                        selected = routeName.contains("BetList"),
                        onClick = { navController.navigate(LottoRoute.BetList) { launchSingleTop = true } },
                        icon = { Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = "รายการ") },
                        label = { Text("รายการ") },
                    )
                    NavigationBarItem(
                        selected = routeName.contains("RiskCut"),
                        onClick = { navController.navigate(LottoRoute.RiskCut) { launchSingleTop = true } },
                        icon = { Icon(Icons.Default.Analytics, contentDescription = "ตัดส่ง") },
                        label = { Text("ตัดส่ง") },
                    )
                    NavigationBarItem(
                        selected = routeName.contains("PrizeSummary"),
                        onClick = { navController.navigate(LottoRoute.PrizeSummary) { launchSingleTop = true } },
                        icon = { Icon(Icons.Default.EmojiEvents, contentDescription = "รางวัล") },
                        label = { Text("รางวัล") },
                    )
                    NavigationBarItem(
                        selected = routeName.contains("MoreHub"),
                        onClick = { navController.navigate(LottoRoute.MoreHub) { launchSingleTop = true } },
                        icon = { Icon(Icons.Default.MoreHoriz, contentDescription = "เพิ่มเติม") },
                        label = { Text("เพิ่มเติม") },
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when {
                session.isLoading -> LoadingState("กำลังเปิดฐานข้อมูล...")
                session.errorMessage != null -> ErrorRetryState(session.errorMessage ?: "") { sessionViewModel.initialize() }
                session.activePeriod == null -> EmptyState("ยังไม่มีงวดหวย", "กดสร้างงวดแรกเพื่อเริ่มใช้งาน", "สร้างงวด") { showPeriodSheet = true }
                else -> {
                    val periodId = session.activePeriod?.id ?: return@Column
                    NavHost(navController = navController, startDestination = LottoRoute.FastEntry) {
                        composable<LottoRoute.FastEntry> {
                            FastEntryScreen(
                                periodId = periodId,
                                onDataChanged = sessionViewModel::notifyDataChanged,
                                onShowMessage = sessionViewModel::showMessage,
                            )
                        }
                        composable<LottoRoute.BetList> {
                            BetListScreen(
                                periodId = periodId,
                                dataVersion = session.dataVersion,
                                onDataChanged = sessionViewModel::notifyDataChanged,
                                onShowMessage = sessionViewModel::showMessage,
                            )
                        }
                        composable<LottoRoute.RiskCut> {
                            RiskCutScreen(
                                periodId = periodId,
                                dataVersion = session.dataVersion,
                                onShareFile = { name, mime, writer ->
                                    sessionViewModel.buildShareIntent(context, name, mime, writer)
                                },
                                onShowMessage = sessionViewModel::showMessage,
                            )
                        }
                        composable<LottoRoute.PrizeSummary> {
                            PrizeSummaryScreen(
                                periodId = periodId,
                                dataVersion = session.dataVersion,
                                onShareFile = { name, mime, writer ->
                                    sessionViewModel.buildShareIntent(context, name, mime, writer)
                                },
                                onShowMessage = sessionViewModel::showMessage,
                            )
                        }
                        composable<LottoRoute.MoreHub> {
                            MoreHubScreen(
                                session = session,
                                onOpenRateLimit = { navController.navigate(LottoRoute.RateLimit) },
                                onOpenSalesSummary = { navController.navigate(LottoRoute.SalesSummary) },
                                onOpenCustomerLedger = { navController.navigate(LottoRoute.CustomerLedger) },
                                onOpenPeriodSheet = { showPeriodSheet = true },
                                onImportXlsm = { importXlsmLauncher.launch(arrayOf("*/*")) },
                                onBackup = { backupLauncher.launch("lotto_backup_${LocalDate.now()}.db") },
                                onRestore = { restoreLauncher.launch(arrayOf("*/*")) },
                                onTogglePrivacy = sessionViewModel::togglePrivacySecure,
                            )
                        }
                        composable<LottoRoute.RateLimit> {
                            RateLimitScreen(
                                periodId = periodId,
                                dataVersion = session.dataVersion,
                                onDataChanged = sessionViewModel::notifyDataChanged,
                                onShowMessage = sessionViewModel::showMessage,
                            )
                        }
                        composable<LottoRoute.SalesSummary> {
                            SalesSummaryScreen(periodId = periodId, dataVersion = session.dataVersion)
                        }
                        composable<LottoRoute.CustomerLedger> {
                            CustomerLedgerScreen(
                                periodId = periodId,
                                dataVersion = session.dataVersion,
                                onShareFile = { name, mime, writer ->
                                    sessionViewModel.buildShareIntent(context, name, mime, writer)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
