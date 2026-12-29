package com.lotto.app.ui.feature.ratelimit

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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lotto.app.ui.components.ErrorRetryState
import com.lotto.app.ui.components.LoadingState
import com.lotto.app.ui.theme.LottoColors
import com.lotto.app.ui.theme.TabularNumStyle
import com.lotto.domain.enums.BetType
import com.lotto.domain.model.NumberLimit
import com.lotto.domain.repository.LottoRepository
import com.lotto.domain.service.PayoutCalculator
import com.lotto.domain.validator.InputValidator
import com.lotto.domain.value.LotteryNumber
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RateLimitUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val rateInputs: Map<BetType, String> = emptyMap(),
    val limits2: List<NumberLimit> = emptyList(),
    val limits3: List<NumberLimit> = emptyList(),
)

@HiltViewModel
class RateLimitViewModel @Inject constructor(
    private val repository: LottoRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RateLimitUiState())
    val uiState: StateFlow<RateLimitUiState> = _uiState.asStateFlow()

    fun load(periodId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val rates = repository.getPayoutRates(periodId)
                val inputs = PayoutCalculator.defaultBaseRates.keys.associateWith { bt ->
                    (rates[bt] ?: PayoutCalculator.defaultBaseRates[bt] ?: 0).toString()
                }
                val l2 = repository.getNumberLimits(periodId, 2)
                val l3 = repository.getNumberLimits(periodId, 3)
                _uiState.update { it.copy(isLoading = false, rateInputs = inputs, limits2 = l2, limits3 = l3) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "โหลดอัตราจ่ายไม่สำเร็จ") }
            }
        }
    }

    fun updateRateInput(bt: BetType, value: String) {
        _uiState.update { it.copy(rateInputs = it.rateInputs + (bt to value)) }
    }

    fun saveRates(periodId: Long, onMessage: (String) -> Unit) {
        val parsed = mutableMapOf<BetType, Int>()
        for ((bt, raw) in _uiState.value.rateInputs) {
            val v = InputValidator.parseNonNegativeInt(raw, bt.thaiLabel).getOrElse {
                onMessage(it.message ?: "อัตราจ่ายไม่ถูกต้อง")
                return
            }
            parsed[bt] = v
        }
        viewModelScope.launch {
            try {
                repository.savePayoutRates(periodId, parsed)
                onMessage("บันทึกอัตราจ่ายเรียบร้อย")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("บันทึกไม่สำเร็จ: ${e.message}")
            }
        }
    }

    fun addLimit(periodId: Long, digitLength: Int, rawNumber: String, rawMultiplier: String, onMessage: (String) -> Unit) {
        val num = LotteryNumber.tryParse(rawNumber, digitLength).getOrElse {
            onMessage(it.message ?: "เลขไม่ถูกต้อง")
            return
        }
        val mult = InputValidator.parseMultiplier(rawMultiplier).getOrElse {
            onMessage(it.message ?: "ตัวคูณไม่ถูกต้อง")
            return
        }
        viewModelScope.launch {
            try {
                repository.upsertNumberLimit(periodId, digitLength, num.value, mult)
                load(periodId)
                onMessage("เพิ่มเลขอั้น ${num.value} (${mult.stripTrailingZeros().toPlainString()}) แล้ว")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("เพิ่มเลขอั้นไม่สำเร็จ: ${e.message}")
            }
        }
    }

    fun deleteLimit(periodId: Long, digitLength: Int, numberText: String, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            try {
                repository.deleteNumberLimit(periodId, digitLength, numberText)
                load(periodId)
                onMessage("ลบเลขอั้น $numberText แล้ว")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("ลบเลขอั้นไม่สำเร็จ: ${e.message}")
            }
        }
    }
}

@Composable
fun RateLimitScreen(
    periodId: Long,
    dataVersion: Int,
    onDataChanged: () -> Unit,
    onShowMessage: (String) -> Unit,
    viewModel: RateLimitViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var limitDigitTab by remember { mutableIntStateOf(2) }
    var newNum by remember { mutableStateOf("") }
    var newMult by remember { mutableStateOf("0.5") }

    LaunchedEffect(periodId, dataVersion) {
        viewModel.load(periodId)
    }

    when {
        state.isLoading -> LoadingState()
        state.error != null -> ErrorRetryState(state.error ?: "") { viewModel.load(periodId) }
        else -> {
            val activeLimits = if (limitDigitTab == 2) state.limits2 else state.limits3
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "rates") {
                    Text("อัตราจ่ายพื้นฐาน (บาทต่อ 1 บาท)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    state.rateInputs.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { (bt, raw) ->
                                OutlinedTextField(
                                    value = raw,
                                    onValueChange = { viewModel.updateRateInput(bt, it) },
                                    label = { Text(bt.thaiLabel) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Button(
                        onClick = {
                            viewModel.saveRates(periodId) { msg ->
                                onDataChanged()
                                onShowMessage(msg)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("บันทึกอัตราจ่าย") }
                }

                item(key = "limits_header") {
                    Spacer(Modifier.height(8.dp))
                    Text("เลขอั้น (ตัวคูณ 0.0 – 1.0)", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = limitDigitTab == 2,
                            onClick = { limitDigitTab = 2 },
                            label = { Text("2 ตัว (${state.limits2.size})") },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                        FilterChip(
                            selected = limitDigitTab == 3,
                            onClick = { limitDigitTab = 3 },
                            label = { Text("3 ตัว (${state.limits3.size})") },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = newNum,
                            onValueChange = { if (it.length <= limitDigitTab) newNum = it },
                            label = { Text("เลข $limitDigitTab หลัก") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = newMult,
                            onValueChange = { newMult = it },
                            label = { Text("ตัวคูณ") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                viewModel.addLimit(periodId, limitDigitTab, newNum, newMult) { msg ->
                                    newNum = ""
                                    onDataChanged()
                                    onShowMessage(msg)
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("เพิ่ม") }
                    }
                }

                items(items = activeLimits, key = { "${it.digitLength}-${it.numberText}" }) { lim ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("เลข ${lim.numberText}", style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("× ${lim.multiplier.stripTrailingZeros().toPlainString()}", style = MaterialTheme.typography.bodyLarge.merge(TabularNumStyle), color = LottoColors.Warning)
                                Spacer(Modifier.width(8.dp))
                                IconButton(
                                    onClick = {
                                        viewModel.deleteLimit(periodId, lim.digitLength, lim.numberText) { msg ->
                                            onDataChanged()
                                            onShowMessage(msg)
                                        }
                                    },
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "ลบเลขอั้น", tint = LottoColors.Danger)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
