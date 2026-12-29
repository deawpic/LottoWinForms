package com.lotto.app.ui.feature.prize

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lotto.app.ui.components.ErrorRetryState
import com.lotto.app.ui.components.LoadingState
import com.lotto.app.ui.components.formatBaht
import com.lotto.app.ui.theme.LottoColors
import com.lotto.app.ui.theme.TabularNumStyle
import com.lotto.domain.enums.BetType
import com.lotto.domain.model.DrawResults
import com.lotto.domain.repository.LottoRepository
import com.lotto.domain.repository.ReportExporter
import com.lotto.domain.service.PayoutCalculator
import com.lotto.domain.service.PrizeModeSummary
import com.lotto.domain.service.PrizeSettlementEngine
import com.lotto.domain.service.PrizeSettlementResult
import com.lotto.domain.service.RiskCutEngine
import com.lotto.domain.service.RiskCutReport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.math.BigDecimal
import javax.inject.Inject

data class PrizeUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val results: DrawResults = DrawResults.Empty,
    val settlement: PrizeSettlementResult? = null,
)

@HiltViewModel
class PrizeSummaryViewModel @Inject constructor(
    private val repository: LottoRepository,
    private val riskCutEngine: RiskCutEngine,
    private val prizeEngine: PrizeSettlementEngine,
    val reportExporter: ReportExporter,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PrizeUiState())
    val uiState: StateFlow<PrizeUiState> = _uiState.asStateFlow()

    private var cachedReports: Map<BetType, RiskCutReport> = emptyMap()
    private var cachedToadAdj: BigDecimal = BigDecimal.ZERO

    fun load(periodId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val results = repository.getDrawResults(periodId)
                val rates = repository.getPayoutRates(periodId)
                val limits2 = repository.getNumberLimits(periodId, 2).associate { it.numberText to it.multiplier }
                val limits3 = repository.getNumberLimits(periodId, 3).associate { it.numberText to it.multiplier }
                val toadAdj = repository.getToadAdjustmentTotal(periodId)

                val reports = HashMap<BetType, RiskCutReport>()
                for (bt in BetType.cutEligibleTypes) {
                    val cfg = repository.getRiskCutConfig(periodId, bt)
                    val rank = cfg?.rankValue ?: bt.defaultRank
                    val base = BigDecimal.valueOf((rates[bt] ?: PayoutCalculator.defaultBaseRates[bt] ?: 60).toLong())
                    val lim = when (bt.digitLength) {
                        2 -> limits2
                        3 -> limits3
                        else -> null
                    }
                    val aggs = repository.getNumberAggregates(periodId, bt)
                    reports[bt] = withContext(Dispatchers.Default) {
                        riskCutEngine.calculate(bt, aggs, base, lim, rank, if (bt == BetType.ThreeUp) toadAdj else BigDecimal.ZERO)
                    }
                }
                cachedReports = reports
                cachedToadAdj = toadAdj
                val settlement = withContext(Dispatchers.Default) {
                    prizeEngine.calculate(results, reports, toadAdj)
                }
                _uiState.update { it.copy(isLoading = false, results = results, settlement = settlement) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "โหลดผลรางวัลไม่สำเร็จ") }
            }
        }
    }

    fun updateResults(transform: (DrawResults) -> DrawResults) {
        _uiState.update { it.copy(results = transform(it.results)) }
    }

    fun saveAndCalculate(periodId: Long, onMessage: (String) -> Unit) {
        val current = _uiState.value.results
        viewModelScope.launch {
            try {
                repository.saveDrawResults(periodId, current)
                val settlement = withContext(Dispatchers.Default) {
                    prizeEngine.calculate(current, cachedReports, cachedToadAdj)
                }
                _uiState.update { it.copy(settlement = settlement) }
                onMessage("บันทึกผลรางวัลและคำนวณใหม่แล้ว")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("บันทึกไม่สำเร็จ: ${e.message}")
            }
        }
    }

    fun applyMaxCase(periodId: Long, onMessage: (String) -> Unit) {
        if (cachedReports.isEmpty()) return
        val maxResults = prizeEngine.findMaxCase(cachedReports)
        _uiState.update { it.copy(results = maxResults) }
        saveAndCalculate(periodId, onMessage)
    }
}

