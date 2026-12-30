package com.lotto.app.ui.feature.riskcut

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lotto.app.ui.components.EmptyState
import com.lotto.app.ui.components.ErrorRetryState
import com.lotto.app.ui.components.KpiCard
import com.lotto.app.ui.components.LoadingState
import com.lotto.app.ui.components.formatBaht
import com.lotto.app.ui.theme.LottoColors
import com.lotto.app.ui.theme.TabularNumStyle
import com.lotto.domain.enums.BetType
import com.lotto.domain.enums.RiskFormula
import com.lotto.domain.repository.LottoRepository
import com.lotto.domain.repository.ReportExporter
import com.lotto.domain.service.FormulaResult
import com.lotto.domain.service.PayoutCalculator
import com.lotto.domain.service.RiskCutEngine
import com.lotto.domain.service.RiskCutReport
import com.lotto.domain.validator.InputValidator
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

data class RiskCutUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val betType: BetType = BetType.TwoUp,
    val rankInput: String = "45",
    val selectedFormula: RiskFormula = RiskFormula.Formula1,
    val report: RiskCutReport? = null,
)

@HiltViewModel
class RiskCutViewModel @Inject constructor(
    private val repository: LottoRepository,
    private val engine: RiskCutEngine,
    val reportExporter: ReportExporter,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RiskCutUiState())
    val uiState: StateFlow<RiskCutUiState> = _uiState.asStateFlow()

    fun load(periodId: Long, betType: BetType = _uiState.value.betType) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, betType = betType) }
            try {
                val cfg = repository.getRiskCutConfig(periodId, betType)
                val rank = cfg?.rankValue ?: betType.defaultRank
                val formula = cfg?.selectedFormula ?: RiskFormula.Formula1
                val rates = repository.getPayoutRates(periodId)
                val baseRate = BigDecimal.valueOf((rates[betType] ?: PayoutCalculator.defaultBaseRates[betType] ?: 60).toLong())
                val limits = when (betType.digitLength) {
                    2 -> repository.getNumberLimits(periodId, 2).associate { it.numberText to it.multiplier }
                    3 -> repository.getNumberLimits(periodId, 3).associate { it.numberText to it.multiplier }
                    else -> null
                }
                val aggs = repository.getNumberAggregates(periodId, betType)
                val toadAdj = if (betType == BetType.ThreeUp) repository.getToadAdjustmentTotal(periodId) else BigDecimal.ZERO

                val report = withContext(Dispatchers.Default) {
                    engine.calculate(betType, aggs, baseRate, limits, rank, toadAdj)
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        rankInput = rank.toString(),
                        selectedFormula = formula,
                        report = report,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "คำนวณตัดส่งไม่สำเร็จ") }
            }
        }
    }

    fun updateRankInput(raw: String) {
        _uiState.update { it.copy(rankInput = raw) }
    }

    fun stepRank(periodId: Long, delta: Int, onMessage: (String) -> Unit) {
        val bt = _uiState.value.betType
        val current = _uiState.value.rankInput.toIntOrNull() ?: bt.defaultRank
        val next = (current + delta).coerceIn(1, bt.numberSpaceSize)
        if (next == current && _uiState.value.rankInput == next.toString()) return
        _uiState.update { it.copy(rankInput = next.toString()) }
        applyRankAndFormula(periodId, _uiState.value.selectedFormula, onMessage)
    }

    fun applyRankAndFormula(periodId: Long, formula: RiskFormula = _uiState.value.selectedFormula, onMessage: (String) -> Unit) {
        val bt = _uiState.value.betType
        val rank = InputValidator.parseRank(_uiState.value.rankInput, bt).getOrElse {
            onMessage(it.message ?: "อันดับไม่ถูกต้อง")
            return
        }
        viewModelScope.launch {
            try {
                repository.saveRiskCutConfig(periodId, bt, rank, formula)
                load(periodId, bt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("บันทึกค่าตัดส่งไม่สำเร็จ: ${e.message}")
            }
        }
    }
}

