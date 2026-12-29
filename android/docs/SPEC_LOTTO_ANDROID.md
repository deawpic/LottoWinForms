# Product & Functional Specification (PRD): Migrate `LottoWinForms` → Native Android Mobile App (`LottoAndroid`)

> **Status**: Approved — Decisions Q1–Q5 Locked (`2026-12-30`: `1.a, 2.a, 3.a, 4.a, 5.a`)
> **Source Codebase**: `LottoWinForms` (`src/Lotto.Domain`, `src/Lotto.Application`, `src/Lotto.Infrastructure`, `src/Lotto.WinForms`) + `lotto_v3.xlsm` Golden Parity (`98/98 PASS`, `diff = 0`)
> **Target**: Native Android App (Kotlin + Jetpack Compose + Material Design 3 + Bundled SQLite)
> **Locked Project Root**: `android/` (แยกออกจาก WinForms `src/` และใช้ Gradle root ที่ `android/`)
> **Verification Standard**: Every table, entity, formula, and screen mapping in this document is grounded directly in the existing repository files under `src/` and `docs/` (Verified).

---

## 1. Overview, Objectives & Metrics

### 1.1 Problem Statement
`LottoWinForms` ย้ายระบบจาก `lotto_v3.xlsm` มาเป็น Windows Native App (`.NET 8.0-windows` LTS) สำเร็จแล้ว แต่ผู้ใช้งานยังจำเป็นต้องใช้งานนอกสถานที่หรือหน้างานจริงที่ไม่มีคอมพิวเตอร์ Windows:
1. **Mobility Gap**: คีย์โพย ดูยอดตัดส่ง ตรวจรางวัล และเช็กยอดหนี้ลูกค้านอกบ้านผ่านมือถือไม่ได้
2. **Touch Ergonomics**: หน้าจอ WinForms แบบตารางกว้างและคีย์บอร์ด `Enter` ไม่เหมาะกับการสัมผัสด้วยนิ้วมือเดียวบนสมาร์ทโฟน
3. **Cross-Device Data Continuity**: ผู้ใช้ต้องการสำรองไฟล์ `lotto.db` จาก Windows ไปกู้คืนบนมือถือ (และกลับกัน) เพื่อดู/ทำงานต่อได้แบบ Offline 100%

### 1.2 Target Outcome
สร้างแอปพลิเคชัน **Native Android (`.apk`)** แบบ Offline-First ที่:
- ให้ผลคำนวณตรงกับ `LottoWinForms` และ `lotto_v3.xlsm` **100% (98/98 PASS, `diff = 0`)**
- รองรับ **Binary Round-Trip `lotto.db`** ร่วมกับ Windows ได้โดยตรง (schema `STRICT` `user_version = 1` เดียวกัน)
- ปรับ UX ให้เป็น **Mobile-First / Touch-First** (Bottom Navigation + Custom Numeric Keypad + Swipe-to-Delete + High-Contrast Charts)
- ปลอดภัยและทำงานผ่าน Android Storage Access Framework (SAF) โดยไม่ขอสิทธิ์ storage เก่าที่เลิกใช้แล้ว

