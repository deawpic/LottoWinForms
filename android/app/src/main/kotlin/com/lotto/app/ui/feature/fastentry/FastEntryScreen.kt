package com.lotto.app.ui.feature.fastentry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lotto.app.ui.theme.LottoColors
import com.lotto.app.ui.theme.TabularNumStyle
import com.lotto.domain.enums.BetType
import com.lotto.domain.enums.EntryMode
import com.lotto.domain.repository.LottoRepository
import com.lotto.domain.service.NumberExpansionService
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
import java.math.BigDecimal
import javax.inject.Inject

enum class ActiveField { NUMBER, AMOUNT1, AMOUNT2, AMOUNT3 }

data class FastEntryUiState(
    val mode: EntryMode = EntryMode.TwoDirect,
    val customerName: String = "",
    val numberInput: String = "",
    val amount1Input: String = "", // บน / วิ่ง2
    val amount2Input: String = "", // ล่าง / โต๊ด / วิ่ง3
    val amount3Input: String = "", // 3 ตัวล่าง
    val activeField: ActiveField = ActiveField.NUMBER,
    val isSubmitting: Boolean = false,
    val errorText: String? = null,
    val lastSlipSummary: String? = null,
)

@HiltViewModel
class FastEntryViewModel @Inject constructor(
    private val repository: LottoRepository,
    private val expansionService: NumberExpansionService,
) : ViewModel() {

    private val _uiState = MutableStateFlow(FastEntryUiState())
    val uiState: StateFlow<FastEntryUiState> = _uiState.asStateFlow()

    fun setMode(mode: EntryMode) {
        _uiState.update {
            it.copy(
                mode = mode,
                numberInput = "",
                amount1Input = "",
                amount2Input = "",
                amount3Input = "",
                activeField = ActiveField.NUMBER,
                errorText = null,
            )
        }
    }

    fun setCustomerName(name: String) {
        _uiState.update { it.copy(customerName = name) }
    }

    fun setActiveField(field: ActiveField) {
        _uiState.update { it.copy(activeField = field, errorText = null) }
    }

    fun onDigitPressed(digit: String) {
        _uiState.update { s ->
            val maxLen = when (s.activeField) {
                ActiveField.NUMBER -> when (s.mode) {
                    EntryMode.TwoDirect -> 2
                    EntryMode.ThreeDirectToad, EntryMode.ThreePerm -> 3
                    EntryMode.Run, EntryMode.Door19 -> 1
                    EntryMode.ImportXlsm -> 3
                }
                else -> 8
            }
            when (s.activeField) {
                ActiveField.NUMBER -> if (s.numberInput.length < maxLen) {
                    val next = s.numberInput + digit
                    // Auto-advance to amount when required digit length reached
                    val nextField = if (next.length == maxLen) ActiveField.AMOUNT1 else ActiveField.NUMBER
                    s.copy(numberInput = next, activeField = nextField, errorText = null)
                } else s
                ActiveField.AMOUNT1 -> if (s.amount1Input.length < maxLen) s.copy(amount1Input = s.amount1Input + digit, errorText = null) else s
                ActiveField.AMOUNT2 -> if (s.amount2Input.length < maxLen) s.copy(amount2Input = s.amount2Input + digit, errorText = null) else s
                ActiveField.AMOUNT3 -> if (s.amount3Input.length < maxLen) s.copy(amount3Input = s.amount3Input + digit, errorText = null) else s
            }
        }
    }

    fun onBackspace() {
        _uiState.update { s ->
            when (s.activeField) {
                ActiveField.NUMBER -> s.copy(numberInput = s.numberInput.dropLast(1))
                ActiveField.AMOUNT1 -> s.copy(amount1Input = s.amount1Input.dropLast(1))
                ActiveField.AMOUNT2 -> s.copy(amount2Input = s.amount2Input.dropLast(1))
                ActiveField.AMOUNT3 -> s.copy(amount3Input = s.amount3Input.dropLast(1))
            }
        }
    }

    fun onNextField() {
        _uiState.update { s ->
            val next = when (s.activeField) {
                ActiveField.NUMBER -> ActiveField.AMOUNT1
                ActiveField.AMOUNT1 -> ActiveField.AMOUNT2
                ActiveField.AMOUNT2 -> if (s.mode == EntryMode.ThreeDirectToad) ActiveField.AMOUNT3 else ActiveField.NUMBER
                ActiveField.AMOUNT3 -> ActiveField.NUMBER
            }
            s.copy(activeField = next)
        }
    }

    fun onClearInputs() {
        _uiState.update {
            it.copy(numberInput = "", amount1Input = "", amount2Input = "", amount3Input = "", activeField = ActiveField.NUMBER, errorText = null)
        }
    }

    fun submit(periodId: Long, onSuccess: () -> Unit) {
        val s = _uiState.value
        val digits = when (s.mode) {
            EntryMode.TwoDirect -> 2
            EntryMode.ThreeDirectToad, EntryMode.ThreePerm -> 3
            EntryMode.Run, EntryMode.Door19 -> 1
            EntryMode.ImportXlsm -> 2
        }
        val numParsed = LotteryNumber.tryParse(s.numberInput, digits)
            .getOrElse { e ->
                _uiState.update { it.copy(errorText = e.message) }
                return
            }

        val a1 = InputValidator.parsePositiveAmount(s.amount1Input, allowZero = true).getOrElse {
            _uiState.update { st -> st.copy(errorText = it.message) }
            return
        }
        val a2 = InputValidator.parsePositiveAmount(s.amount2Input, allowZero = true).getOrElse {
            _uiState.update { st -> st.copy(errorText = it.message) }
            return
        }
        val a3 = InputValidator.parsePositiveAmount(s.amount3Input, allowZero = true).getOrElse {
            _uiState.update { st -> st.copy(errorText = it.message) }
            return
        }

        if (a1.compareTo(BigDecimal.ZERO) == 0 && a2.compareTo(BigDecimal.ZERO) == 0 && a3.compareTo(BigDecimal.ZERO) == 0) {
            _uiState.update { it.copy(errorText = "กรุณากรอกจำนวนเงินอย่างน้อย 1 ช่อง") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorText = null) }
            try {
                val rates = repository.getPayoutRates(periodId)
                val rate3Up = BigDecimal.valueOf((rates[BetType.ThreeUp] ?: PayoutCalculator.defaultBaseRates[BetType.ThreeUp] ?: 500).toLong())
                val rate3Toad = BigDecimal.valueOf((rates[BetType.ThreeToad] ?: PayoutCalculator.defaultBaseRates[BetType.ThreeToad] ?: 100).toLong())

                val drafts = when (s.mode) {
                    EntryMode.TwoDirect -> expansionService.expandTwoDigit(numParsed.value, a1, a2)
                    EntryMode.ThreeDirectToad -> expansionService.expandThreeDigitWithToad(numParsed.value, a1, a2, a3, rate3Up, rate3Toad)
                    EntryMode.ThreePerm -> expansionService.expandThreeDigitPerm(numParsed.value, a1, a2)
                    EntryMode.Run -> expansionService.expandRun(numParsed.value, a1, a2)
                    EntryMode.Door19 -> expansionService.expandDoor19(numParsed.value, a1, a2)
                    EntryMode.ImportXlsm -> emptyList()
                }
                if (drafts.isEmpty()) {
                    _uiState.update { it.copy(isSubmitting = false, errorText = "ไม่พบรายการที่จะบันทึก") }
                    return@launch
                }

                val rawInput = "${s.mode.dbCode}:${numParsed.value}|$a1|$a2|$a3"
                val cust = s.customerName.trim().ifBlank { "ลูกค้าทั่วไป" }
                repository.insertSlipWithLines(periodId, cust, s.mode, rawInput, drafts)
                val totalAmt = drafts.fold(BigDecimal.ZERO) { acc, d -> acc.add(d.amount) }

                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        numberInput = "",
                        amount1Input = "",
                        amount2Input = "",
                        amount3Input = "",
                        activeField = ActiveField.NUMBER,
                        lastSlipSummary = "บันทึกแล้ว: $cust • ${numParsed.value} (${drafts.size} รายการ, ${totalAmt.stripTrailingZeros().toPlainString()} บ.)",
                    )
                }
                onSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSubmitting = false, errorText = e.message ?: "บันทึกไม่สำเร็จ") }
            }
        }
    }

    fun undoLastSlip(periodId: Long, onDone: (Int) -> Unit) {
        viewModelScope.launch {
            try {
                val deleted = repository.deleteLastSlip(periodId)
                _uiState.update { it.copy(lastSlipSummary = if (deleted > 0) "ยกเลิกโพยล่าสุดแล้ว ($deleted รายการ)" else "ไม่มีโพยให้ยกเลิก") }
                onDone(deleted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(errorText = e.message) }
            }
        }
    }
}

