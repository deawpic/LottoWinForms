package com.lotto.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lotto.domain.enums.PeriodStatus
import com.lotto.domain.model.BetTotals
import com.lotto.domain.model.DrawPeriod
import com.lotto.domain.repository.BackupService
import com.lotto.domain.repository.LegacyXlsmImporter
import com.lotto.domain.repository.LottoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.math.BigDecimal
import javax.inject.Inject

data class SessionUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val periods: List<DrawPeriod> = emptyList(),
    val activePeriod: DrawPeriod? = null,
    val totals: BetTotals = BetTotals(0, BigDecimal.ZERO),
    val lastBackupText: String? = null,
    val dataVersion: Int = 0,
    val privacySecureEnabled: Boolean = false,
    val errorMessage: String? = null,
)

sealed interface SessionEvent {
    data class ShowMessage(val message: String) : SessionEvent
    data class ShareFile(val intent: Intent) : SessionEvent
}

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val repository: LottoRepository,
    private val backupService: BackupService,
    private val xlsmImporter: LegacyXlsmImporter,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    private val _events = Channel<SessionEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        initialize()
    }

    fun initialize() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                repository.initializeDatabase()
                val periods = repository.getPeriods()
                val active = periods.firstOrNull()
                val totals = if (active != null) repository.getBetTotals(active.id) else BetTotals(0, BigDecimal.ZERO)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        periods = periods,
                        activePeriod = active,
                        totals = totals,
                        lastBackupText = backupService.getLastBackupTimeText(),
                        dataVersion = it.dataVersion + 1,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, errorMessage = e.message ?: "โหลดฐานข้อมูลไม่สำเร็จ") }
            }
        }
    }

    fun selectPeriod(periodId: Long) {
        val target = _uiState.value.periods.firstOrNull { it.id == periodId } ?: return
        viewModelScope.launch {
            try {
                val totals = repository.getBetTotals(target.id)
                _uiState.update {
                    it.copy(activePeriod = target, totals = totals, dataVersion = it.dataVersion + 1)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(SessionEvent.ShowMessage("สลับงวดไม่สำเร็จ: ${e.message}"))
            }
        }
    }

    fun createPeriod(code: String, title: String) {
        if (code.isBlank() || title.isBlank()) {
            viewModelScope.launch { _events.send(SessionEvent.ShowMessage("กรุณากรอกรหัสงวดและชื่องวด")) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val created = repository.createPeriod(code, title)
                val periods = repository.getPeriods()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        periods = periods,
                        activePeriod = created,
                        totals = BetTotals(0, BigDecimal.ZERO),
                        dataVersion = it.dataVersion + 1,
                    )
                }
                _events.send(SessionEvent.ShowMessage("สร้างงวด '${created.title}' เรียบร้อย"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false) }
                _events.send(SessionEvent.ShowMessage("สร้างงวดไม่สำเร็จ: ${e.message}"))
            }
        }
    }

    fun updatePeriodStatus(periodId: Long, status: PeriodStatus) {
        viewModelScope.launch {
            try {
                repository.updatePeriodStatus(periodId, status)
                val periods = repository.getPeriods()
                val active = periods.firstOrNull { it.id == _uiState.value.activePeriod?.id } ?: periods.firstOrNull()
                _uiState.update { it.copy(periods = periods, activePeriod = active, dataVersion = it.dataVersion + 1) }
                _events.send(SessionEvent.ShowMessage("เปลี่ยนสถานะงวดเป็น '${status.thaiLabel}'"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(SessionEvent.ShowMessage("อัปเดตสถานะไม่สำเร็จ: ${e.message}"))
            }
        }
    }

    fun notifyDataChanged() {
        val period = _uiState.value.activePeriod ?: return
        viewModelScope.launch {
            try {
                val totals = repository.getBetTotals(period.id)
                _uiState.update { it.copy(totals = totals, dataVersion = it.dataVersion + 1) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun exportBackupToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val out = context.contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("ไม่สามารถเปิดไฟล์ปลายทางได้")
                val fileName = backupService.exportBackupToStream("manual", out)
                _uiState.update { it.copy(isBusy = false, lastBackupText = backupService.getLastBackupTimeText()) }
                _events.send(SessionEvent.ShowMessage("สำรองข้อมูลสำเร็จ: $fileName"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false) }
                _events.send(SessionEvent.ShowMessage("สำรองข้อมูลไม่สำเร็จ: ${e.message}"))
            }
        }
    }

    fun restoreBackupFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("ไม่สามารถเปิดไฟล์ที่เลือกได้")
                val preRestore = backupService.restoreBackupFromStream(input)
                repository.initializeDatabase()
                val periods = repository.getPeriods()
                val active = periods.firstOrNull()
                val totals = if (active != null) repository.getBetTotals(active.id) else BetTotals(0, BigDecimal.ZERO)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        periods = periods,
                        activePeriod = active,
                        totals = totals,
                        dataVersion = it.dataVersion + 1,
                    )
                }
                val note = if (preRestore.isNotBlank()) " (สำรองไฟล์เดิมอัตโนมัติแล้ว)" else ""
                _events.send(SessionEvent.ShowMessage("กู้คืนข้อมูลสำเร็จ$note"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false) }
                _events.send(SessionEvent.ShowMessage("กู้คืนข้อมูลไม่สำเร็จ: ${e.message}"))
            }
        }
    }

    fun importXlsmFromUri(context: Context, uri: Uri) {
        val period = _uiState.value.activePeriod ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("ไม่สามารถเปิดไฟล์ .xlsm ได้")
                val summary = xlsmImporter.import(input, period.id, replaceExistingImports = true)
                val totals = repository.getBetTotals(period.id)
                _uiState.update { it.copy(isBusy = false, totals = totals, dataVersion = it.dataVersion + 1) }
                val msg = if (summary.payoutRatesImported == 0 && summary.limitsImported == 0) {
                    "นำเข้าสำเร็จ: โพย ${summary.betLinesImported} รายการ (ใช้อัตราจ่ายและเลขอั้นเดิม)"
                } else {
                    "นำเข้าสำเร็จ: อัตรา ${summary.payoutRatesImported}, อั้น ${summary.limitsImported}, โพย ${summary.betLinesImported} รายการ"
                }
                _events.send(SessionEvent.ShowMessage(msg))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false) }
                _events.send(SessionEvent.ShowMessage("นำเข้า .xlsm ไม่สำเร็จ: ${e.message}"))
            }
        }
    }

    fun togglePrivacySecure() {
        _uiState.update { it.copy(privacySecureEnabled = !it.privacySecureEnabled) }
    }

    fun buildShareIntent(context: Context, fileName: String, mimeType: String, writer: suspend (java.io.OutputStream) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val sharedDir = File(context.cacheDir, "shared").apply { mkdirs() }
                val target = File(sharedDir, fileName)
                target.outputStream().use { out -> writer(out) }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                _uiState.update { it.copy(isBusy = false) }
                _events.send(SessionEvent.ShareFile(Intent.createChooser(intent, "แชร์รายงาน")))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false) }
                _events.send(SessionEvent.ShowMessage("สร้างไฟล์รายงานไม่สำเร็จ: ${e.message}"))
            }
        }
    }

    fun showMessage(msg: String) {
        viewModelScope.launch { _events.send(SessionEvent.ShowMessage(msg)) }
    }
}