### 1.3 Success Metrics & Guardrail Metrics
| Category | Metric | Target | Verification Phase |
| :--- | :--- | :--- | :--- |
| **Success** | Formula Parity vs `lotto_v3.xlsm` & `LottoWinForms` | **98/98 PASS (`diff = 0`)** ครบ `NUM2`, `NUM2D`, `NUM3`, `NUM3D`, `NUM1-2`, `NUM1-3`, `PRIZE`, `Toad`/`111`/`Door19` | Phase 1 & Phase 6 |
| **Success** | Recalculation Latency (1,000 เลข 3 ตัว / 50,000 รายการขาย) | `< 50 ms` บนเครื่อง Android ระดับกลาง | Phase 1 & Phase 5 |
| **Success** | WinForms ↔ Android `lotto.db` Round-Trip | เปิด/แก้/บันทึก/สำรอง/กู้คืนข้ามแพลตฟอร์มได้โดย `PRAGMA integrity_check == "ok"` และยอดรวมตรงกันทุกสตางค์ | Phase 2 & Phase 6 |
| **Success** | Touch Fast-Entry Flow | กรอก 1 รายการด้วยแป้นตัวเลขเฉพาะทางจบได้ภายใน `<= 4` taps (หลังเลือกชื่อลูกค้า/โหมด) | Phase 4 |
| **Guardrail** | Zero Floating-Point Money | ใช้ `java.math.BigDecimal(String)` และ scaled integer `10_000L` เท่านั้น | Phase 1 & Review |
| **Guardrail** | Non-blocking Main Thread | งาน DB, SAF, ZIP/OOXML และคำนวณใหญ่รันบน `Dispatchers.IO` / `Dispatchers.Default` | Phase 2–5 |
| **Guardrail** | Safe Data Handling | `android:allowBackup="false"`, `PRAGMA integrity_check` + auto `pre_restore`, zero VBA execution | Phase 2 & Phase 6 |

### 1.4 Scope Boundary
- **In-Scope (v1.0)**:
  - **Project Root**: โค้ดและไฟล์โปรเจกต์ Android ทั้งหมดอยู่ที่ **`android/`** (`settings.gradle.kts`, `build.gradle.kts`, `gradlew`/`gradlew.bat`, `gradle/`, `core/`, `app/`, `tools/`)
  - ฟีเจอร์ครบทั้ง 13 เมนูจาก `LottoWinForms` (`MainForm` + 7 views + dialogs)
  - การจัดการหลายงวด (`DrawPeriod`), นำเข้า `.xlsm` แบบ Read-Only, สำรอง/กู้คืน `.db` ผ่าน SAF, ส่งออก `.xlsx` / `.pdf` และแชร์ผ่าน Android ShareSheet / `PrintManager`
  - ระบบลบโพยแบบกำหนดเองในเมนู 2.2 (Swipe-to-Delete, Multi-select, ลบทั้งโพย) พร้อมลบ orphan slip และบันทึก `audit_logs`
  - GitHub Actions CI build/release APK อัตโนมัติ (tag namespace `android-v*`)
- **Out-of-Scope (v1.0)**:
  - ระบบ Cloud Sync / Multi-user Real-time Backend
  - ระบบ OCR / แชทบอทดึงโพยจาก LINE อัตโนมัติ
  - ระบบรับชำระเงินออนไลน์ / โอนธนาคาร
  - รองรับ iOS (จำกัดเฉพาะ Android)

---

## 2. Complete Feature Migration Matrix (WinForms → Android)