@Composable
fun RiskCutScreen(
    periodId: Long,
    dataVersion: Int,
    onShareFile: (fileName: String, mimeType: String, writer: suspend (OutputStream) -> Unit) -> Unit,
    onShowMessage: (String) -> Unit,
    viewModel: RiskCutViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var activeTab by remember { mutableIntStateOf(0) } // 0=สรุป/ตาราง, 1=กราฟ Income's Analysis, 2=รายงานตัดส่ง

    LaunchedEffect(periodId, dataVersion) {
        viewModel.load(periodId, state.betType)
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        // 6 bet-type selector chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BetType.cutEligibleTypes.forEach { bt ->
                FilterChip(
                    selected = state.betType == bt,
                    onClick = { viewModel.load(periodId, bt) },
                    label = { Text(bt.thaiLabel) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Rank stepper & Export row
        val currentRank = state.rankInput.toIntOrNull() ?: state.betType.defaultRank
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilledTonalIconButton(
                onClick = { viewModel.stepRank(periodId, -1, onShowMessage) },
                enabled = currentRank > 1,
                modifier = Modifier.heightIn(min = 48.dp).width(48.dp),
            ) {
                Icon(Icons.Default.Remove, contentDescription = "ลดอันดับตัด")
            }
            OutlinedTextField(
                value = state.rankInput,
                onValueChange = viewModel::updateRankInput,
                label = { Text("อันดับตัด (1-${state.betType.numberSpaceSize})") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            FilledTonalIconButton(
                onClick = { viewModel.stepRank(periodId, 1, onShowMessage) },
                enabled = currentRank < state.betType.numberSpaceSize,
                modifier = Modifier.heightIn(min = 48.dp).width(48.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = "เพิ่มอันดับตัด")
            }
            Button(
                onClick = { viewModel.applyRankAndFormula(periodId, state.selectedFormula, onShowMessage) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("คำนวณ")
            }
            OutlinedButton(
                onClick = {
                    val rep = state.report ?: return@OutlinedButton
                    onShareFile(
                        "cut_${rep.betType.dbCode.lowercase()}.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    ) { out -> viewModel.reportExporter.exportCutReportXlsx(rep, out) }
                },
                enabled = state.report != null,
                modifier = Modifier.heightIn(min = 48.dp).width(48.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            ) {
                Icon(Icons.Default.Share, contentDescription = "แชร์ Excel (.xlsx)")
            }
        }

        Spacer(Modifier.height(8.dp))

        // High-contrast owner-style tabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("สรุป / ตาราง", "กราฟ Income", "รายงานตัดส่ง").forEachIndexed { idx, label ->
                val selected = activeTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) LottoColors.Primary else LottoColors.TabUnselected)
                        .clickable { activeTab = idx },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) Color.White else LottoColors.TextPrimary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        when {
            state.isLoading -> LoadingState("กำลังคำนวณตัดส่ง...")
            state.error != null -> ErrorRetryState(state.error ?: "") { viewModel.load(periodId, state.betType) }
            state.report == null -> EmptyState("ไม่มีข้อมูล", "ยังไม่มีข้อมูลสำหรับการคำนวณ")
            else -> {
                val report = state.report ?: return@Column
                when (activeTab) {
                    0 -> SummaryAndTableTab(report)
                    1 -> IncomeChartTab(report)
                    2 -> CutSendReportTab(report, state.selectedFormula) { f ->
                        viewModel.applyRankAndFormula(periodId, f, onShowMessage)
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryAndTableTab(report: RiskCutReport) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "header_kpis") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KpiCard("ยอดขายรวม", "${formatBaht(report.totalSell)} บ.", Modifier.weight(1f))
                KpiCard("อัตราพื้นฐาน", report.baseRate.toPlainString(), Modifier.weight(1f))
                if (report.toadAdjustment.compareTo(BigDecimal.ZERO) != 0) {
                    KpiCard("ปรับโต๊ด", "${formatBaht(report.toadAdjustment)} บ.", Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(6.dp))
            FormulaSummaryCard(report.formula1, LottoColors.Formula1)
            Spacer(Modifier.height(6.dp))
            FormulaSummaryCard(report.formula2, LottoColors.Formula2)
            Spacer(Modifier.height(6.dp))
            FormulaSummaryCard(report.formula3, LottoColors.Formula3)
            Spacer(Modifier.height(6.dp))
            Text("ตารางเลข (เรียงจากความเสี่ยงมาก→น้อย)", style = MaterialTheme.typography.titleMedium)
        }
        items(items = report.rows.filter { it.sell.compareTo(BigDecimal.ZERO) > 0 }, key = { it.numberText }) { row ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            "#${row.rank}  เลข ${row.numberText}",
                            style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                            color = LottoColors.PrimaryDark,
                        )
                        Text(
                            "ขาย ${formatBaht(row.sell)} × เรท ${formatBaht(row.effectiveRate)} = ${formatBaht(row.product)}",
                            style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                            color = LottoColors.TextSecondary,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("F1 เก็บ ${formatBaht(row.keepF1)} / ส่ง ${formatBaht(row.sendF1)}", style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle), color = LottoColors.Formula1)
                        Text("F2 เก็บ ${formatBaht(row.keepF2)} / ส่ง ${formatBaht(row.sendF2)}", style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle), color = LottoColors.Formula2)
                        Text("F3 เก็บ ${formatBaht(row.keepF3)} / ส่ง ${formatBaht(row.sendF3)}", style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle), color = LottoColors.Formula3)
                    }
                }
            }
        }
    }
}

