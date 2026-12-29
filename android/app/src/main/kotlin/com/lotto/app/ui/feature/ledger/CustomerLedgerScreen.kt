package com.lotto.app.ui.feature.ledger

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
import com.lotto.domain.repository.LottoRepository
import com.lotto.domain.repository.ReportExporter
import com.lotto.domain.service.CustomerLedgerEngine
import com.lotto.domain.service.CustomerLedgerReport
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

data class LedgerUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val query: String = "",
    val report: CustomerLedgerReport? = null,
)

@HiltViewModel
class CustomerLedgerViewModel @Inject constructor(
    private val repository: LottoRepository,
    private val ledgerEngine: CustomerLedgerEngine,
    val reportExporter: ReportExporter,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LedgerUiState())
    val uiState: StateFlow<LedgerUiState> = _uiState.asStateFlow()

    fun load(periodId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val lines = repository.getBetLines(periodId)
                val results = repository.getDrawResults(periodId)
                val rates = repository.getPayoutRates(periodId)
                val l2 = repository.getNumberLimits(periodId, 2).associate { it.numberText to it.multiplier }
                val l3 = repository.getNumberLimits(periodId, 3).associate { it.numberText to it.multiplier }
                val report = withContext(Dispatchers.Default) {
                    ledgerEngine.calculate(lines, results, rates, l2, l3)
                }
                _uiState.update { it.copy(isLoading = false, report = report) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "โหลดยอดหนี้ลูกค้าไม่สำเร็จ") }
            }
        }
    }

    fun setQuery(q: String) {
        _uiState.update { it.copy(query = q) }
    }
}

@Composable
fun CustomerLedgerScreen(
    periodId: Long,
    dataVersion: Int,
    onShareFile: (fileName: String, mimeType: String, writer: suspend (OutputStream) -> Unit) -> Unit,
    viewModel: CustomerLedgerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(periodId, dataVersion) {
        viewModel.load(periodId)
    }

    when {
        state.isLoading -> LoadingState()
        state.error != null -> ErrorRetryState(state.error ?: "") { viewModel.load(periodId) }
        state.report == null || state.report?.rows.isNullOrEmpty() -> EmptyState("ยังไม่มีข้อมูลลูกค้า", "เมื่อบันทึกโพยแล้วระบบจะสรุปยอดหนี้/รางวัลที่นี่")
        else -> {
            val report = state.report ?: return
            val filtered = report.rows.filter {
                state.query.isBlank() || it.customerName.contains(state.query.trim(), ignoreCase = true)
            }
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KpiCard("ยอดซื้อรวม", "${formatBaht(report.totalPurchaseAll)}", Modifier.weight(1f))
                    KpiCard("จ่ายรางวัล", "${formatBaht(report.totalPayoutAll)}", Modifier.weight(1f), valueColor = LottoColors.Danger)
                }
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KpiCard("เก็บได้", "${formatBaht(report.totalReceivable)}", Modifier.weight(1f), valueColor = LottoColors.Success)
                    KpiCard("ต้องจ่าย (${report.customersToPayCount} คน)", "${formatBaht(report.totalPayable)}", Modifier.weight(1f), valueColor = LottoColors.Danger)
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = viewModel::setQuery,
                        label = { Text("ค้นหาชื่อลูกค้า") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            onShareFile("customer_ledger.pdf", "application/pdf") { out ->
                                viewModel.reportExporter.exportCustomerLedgerPdf(report, out)
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "แชร์ PDF")
                        Spacer(Modifier.width(4.dp))
                        Text("PDF")
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(items = filtered, key = { it.customerId }) { row ->
                        val isPositive = row.netBalance.compareTo(BigDecimal.ZERO) >= 0
                        Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(row.customerName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        "ซื้อ ${formatBaht(row.totalPurchase)} | ถูก ${formatBaht(row.totalPayout)}",
                                        style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                                        color = LottoColors.TextSecondary,
                                    )
                                }
                                Text(
                                    "${if (isPositive) "เก็บ" else "จ่าย"} ${formatBaht(row.netBalance.abs())} บ.",
                                    style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                                    color = if (isPositive) LottoColors.Success else LottoColors.Danger,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
