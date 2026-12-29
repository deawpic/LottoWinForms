package com.lotto.app.ui.feature.salessummary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lotto.app.ui.components.ErrorRetryState
import com.lotto.app.ui.components.KpiCard
import com.lotto.app.ui.components.LoadingState
import com.lotto.app.ui.components.formatBaht
import com.lotto.app.ui.theme.LottoColors
import com.lotto.app.ui.theme.TabularNumStyle
import com.lotto.domain.enums.BetType
import com.lotto.domain.model.NumberAggregate
import com.lotto.domain.repository.LottoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import javax.inject.Inject

data class SalesSummaryUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val totalsByType: Map<BetType, BigDecimal> = emptyMap(),
    val toadAdjustment: BigDecimal = BigDecimal.ZERO,
    val topNumbers: List<Pair<BetType, NumberAggregate>> = emptyList(),
)

@HiltViewModel
class SalesSummaryViewModel @Inject constructor(
    private val repository: LottoRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SalesSummaryUiState())
    val uiState: StateFlow<SalesSummaryUiState> = _uiState.asStateFlow()

    fun load(periodId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val totals = mutableMapOf<BetType, BigDecimal>()
                val top = mutableListOf<Pair<BetType, NumberAggregate>>()
                for (bt in BetType.cutEligibleTypes) {
                    val aggs = repository.getNumberAggregates(periodId, bt)
                    totals[bt] = aggs.fold(BigDecimal.ZERO) { s, a -> s.add(a.totalSell) }
                    aggs.sortedByDescending { it.totalSell }.take(15).forEach { top.add(bt to it) }
                }
                val toadAdj = repository.getToadAdjustmentTotal(periodId)
                _uiState.update {
                    it.copy(isLoading = false, totalsByType = totals, toadAdjustment = toadAdj, topNumbers = top)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "โหลดสรุปยอดขายไม่สำเร็จ") }
            }
        }
    }
}

@Composable
fun SalesSummaryScreen(
    periodId: Long,
    dataVersion: Int,
    viewModel: SalesSummaryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(periodId, dataVersion) {
        viewModel.load(periodId)
    }

    when {
        state.isLoading -> LoadingState()
        state.error != null -> ErrorRetryState(state.error ?: "") { viewModel.load(periodId) }
        else -> {
            val grandTotal = state.totalsByType.values.fold(BigDecimal.ZERO) { s, v -> s.add(v) }.add(state.toadAdjustment)
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "grand_total") {
                    KpiCard(
                        label = "ยอดขายรวมสุทธิ (รวมปรับโต๊ด)",
                        value = "${formatBaht(grandTotal)} บ.",
                        valueColor = LottoColors.PrimaryDark,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    BetType.cutEligibleTypes.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pair.forEach { bt ->
                                KpiCard(
                                    label = bt.thaiLabel,
                                    value = "${formatBaht(state.totalsByType[bt] ?: BigDecimal.ZERO)} บ.",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    KpiCard(
                        label = "ปรับยอดโต๊ด (toadAdjustment)",
                        value = "${formatBaht(state.toadAdjustment)} บ.",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("เลขที่มียอดซื้อสูงสุดแยกประเภท", style = MaterialTheme.typography.titleMedium)
                }

                items(items = state.topNumbers, key = { "${it.first.dbCode}-${it.second.numberText}" }) { (bt, agg) ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("${bt.thaiLabel} • เลข ${agg.numberText}", style = MaterialTheme.typography.bodyLarge.merge(TabularNumStyle))
                            Text("${formatBaht(agg.totalSell)} บ.", style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle), color = LottoColors.PrimaryDark)
                        }
                    }
                }
            }
        }
    }
}