@Composable
private fun FormulaSummaryCard(res: FormulaResult, accent: Color) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    res.formula.thaiLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = accent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "เพดานตัด: ${formatBaht(res.cutLimit)}",
                    style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                    color = LottoColors.TextSecondary,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "เก็บ: ${formatBaht(res.totalKeep)} บ.",
                    style = MaterialTheme.typography.bodyMedium.merge(TabularNumStyle),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "ส่ง: ${formatBaht(res.totalSend)} บ.",
                    style = MaterialTheme.typography.bodyMedium.merge(TabularNumStyle),
                )
            }
            Text(
                "กำไร Min: ${formatBaht(res.minIncomeWithAdj)}  |  Max: ${formatBaht(res.maxIncomeWithAdj)}",
                style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                color = if (res.minIncomeWithAdj.compareTo(BigDecimal.ZERO) >= 0) LottoColors.Success else LottoColors.Danger,
            )
        }
    }
}

@Composable
private fun IncomeChartTab(report: RiskCutReport) {
    val isCombo = report.combinations.isNotEmpty()
    val f1Series = remember(report) {
        if (isCombo) report.combinations.map { it.incomeF1.toFloat() }
        else report.rows.map { it.incomeF1.toFloat() }
    }
    val f2Series = remember(report) {
        if (isCombo) report.combinations.map { it.incomeF2.toFloat() }
        else report.rows.map { it.incomeF2.toFloat() }
    }
    val f3Series = remember(report) {
        if (isCombo) report.combinations.map { it.incomeF3.toFloat() }
        else report.rows.map { it.incomeF3.toFloat() }
    }
    val maxF1 = remember(report) { report.rows.map { it.maxIncomeF1.toFloat() } }

    val allVals = (f1Series + f2Series + f3Series + if (report.betType == BetType.ThreeDown) maxF1 else emptyList())
    val minY = (allVals.minOrNull() ?: 0f)
    val maxY = (allVals.maxOrNull() ?: 1f).let { if (it <= minY) minY + 1f else it }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
    ) {
        item(key = "income_chart_header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "กราฟ Income's Analysis — ${report.betType.thaiLabel}",
                    style = MaterialTheme.typography.titleMedium,
                    color = LottoColors.TextPrimary,
                )
                Text(
                    "แกนตั้ง: กำไร / ขาดทุน (บาท) • ช่วง ${formatBaht(BigDecimal.valueOf(minY.toDouble()))} ถึง ${formatBaht(BigDecimal.valueOf(maxY.toDouble()))}",
                    style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                    color = LottoColors.TextSecondary,
                )
                Spacer(Modifier.height(2.dp))
                // Legend with Thai text rendered natively by Compose (zero tofu boxes)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LegendDot("สูตร 1", LottoColors.Formula1)
                    LegendDot("สูตร 2", LottoColors.Formula2)
                    LegendDot("สูตร 3", LottoColors.Formula3)
                }
            }
        }

        item(key = "income_chart_canvas") {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth().height(260.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    val w = size.width
                    val h = size.height
                    val spanY = (maxY - minY).coerceAtLeast(1f)

                    // Zero reference line
                    if (minY <= 0f && maxY >= 0f) {
                        val zeroY = h - ((0f - minY) / spanY) * h
                        drawLine(
                            color = Color(0xFF94A3B8),
                            start = Offset(0f, zeroY),
                            end = Offset(w, zeroY),
                            strokeWidth = 2f,
                        )
                    }

                    // Grid lines
                    for (i in 0..4) {
                        val gy = h * i / 4f
                        drawLine(color = Color(0xFFE2E8F0), start = Offset(0f, gy), end = Offset(w, gy), strokeWidth = 1f)
                    }

                    fun drawSeries(values: List<Float>, color: Color) {
                        if (values.size < 2) return
                        val path = Path()
                        val stepX = w / (values.size - 1).coerceAtLeast(1)
                        values.forEachIndexed { idx, v ->
                            val x = idx * stepX
                            val y = h - ((v - minY) / spanY) * h
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path = path, color = color, style = Stroke(width = 4f))
                    }

                    drawSeries(f1Series, LottoColors.Formula1)
                    drawSeries(f2Series, LottoColors.Formula2)
                    drawSeries(f3Series, LottoColors.Formula3)
                }
            }
        }

        item(key = "income_formula_1") {
            FormulaSummaryCard(report.formula1, LottoColors.Formula1)
        }
        item(key = "income_formula_2") {
            FormulaSummaryCard(report.formula2, LottoColors.Formula2)
        }
        item(key = "income_formula_3") {
            FormulaSummaryCard(report.formula3, LottoColors.Formula3)
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.width(12.dp).height(12.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = LottoColors.TextPrimary)
    }
}