| # | WinForms Module / Legacy Menu | Android Screen / Destination | Mobile Touch Interaction Adaptation |
| :---: | :--- | :--- | :--- |
| 0 | `MainForm` (Header + 13-item Rail) | `AppShell` (Bottom `NavigationBar` 5 hubs + Tablet `NavigationRail`/Drawer) | แสดงงวดปัจจุบันใน TopAppBar กดสลับ/สร้างงวดผ่าน Modal Bottom Sheet |
| 1 | `1. อัตราจ่าย / เลขอั้น` (`RateLimitView`) | `RateLimitScreen` (ในแท็บ **เพิ่มเติม**) | การ์ดอัตราจ่าย 7 ชนิด + Chip/List เลขอั้น 2 ตัว/3 ตัว พร้อม FAB เพิ่ม/Swipe ลบ |
| 2 | `2.1 กรอกโพย` (`FastEntryView`) | `FastEntryScreen` (แท็บ **กรอกโพย**) | **Custom Numeric Keypad** อยู่ใน thumb zone พร้อมปุ่มโหมด `บน/ล่าง/โต๊ด/กลับ/19 ประตู/วิ่ง` + แถบ Last Slip & ปุ่ม **Undo** |
| 3 | `2.2 ดูโพย` (`BetListView`) | `BetListScreen` (แท็บ **รายการ**) | `LazyColumn` filter chip (ประเภท/ลูกค้า/เลข) + **Swipe-to-Delete รายบรรทัด**, **Multi-select Contextual TopBar** (`ลบที่เลือก (X)`), และ **Long-Press เมนูลบทั้งโพย #Y** |
| 4 | `3. สรุปยอดขาย` (`SalesSummaryView`) | `SalesSummaryScreen` (ในแท็บ **เพิ่มเติม**) | การ์ด KPI 6 ประเภท + ยอด `toadAdjustment` + รายการยอดตามเลขเรียงมาก→น้อย |
| 5–10 | `4–9. ตัดส่ง` 6 ประเภท (`RiskCutView`) | `RiskCutScreen` (แท็บ **ตัดส่ง** + Filter Chips 6 ประเภท) | Segmented/Tab ชัดเจน 3 แท็บ: **ตาราง / กราฟ `Income's Analysis` / รายงานตัดส่ง** พร้อมปุ่มเปลี่ยน `rank` (Stepper/Dialog) และ Export/Share `.xlsx` |
| 11 | `10. สรุป รางวัล / กำไร-ขาดทุน` (`PrizeSummaryView`) | `PrizeSummaryScreen` (แท็บ **รางวัล**) | กรอกผลรางวัล 12 ช่องแบบ compact grid + ปุ่ม **`Max Case`** + ตารางเปรียบเทียบ 4 โหมด (`รับเองหมด`, `สูตร 1`, `สูตร 2`, `สูตร 3`) + Export/Share |
| 12 | `11. สรุป ยอดหนี้ ลูกค้า` (`CustomerLedgerView`) | `CustomerLedgerScreen` (ในแท็บ **เพิ่มเติม**) | KPI รวม (ยอดซื้อ/รางวัล/ลูกหนี้/เจ้าหนี้) + ช่องค้นหาลูกค้า + แตะดูรายละเอียดโพยรายบุคคล + PDF/ShareSheet |
| 13 | `PeriodManagerDialog` (`+ งวดใหม่`) | `PeriodManagerSheet` (Modal Bottom Sheet) | สลับงวด / สร้างงวดใหม่ / เปลี่ยนสถานะ `OPEN`, `SETTLED`, `ARCHIVED` |
| 14 | `ConfirmClearDialog` (CSPRNG 4 หลัก) | `ConfirmClearDialog` (Material 3 Dialog) | สุ่มรหัส 4 หลัก (`1000..9999`) ด้วย `SecureRandom` พร้อมบังคับสำรองข้อมูลก่อนล้าง |
| 15 | Header `นำเข้า .xlsm` (`LegacyXlsmImporter`) | `ImportXlsmLauncher` (SAF `OpenDocument`) | เลือกไฟล์ `.xlsm` จาก Downloads/Drive แบบ Read-Only (ไม่รัน VBA) แสดงสรุปผลนำเข้า |
| 16 | Header `สำรองข้อมูล` (`SqliteBackupService`) | `BackupLauncher` (SAF `CreateDocument`) | เลือกโฟลเดอร์/ชื่อไฟล์ปลายทางด้วย SAF แล้วสร้างไฟล์ `.db` ผ่าน `VACUUM INTO` |
| 17 | Header `กู้คืนข้อมูล` (`RestoreBackupAsync`) | `RestoreLauncher` (SAF `OpenDocument`) | ตรวจ `PRAGMA integrity_check == "ok"` + ตาราง `draw_periods` → **สำรอง `pre_restore` อัตโนมัติ** → สลับไฟล์และ reload |
| 18 | `ReportPrintService` + `ExcelExporters` | `PdfReportGenerator` + `XlsxExporter` + `PrintManager` + ShareSheet | ส่งออก `.xlsx` (formula-safe), สร้าง PDF พิมพ์หรือแชร์ผ่าน LINE/Files ด้วย `FileProvider` |

---

## 3. Mobile-First UX Adaptations