@Composable
fun PrizeSummaryScreen(
    periodId: Long,
    dataVersion: Int,
    onShareFile: (fileName: String, mimeType: String, writer: suspend (OutputStream) -> Unit) -> Unit,
    onShowMessage: (String) -> Unit,
    viewModel: PrizeSummaryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(periodId, dataVersion) {
        viewModel.load(periodId)
    }

    when {
        state.isLoading -> LoadingState("กำลังคำนวณผลรางวัล...")
        state.error != null -> ErrorRetryState(state.error ?: "") { viewModel.load(periodId) }
        else -> {
            val r = state.results
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "inputs") {
                    Text("กรอกผลรางวัล 12 ช่อง", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SlotField("2 บน", r.twoUp.orEmpty(), { v -> viewModel.updateResults { it.copy(twoUp = v) } }, Modifier.weight(1f))
                        SlotField("2 ล่าง", r.twoDown.orEmpty(), { v -> viewModel.updateResults { it.copy(twoDown = v) } }, Modifier.weight(1f))
                        SlotField("3 บน", r.threeUp.orEmpty(), { v -> viewModel.updateResults { it.copy(threeUp = v) } }, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SlotField("3 ล่าง 1", r.threeDown1.orEmpty(), { v -> viewModel.updateResults { it.copy(threeDown1 = v) } }, Modifier.weight(1f))
                        SlotField("3 ล่าง 2", r.threeDown2.orEmpty(), { v -> viewModel.updateResults { it.copy(threeDown2 = v) } }, Modifier.weight(1f))
                        SlotField("3 ล่าง 3", r.threeDown3.orEmpty(), { v -> viewModel.updateResults { it.copy(threeDown3 = v) } }, Modifier.weight(1f))
                        SlotField("3 ล่าง 4", r.threeDown4.orEmpty(), { v -> viewModel.updateResults { it.copy(threeDown4 = v) } }, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SlotField("วิ่ง2 #1", r.runTwo1.orEmpty(), { v -> viewModel.updateResults { it.copy(runTwo1 = v) } }, Modifier.weight(1f))
                        SlotField("วิ่ง2 #2", r.runTwo2.orEmpty(), { v -> viewModel.updateResults { it.copy(runTwo2 = v) } }, Modifier.weight(1f))
                        SlotField("วิ่ง3 #1", r.runThree1.orEmpty(), { v -> viewModel.updateResults { it.copy(runThree1 = v) } }, Modifier.weight(1f))
                        SlotField("วิ่ง3 #2", r.runThree2.orEmpty(), { v -> viewModel.updateResults { it.copy(runThree2 = v) } }, Modifier.weight(1f))
                        SlotField("วิ่ง3 #3", r.runThree3.orEmpty(), { v -> viewModel.updateResults { it.copy(runThree3 = v) } }, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.saveAndCalculate(periodId, onShowMessage) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("คำนวณ") }
                        Button(
                            onClick = { viewModel.applyMaxCase(periodId, onShowMessage) },
                            colors = ButtonDefaults.buttonColors(containerColor = LottoColors.Warning),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("Max Case") }
                        OutlinedButton(
                            onClick = {
                                val res = state.settlement ?: return@OutlinedButton
                                onShareFile("prize_report.pdf", "application/pdf") { out ->
                                    viewModel.reportExporter.exportPrizeReportPdf(res, out)
                                }
                            },
                            enabled = state.settlement != null,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "แชร์ PDF")
                            Spacer(Modifier.width(4.dp))
                            Text("PDF")
                        }
                    }
                }

                state.settlement?.let { res ->
                    item(key = "modes_title") {
                        Text("สรุปเปรียบเทียบ 4 โหมด", style = MaterialTheme.typography.titleMedium)
                    }
                    items(
                        items = listOf(res.overallAllIn, res.overallFormula1, res.overallFormula2, res.overallFormula3),
                        key = { it.modeName },
                    ) { mode ->
                        ModeSummaryCard(mode)
                    }
                }
            }
        }
    }
}

@Composable
private fun SlotField(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= 3) onValueChange(it) },
        label = { Text(label) },
        singleLine = true,
        modifier = modifier,
    )
}

@Composable
private fun ModeSummaryCard(m: PrizeModeSummary) {
    val profitColor = if (m.netProfitWithToadAdj.compareTo(BigDecimal.ZERO) >= 0) LottoColors.Success else LottoColors.Danger
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(m.modeName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "กำไรสุทธิ: ${formatBaht(m.netProfitWithToadAdj)} บ.",
                    style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                    color = profitColor,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "ขาย ${formatBaht(m.totalSell)} | เก็บ ${formatBaht(m.totalKeep)} | ถูกรับเอง ${formatBaht(m.winKeep)} | ส่งสุทธิ ${formatBaht(m.netSend)}",
                style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                color = LottoColors.TextSecondary,
            )
        }
    }
}