@Composable
private fun CutSendReportTab(
    report: RiskCutReport,
    selectedFormula: RiskFormula,
    onSelectFormula: (RiskFormula) -> Unit,
) {
    val sendRows = remember(report, selectedFormula) {
        report.rows.filter { r ->
            when (selectedFormula) {
                RiskFormula.Formula1 -> r.sendF1.compareTo(BigDecimal.ZERO) > 0
                RiskFormula.Formula2 -> r.sendF2.compareTo(BigDecimal.ZERO) > 0
                RiskFormula.Formula3 -> r.sendF3.compareTo(BigDecimal.ZERO) > 0
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RiskFormula.entries.forEach { f ->
                FilterChip(
                    selected = selectedFormula == f,
                    onClick = { onSelectFormula(f) },
                    label = { Text(f.thaiLabel) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (sendRows.isEmpty()) {
            EmptyState("ไม่มียอดต้องตัดส่ง", "ทุกเลขอยู่ในเพดานความเสี่ยงของ${selectedFormula.thaiLabel}")
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(items = sendRows, key = { it.numberText }) { r ->
                    val send = when (selectedFormula) {
                        RiskFormula.Formula1 -> r.sendF1
                        RiskFormula.Formula2 -> r.sendF2
                        RiskFormula.Formula3 -> r.sendF3
                    }
                    val keep = when (selectedFormula) {
                        RiskFormula.Formula1 -> r.keepF1
                        RiskFormula.Formula2 -> r.keepF2
                        RiskFormula.Formula3 -> r.keepF3
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("เลข ${r.numberText}", style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle))
                            Text("เก็บ ${formatBaht(keep)} | ส่งออก ${formatBaht(send)} บ.", style = MaterialTheme.typography.bodyMedium.merge(TabularNumStyle), color = LottoColors.Danger)
                        }
                    }
                }
            }
        }
    }
}
