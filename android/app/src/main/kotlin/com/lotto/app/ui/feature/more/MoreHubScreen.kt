package com.lotto.app.ui.feature.more

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.lotto.app.ui.SessionUiState
import com.lotto.app.ui.theme.LottoColors

@Composable
fun MoreHubScreen(
    session: SessionUiState,
    onOpenRateLimit: () -> Unit,
    onOpenSalesSummary: () -> Unit,
    onOpenCustomerLedger: () -> Unit,
    onOpenPeriodSheet: () -> Unit,
    onImportXlsm: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onTogglePrivacy: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "sec_menus") {
            Text("เมนูข้อมูลและรายงาน", style = MaterialTheme.typography.titleMedium)
        }
        item(key = "rate") { MenuTile(Icons.Default.Tune, "1. อัตราจ่าย / เลขอั้น", "กำหนดเรทจ่ายและตัวคูณเลขอั้น 2/3 ตัว", onClick = onOpenRateLimit) }
        item(key = "sales") { MenuTile(Icons.Default.BarChart, "3. สรุปยอดขาย", "ยอดขายรวม 6 ประเภท + ปรับโต๊ด", onClick = onOpenSalesSummary) }
        item(key = "ledger") { MenuTile(Icons.Default.AccountBalanceWallet, "11. สรุปยอดหนี้ลูกค้า", "ยอดซื้อ รางวัล และคงเหลือสุทธิรายคน", onClick = onOpenCustomerLedger) }

        item(key = "sec_data") {
            Spacer(Modifier.height(6.dp))
            Text("จัดการงวดและสำรองข้อมูล", style = MaterialTheme.typography.titleMedium)
        }
        item(key = "period") {
            MenuTile(
                Icons.Default.CalendarMonth,
                "จัดการงวดหวย",
                "งวดปัจจุบัน: ${session.activePeriod?.title ?: "-"} (${session.periods.size} งวด)",
                onClick = onOpenPeriodSheet,
            )
        }
        item(key = "import") {
            MenuTile(Icons.Default.CloudUpload, "นำเข้าไฟล์ .xlsm", "อ่านอย่างเดียว (ไม่รัน Macro/VBA)", enabled = !session.isBusy, onClick = onImportXlsm)
        }
        item(key = "backup") {
            MenuTile(
                Icons.Default.Save,
                "สำรองข้อมูล (Backup)",
                session.lastBackupText?.let { "สำรองล่าสุด: $it" } ?: "เลือกตำแหน่งจัดเก็บไฟล์ .db (ใช้ร่วมกับ Windows ได้)",
                enabled = !session.isBusy,
                onClick = onBackup,
            )
        }
        item(key = "restore") {
            MenuTile(
                Icons.Default.Restore,
                "กู้คืนข้อมูล (Restore)",
                "ตรวจสอบ integrity_check + สำรองไฟล์เดิมอัตโนมัติก่อนสลับ",
                tint = LottoColors.Warning,
                enabled = !session.isBusy,
                onClick = onRestore,
            )
        }

        item(key = "sec_sec") {
            Spacer(Modifier.height(6.dp))
            Text("ความเป็นส่วนตัว", style = MaterialTheme.typography.titleMedium)
        }
        item(key = "privacy") {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = LottoColors.Primary)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ป้องกันการจับภาพหน้าจอ (FLAG_SECURE)", style = MaterialTheme.typography.bodyLarge)
                        Text("ซ่อนข้อมูลโพยในหน้า Recents และบล็อกสกรีนช็อต", style = MaterialTheme.typography.labelMedium, color = LottoColors.TextSecondary)
                    }
                    Switch(checked = session.privacySecureEnabled, onCheckedChange = { onTogglePrivacy() })
                }
            }
        }
    }
}

@Composable
private fun MenuTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color = LottoColors.Primary,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = tint)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) LottoColors.TextPrimary else LottoColors.TextSecondary)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = LottoColors.TextSecondary)
            }
        }
    }
}