@Composable
fun FastEntryScreen(
    periodId: Long,
    onDataChanged: () -> Unit,
    onShowMessage: (String) -> Unit,
    viewModel: FastEntryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(periodId) {
        viewModel.onClearInputs()
    }

    val (label1, label2, label3) = when (state.mode) {
        EntryMode.TwoDirect -> Triple("2 ตัวบน", "2 ตัวล่าง", null)
        EntryMode.ThreeDirectToad -> Triple("3 ตัวตรง", "3 ตัวโต๊ด", "3 ตัวล่าง")
        EntryMode.ThreePerm -> Triple("กลับบน", "กลับล่าง", null)
        EntryMode.Run -> Triple("วิ่ง 2 ตัว", "วิ่ง 3 ตัว", null)
        EntryMode.Door19 -> Triple("19 ประตูบน", "19 ประตูล่าง", null)
        EntryMode.ImportXlsm -> Triple("บน", "ล่าง", null)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            // Mode chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    EntryMode.TwoDirect to "2 ตัว",
                    EntryMode.ThreeDirectToad to "3 ตัว/โต๊ด",
                    EntryMode.ThreePerm to "กลับ 3 ตัว",
                    EntryMode.Door19 to "19 ประตู",
                    EntryMode.Run to "วิ่ง",
                ).forEach { (m, label) ->
                    FilterChip(
                        selected = state.mode == m,
                        onClick = { viewModel.setMode(m) },
                        label = { Text(label) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Customer name input (compact)
            OutlinedTextField(
                value = state.customerName,
                onValueChange = viewModel::setCustomerName,
                label = { Text("ชื่อลูกค้า (เว้นว่าง = ลูกค้าทั่วไป)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(8.dp))

            // Active entry display boxes
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EntryBox(
                    label = "เลข",
                    value = state.numberInput.ifEmpty { "-" },
                    selected = state.activeField == ActiveField.NUMBER,
                    onClick = { viewModel.setActiveField(ActiveField.NUMBER) },
                    modifier = Modifier.weight(1f),
                )
                EntryBox(
                    label = label1,
                    value = state.amount1Input.ifEmpty { "0" },
                    selected = state.activeField == ActiveField.AMOUNT1,
                    onClick = { viewModel.setActiveField(ActiveField.AMOUNT1) },
                    modifier = Modifier.weight(1f),
                )
                EntryBox(
                    label = label2,
                    value = state.amount2Input.ifEmpty { "0" },
                    selected = state.activeField == ActiveField.AMOUNT2,
                    onClick = { viewModel.setActiveField(ActiveField.AMOUNT2) },
                    modifier = Modifier.weight(1f),
                )
                if (label3 != null) {
                    EntryBox(
                        label = label3,
                        value = state.amount3Input.ifEmpty { "0" },
                        selected = state.activeField == ActiveField.AMOUNT3,
                        onClick = { viewModel.setActiveField(ActiveField.AMOUNT3) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (state.errorText != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    state.errorText ?: "",
                    color = LottoColors.Danger,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            // Last slip + Undo bar
            if (state.lastSlipSummary != null) {
                Spacer(Modifier.height(6.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFECFDF5)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            state.lastSlipSummary ?: "",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF065F46),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                viewModel.undoLastSlip(periodId) { deleted ->
                                    if (deleted > 0) {
                                        onDataChanged()
                                        onShowMessage("ยกเลิกโพยล่าสุดแล้ว ($deleted รายการ)")
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "ยกเลิกโพยล่าสุด")
                            Spacer(Modifier.padding(2.dp))
                            Text("Undo")
                        }
                    }
                }
            }
        }

        // Custom Thumb-Zone Numeric Keypad
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val rows = listOf(
                listOf("7", "8", "9"),
                listOf("4", "5", "6"),
                listOf("1", "2", "3"),
            )
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    row.forEach { d ->
                        KeypadButton(d, onClick = { viewModel.onDigitPressed(d) }, modifier = Modifier.weight(1f))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                KeypadButton("ล้าง", onClick = viewModel::onClearInputs, containerColor = LottoColors.TabUnselected, modifier = Modifier.weight(1f))
                KeypadButton("0", onClick = { viewModel.onDigitPressed("0") }, modifier = Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = LottoColors.TabUnselected,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clickable { viewModel.onBackspace() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "ลบ")
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = viewModel::onNextField,
                    colors = ButtonDefaults.buttonColors(containerColor = LottoColors.NavDark),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Text("ช่องถัดไป", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { viewModel.submit(periodId, onDataChanged) },
                    enabled = !state.isSubmitting,
                    colors = ButtonDefaults.buttonColors(containerColor = LottoColors.Success),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(52.dp),
                ) {
                    Text(if (state.isSubmitting) "กำลังบันทึก..." else "บันทึกโพย", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun EntryBox(
    label: String,
    value: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) Color(0xFFFEF9C3) else Color.White
    val borderColor = if (selected) LottoColors.Primary else LottoColors.Border
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(width = if (selected) 2.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = LottoColors.TextSecondary)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleLarge.merge(TabularNumStyle),
            color = LottoColors.TextPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun KeypadButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.White,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        shadowElevation = 1.dp,
        modifier = modifier
            .height(52.dp)
            .border(1.dp, LottoColors.Border, RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text,
                style = MaterialTheme.typography.titleLarge.merge(TabularNumStyle),
                color = LottoColors.TextPrimary,
            )
        }
    }
}