### 3.1 Information Architecture (5 Bottom Navigation Hubs)
1. **กรอกโพย** (`FastEntryScreen`) — หน้าเปิดเริ่มต้นเพื่อความเร็วในการรับโพย
2. **รายการ** (`BetListScreen`) — ตรวจ/ค้นหา/ลบโพย (เมนู 2.2)
3. **ตัดส่ง** (`RiskCutScreen`) — สลับ 6 ประเภท (`2บน`, `2ล่าง`, `3บน`, `3ล่าง`, `วิ่ง2`, `วิ่ง3`) ด้านบนด้วย horizontal Filter Chips
4. **รางวัล** (`PrizeSummaryScreen`) — กรอก 12 ช่องรางวัล, `Max Case`, เปรียบเทียบ 4 โหมด
5. **เพิ่มเติม** (`MoreHubScreen`) — รวม: อัตราจ่าย/เลขอั้น, สรุปยอดขาย, ยอดหนี้ลูกค้า, จัดการงวด, นำเข้า `.xlsm`, สำรองข้อมูล, กู้คืนข้อมูล, และตั้งค่าความเป็นส่วนตัว (`FLAG_SECURE`)

### 3.2 Touch-First Entry & Typography Rules
- ทุกปุ่ม/ไอคอน/chip มีพื้นที่สัมผัสขั้นต่ำ **`48.dp x 48.dp`**
- ตัวเลขเงินและเลขหวยใช้ **`fontFeatureSettings = "tnum"`** (tabular numerals) เพื่อให้อ่านคอลัมน์ตรงกัน
- ฟอนต์ภาษาไทยใช้ `Noto Sans Thai` (หรือ system fallback ที่ผ่านการตรวจไม่เกิดกล่องสี่เหลี่ยมทั้งใน UI และกราฟ) พร้อม line-height เผื่อสระบน-ล่าง
- ใช้หน่วย **`sp`** สำหรับข้อความและ **`dp`** สำหรับระยะ/ขนาด
- แท็บที่เลือกใช้สีพื้นเด่นชัด (`MaterialTheme.colorScheme.primary` + ข้อความขาวตัวหนา) แตกต่างจากแท็บที่ไม่ได้เลือกชัดเจน

---

## 4. Exact Domain & Binary Database Parity

### 4.1 Mathematical Parity (`BigDecimal` ↔ C# `decimal`)
- `keep = cutPayout.divide(effRate, ...).setScale(0, RoundingMode.DOWN)` (ตรงกับ `decimal.Truncate(cutPayout / effRate)` และ Excel `ROUNDDOWN`)
- `income = totalKeep - cutPayout`
- `perPerm = (toadAmount * (rateThreeToad / rateThreeUp)).setScale(4, RoundingMode.HALF_UP)` (ตรงกับ `MidpointRounding.AwayFromZero`)
- `toadAdjustment = toadAmount - (perPerm * perms.size)` (เช่น `Toad(123, 60)` = `60 - 72 = -12`, `Toad(338, 100)` = `100 - 60 = +40`)
- เลขตอง `111` มี permutation ไม่ซ้ำ = `1` ตัว (แก้บั๊ก Excel เดิม)
- `19 ประตู` ของเลข `5` = `19` ตัวไม่ซ้ำ
- เลขหวยคงรูป `String` เติมศูนย์นำหน้าเสมอ (`"00"`, `"005"`, `"7"`)

### 4.2 Binary SQLite `lotto.db` Interoperability
ใช้ schema **เหมือน `src/Lotto.Infrastructure/Persistence/SchemaMigrator.cs` 100%** (`PRAGMA user_version = 1`):
- 9 ตาราง `STRICT`: `draw_periods`, `payout_rates`, `number_limits`, `customers`, `bet_slips`, `bet_lines`, `risk_cut_configs`, `draw_results`, `audit_logs`
- 4 composite indexes: `idx_bet_lines_period_type_num`, `idx_bet_lines_period_customer`, `idx_bet_slips_period_created`, `idx_bet_lines_slip_id`
- `amount_scaled` และ `multiplier_bps` เก็บเป็น `INTEGER` คูณ `10_000L`

