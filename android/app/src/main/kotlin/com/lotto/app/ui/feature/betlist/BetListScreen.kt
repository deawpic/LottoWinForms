package com.lotto.app.ui.feature.betlist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.lotto.app.ui.components.ConfirmClearDialog
import com.lotto.app.ui.components.EmptyState
import com.lotto.app.ui.components.ErrorRetryState
import com.lotto.app.ui.components.LoadingState
import com.lotto.app.ui.components.formatBaht
import com.lotto.app.ui.theme.LottoColors
import com.lotto.app.ui.theme.TabularNumStyle
import com.lotto.domain.enums.BetType
import com.lotto.domain.model.BetLine
import com.lotto.domain.repository.BackupService
import com.lotto.domain.repository.LottoRepository
import com.lotto.domain.service.ConfirmationTokenService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BetListUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val error: String? = null,
    val filterType: BetType? = null,
    val searchText: String = "",
    val lines: List<BetLine> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val clearToken: String? = null,
    val pendingSlipDelete: Long? = null,
)

@HiltViewModel
class BetListViewModel @Inject constructor(
    private val repository: LottoRepository,
    private val backupService: BackupService,
    private val tokenService: ConfirmationTokenService,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BetListUiState())
    val uiState: StateFlow<BetListUiState> = _uiState.asStateFlow()

    fun load(periodId: Long) {
        val s = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val query = s.searchText.trim()
                val isDigits = query.isNotEmpty() && query.all { it in '0'..'9' }
                val lines = repository.getBetLines(
                    periodId = periodId,
                    betType = s.filterType,
                    customerFilter = if (!isDigits && query.isNotEmpty()) query else null,
                    numberFilter = if (isDigits) query else null,
                )
                _uiState.update { it.copy(isLoading = false, lines = lines, selectedIds = emptySet()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "โหลดรายการโพยไม่สำเร็จ") }
            }
        }
    }

    fun setFilterType(periodId: Long, type: BetType?) {
        _uiState.update { it.copy(filterType = type) }
        load(periodId)
    }

    fun setSearchText(periodId: Long, text: String) {
        _uiState.update { it.copy(searchText = text) }
        load(periodId)
    }

    fun toggleSelect(lineId: Long) {
        _uiState.update { s ->
            val next = if (lineId in s.selectedIds) s.selectedIds - lineId else s.selectedIds + lineId
            s.copy(selectedIds = next)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
    }

    fun deleteLine(periodId: Long, lineId: Long, onDone: (String) -> Unit) {
        deleteLines(periodId, listOf(lineId), onDone)
    }

    fun deleteSelected(periodId: Long, onDone: (String) -> Unit) {
        val ids = _uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        deleteLines(periodId, ids, onDone)
    }

    private fun deleteLines(periodId: Long, ids: List<Long>, onDone: (String) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val res = repository.deleteBetLines(periodId, ids)
                _uiState.update { it.copy(isBusy = false, selectedIds = emptySet()) }
                load(periodId)
                onDone("ลบแล้ว ${res.deletedRows} รายการ (${formatBaht(res.deletedAmount)} บ.)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false) }
                onDone("ลบไม่สำเร็จ: ${e.message}")
            }
        }
    }

    fun askDeleteSlip(slipId: Long) {
        _uiState.update { it.copy(pendingSlipDelete = slipId) }
    }

    fun dismissDeleteSlip() {
        _uiState.update { it.copy(pendingSlipDelete = null) }
    }

    fun confirmDeleteSlip(periodId: Long, onDone: (String) -> Unit) {
        val slipId = _uiState.value.pendingSlipDelete ?: return
        _uiState.update { it.copy(pendingSlipDelete = null, isBusy = true) }
        viewModelScope.launch {
            try {
                val deleted = repository.deleteSlip(periodId, slipId)
                repository.logAudit(periodId, "DELETE_SLIP", "{\"slipId\":$slipId,\"rows\":$deleted}")
                _uiState.update { it.copy(isBusy = false) }
                load(periodId)
                onDone("ลบทั้งโพย #$slipId แล้ว ($deleted รายการ)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false) }
                onDone("ลบโพยไม่สำเร็จ: ${e.message}")
            }
        }
    }

    fun requestClearAll() {
        _uiState.update { it.copy(clearToken = tokenService.generate4DigitCode()) }
    }

    fun dismissClearAll() {
        _uiState.update { it.copy(clearToken = null) }
    }

    fun confirmClearAll(periodId: Long, onDone: (String) -> Unit) {
        val type = _uiState.value.filterType
        _uiState.update { it.copy(clearToken = null, isBusy = true) }
        viewModelScope.launch {
            try {
                backupService.createInternalBackup("pre_clear")
                val res = repository.clearBets(periodId, type)
                _uiState.update { it.copy(isBusy = false) }
                load(periodId)
                onDone("ล้างข้อมูลแล้ว ${res.deletedRows} รายการ (สำรองก่อนล้างอัตโนมัติ)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false) }
                onDone("ล้างข้อมูลไม่สำเร็จ: ${e.message}")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BetListScreen(
    periodId: Long,
    dataVersion: Int,
    onDataChanged: () -> Unit,
    onShowMessage: (String) -> Unit,
    viewModel: BetListViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(periodId, dataVersion) {
        viewModel.load(periodId)
    }

    state.clearToken?.let { code ->
        val scopeLabel = state.filterType?.thaiLabel ?: "ทั้งหมดในงวดนี้"
        ConfirmClearDialog(
            title = "ยืนยันการล้างข้อมูล",
            description = "คุณกำลังจะลบรายการ '$scopeLabel' (ระบบจะสำรองไฟล์ก่อนล้างอัตโนมัติ)",
            expectedCode = code,
            onConfirm = {
                viewModel.confirmClearAll(periodId) { msg ->
                    onDataChanged()
                    onShowMessage(msg)
                }
            },
            onDismiss = viewModel::dismissClearAll,
        )
    }

    state.pendingSlipDelete?.let { slipId ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteSlip,
            title = { Text("ลบทั้งโพย #$slipId") },
            text = { Text("ต้องการลบทุกรายการที่อยู่ในโพย #$slipId หรือไม่?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.confirmDeleteSlip(periodId) { msg ->
                            onDataChanged()
                            onShowMessage(msg)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LottoColors.Danger),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("ลบทั้งโพย") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDeleteSlip, modifier = Modifier.heightIn(min = 48.dp)) { Text("ยกเลิก") }
            },
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        // Multi-select action bar when items selected
        if (state.selectedIds.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFEE2E2)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("เลือกแล้ว ${state.selectedIds.size} รายการ", style = MaterialTheme.typography.titleMedium, color = LottoColors.Danger)
                    Row {
                        IconButton(onClick = viewModel::clearSelection) {
                            Icon(Icons.Default.Close, contentDescription = "ยกเลิกการเลือก")
                        }
                        Button(
                            onClick = {
                                viewModel.deleteSelected(periodId) { msg ->
                                    onDataChanged()
                                    onShowMessage(msg)
                                }
                            },
                            enabled = !state.isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = LottoColors.Danger),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("ลบที่เลือก (${state.selectedIds.size})")
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        // Filter row + clear button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.searchText,
                onValueChange = { viewModel.setSearchText(periodId, it) },
                label = { Text("ค้นหาลูกค้า หรือเลข") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = viewModel::requestClearAll,
                enabled = !state.isBusy && state.lines.isNotEmpty(),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "ล้างทั้งหมด", tint = LottoColors.Danger)
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = state.filterType == null,
                onClick = { viewModel.setFilterType(periodId, null) },
                label = { Text("ทั้งหมด") },
                modifier = Modifier.heightIn(min = 48.dp),
            )
            BetType.cutEligibleTypes.forEach { bt ->
                FilterChip(
                    selected = state.filterType == bt,
                    onClick = { viewModel.setFilterType(periodId, bt) },
                    label = { Text(bt.thaiLabel) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        when {
            state.isLoading -> LoadingState()
            state.error != null -> ErrorRetryState(state.error ?: "") { viewModel.load(periodId) }
            state.lines.isEmpty() -> EmptyState("ยังไม่มีรายการโพย", "กดที่แท็บ 'กรอกโพย' เพื่อเริ่มบันทึกโพยแรก")
            else -> {
                Text(
                    "แตะเพื่อเลือกหลายรายการ • กดค้างเพื่อลบทั้งโพย (${state.lines.size} แถว)",
                    style = MaterialTheme.typography.labelMedium,
                    color = LottoColors.TextSecondary,
                )
                Spacer(Modifier.height(4.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(items = state.lines, key = { it.id }) { line ->
                        val selected = line.id in state.selectedIds
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) Color(0xFFDBEAFE) else Color.White,
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = { viewModel.toggleSelect(line.id) },
                                    onLongClick = { viewModel.askDeleteSlip(line.slipId) },
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = selected,
                                    onCheckedChange = { viewModel.toggleSelect(line.id) },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            line.numberText,
                                            style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                                            color = LottoColors.PrimaryDark,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(line.betType.thaiLabel, style = MaterialTheme.typography.labelMedium, color = LottoColors.TextSecondary)
                                    }
                                    Text(
                                        "${line.customerName} • โพย #${line.slipId}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = LottoColors.TextSecondary,
                                    )
                                }
                                Text(
                                    "${formatBaht(line.amount)} บ.",
                                    style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                                    color = LottoColors.TextPrimary,
                                )
                                IconButton(
                                    onClick = {
                                        viewModel.deleteLine(periodId, line.id) { msg ->
                                            onDataChanged()
                                            onShowMessage(msg)
                                        }
                                    },
                                    enabled = !state.isBusy,
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "ลบรายการ", tint = LottoColors.Danger)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