---

## 5. File I/O, Backup/Restore, Import/Export & Printing

- **SAF Only**: ไม่ใช้ `WRITE_EXTERNAL_STORAGE` หรือ hardcoded `/sdcard/`
- **Backup**: `VACUUM INTO` ไปไฟล์ชั่วคราวใน `cacheDir` → copy ออกผ่าน `CreateDocument` URI
- **Restore**: `OpenDocument` URI → copy ลง `cacheDir` → เปิด read-only ตรวจ `PRAGMA integrity_check == "ok"` + ตาราง `draw_periods` → สำรองไฟล์ปัจจุบันเป็น `pre_restore` อัตโนมัติ → ปิด connection pool → ลบ `-wal`/`-shm` → สลับไฟล์แบบ atomic → reopen & log `RESTORE_BACKUP`
- **Import `.xlsm`**: อ่านเฉพาะ `xl/worksheets/*.xml` และ `xl/sharedStrings.xml` ด้วย `ZipInputStream` + `XmlPullParser` (จำกัดขนาดกัน ZIP bomb, ปิด XXE, ข้าม `xl/vbaProject.bin` ทั้งหมด)
- **Export `.xlsx`**: ป้องกัน formula injection โดยเติม `'` นำหน้าข้อความที่ขึ้นต้นด้วย `=`, `+`, `-`, `@`, `\t`, `\r`
- **Print & Share**: สร้าง PDF ด้วย `android.graphics.pdf.PdfDocument` → พิมพ์ผ่าน `PrintManager` หรือแชร์ด้วย `FileProvider` (`FLAG_GRANT_READ_URI_PERMISSION`)

---

## 6. Locked Decisions (Approved 2026-12-30: `1.a, 2.a, 3.a, 4.a, 5.a`)

| ID | หัวข้อการตัดสินใจ | ตัวเลือก | คำแนะนำ |
| :--- | :--- | :--- | :--- |
| **Q1** | **Target Tech Stack** | **a)** Native Android — **Kotlin + Jetpack Compose + Material 3** *(เครื่องมี OpenJDK 21 + Android SDK พร้อมแล้ว)*<br>**b)** `.NET MAUI` *(แชร์โค้ด C# `Lotto.Domain`/`Application` เดิมได้ตรง ๆ แต่ต้องติดตั้ง MAUI workload เพิ่ม)* | **(Recommended) a** |
| **Q2** | **Minimum Android Version** | **a)** `minSdk 26` (Android 8.0+, รองรับอุปกรณ์ ~97%, `targetSdk 36` ตาม SDK `android-36` ที่ติดตั้งอยู่)<br>**b)** `minSdk 29` (Android 10+) | **(Recommended) a** |
| **Q3** | **Database Compatibility** | **a)** **100% WinForms `lotto.db` Binary Round-Trip** (Bundled SQLite + schema `STRICT` `user_version = 1` เดียวกัน นำ backup ข้ามเครื่อง PC ↔ มือถือได้)<br>**b)** Standalone Android Room Schema (แยกจาก PC) | **(Recommended) a** |
| **Q4** | **Printing & Sharing Output** | **a)** Export `.xlsx` + สร้าง **PDF** (`PdfDocument` / `PrintManager`) + System **ShareSheet** (แชร์เข้า LINE/Files)<br>**b)** เพิ่มระบบพิมพ์ใบเสร็จ **Bluetooth Thermal Printer (ESC/POS)** ใน v1.0 | **(Recommended) a** |
| **Q5** | **Distribution & GitHub CI** | **a)** GitHub Actions auto-build signed **APK** (+ SHA-256) อัปโหลดขึ้น GitHub Releases (`android-v*` tags)<br>**b)** Google Play **AAB** Bundle | **(Recommended) a** |
