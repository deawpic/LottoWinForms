# Product & Functional Specification (PRD): Migrate `lotto_v3.xlsm` → Native Windows WinForms App

> **Status**: Approved — Decisions Locked (`2026-12-28`, ยังไม่เริ่ม Migrate โค้ด C#/.NET)
> **Source Artifact**: `lotto_v3.xlsm` (918,148 bytes, 27 worksheets, 11 VBA modules, ActiveX controls)
> **Target**: Native Windows Desktop Application (C# / .NET WinForms + SQLite)
> **Verification Standard**: Every formula, cell range, VBA sub, and cached number in this document was extracted directly from `lotto_v3.xlsm` XML and decompressed `xl/vbaProject.bin` (Verified).

---

## 1. Overview, Objectives & Metrics

### 1.1 Problem Statement
`lotto_v3.xlsm` เป็นระบบจัดการโพยหวยและตัดส่งความเสี่ยงที่ทำงานใน Excel Macro-enabled Workbook ซึ่งมีข้อจำกัดสำคัญ:
1. **Performance Bottleneck**: สูตร `SUMIF(SELL!$B$29:$B$1048576, ...)` สแกนทั้งคอลัมน์ 1,048,576 แถว และต้องเรียก `Worksheet_Activate()` คัดลอก-วาง-เรียงลำดับทุกครั้งที่สลับชีต
2. **Macro / ActiveX / COM Fragility**: พึ่งพา VBA, ActiveX `ScrollBar` (`MSForms.ScrollBar`), `CommandButton1`, `Application.SendKeys`, `Application.OnKey "{ENTER}"`, และ Microsoft Excel บนเครื่องผู้ใช้
3. **Single-Period & Destructive Clear**: เก็บข้อมูลได้เพียงงวดเดียว การล้างข้อมูลใช้ `ClearContents` ทับทันที ไม่มีประวัติย้อนหลังหรือระบบ Undo/Audit
4. **Hardcoded WMI DRM**: `Module7.chktrial()` ล็อกการใช้งานด้วย HDD Serial + MAC Address + ไฟล์ `C:\ProgramData\lotto_<hddsn>.txt` และรหัสผ่าน Protect Sheet `"1234"`
5. **Known Calculation Edge-Cases**: มีบั๊กใน VBA/Excel เมื่อกรอกเลขตอง (เช่น `111`), สุ่มรหัสยืนยัน 3-4 หลัก (`100..9999`), และช่องว่างจากการปัดเศษ `ROUNDDOWN`

### 1.2 Target Outcome
สร้างแอปพลิเคชัน Windows Native (`.exe` WinForms) แบบ Offline-First ที่:
- ทำงานเทียบเท่า (Parity 100%) กับฟังก์ชันหลักและสูตรคำนวณทั้งหมดของ `lotto_v3.xlsm`
- ไม่ต้องติดตั้ง Microsoft Excel หรือใช้ COM Interop ในการทำงานปกติและส่งออกไฟล์ `.xlsx`
- เก็บข้อมูลหลายงวดอย่างปลอดภัยใน SQLite (WAL mode) พร้อมระบบสำรองข้อมูล (Backup) และ Audit Log
- ปรับปรุง UX การกรอกโพยแบบ Keyboard-first ให้เร็วและป้องกันความผิดพลาดมากกว่า Excel

### 1.3 Success Metrics & Guardrail Metrics
| Category | Metric | Target | Observation Window |
| :--- | :--- | :--- | :--- |
| **Success** | Formula Parity vs `lotto_v3.xlsm` Golden Fixtures | 100% ตรงทุกสูตร (`NUM2`, `NUM2D`, `NUM3`, `NUM3D`, `NUM1-2`, `NUM1-3`, `PRIZE`, `DB`) | Phase 1 & Phase 6 |
| **Success** | Recalculation Latency (1,000 เลข 3 ตัว / 50,000 รายการขาย) | `< 50 ms` (เทียบกับ Excel ที่กระตุกหลายวินาที) | Phase 1 & Phase 5 |
| **Success** | Fast Entry Throughput (Keyboard Enter flow) | กรอก 1 ชุดตัวเลขจบได้ภายใน Enter กดไม่เกิน 3–4 ครั้ง ไม่ต้องจับเมาส์ | Phase 4 |
| **Guardrail** | Zero Excel / COM Dependency | รันและ Export `.xlsx` ได้บนเครื่องที่ไม่มี Excel | Phase 2 & Phase 6 |
| **Guardrail** | Zero Data Loss on Crash / Power Loss | Commit ผ่าน SQLite WAL (`synchronous = FULL`) + `VACUUM INTO` backup | Phase 2 & Phase 6 |
| **Guardrail** | Non-blocking UI | งานคำนวณ/Import/Export รันนอก UI Thread ไม่เกิด "Not Responding" | Phase 4 & Phase 5 |

### 1.4 Scope Boundary
- **In-Scope**:
  - ฟีเจอร์ทั้งหมดจาก 13 ปุ่มใน `MENU`, 27 ชีต และสูตรตัดส่งทั้ง 3 สูตร (`สูตร 1`, `สูตร 2`, `สูตร 3`)
  - ระบบ Multi-period (`งวดหวย`), Import ข้อมูลจาก `lotto_v3.xlsm` เดิม, Export `.xlsx` (Cut Report, Prize Report, Customer Settlement), และพิมพ์เอกสารผ่าน Windows `PrintDocument` / PDF
  - ฐานข้อมูล SQLite พร้อมระบบ Backup / Restore และ Audit Log
- **Out-of-Scope** (สำหรับ v1.0):
  - ระบบ Multi-user/Cloud Sync ผ่านอินเทอร์เน็ต
  - ระบบแชท/OCR ดึงโพยจาก LINE หรือรูปภาพอัตโนมัติ
  - ระบบชำระเงินออนไลน์หรือบัญชีธนาคาร

---

## 2. Forensic Inventory of `lotto_v3.xlsm` (Verified Ground Truth)

### 2.1 Worksheets Mapping (ครบทั้ง 27 ชีต)
| # | Sheet Name | CodeName | Dim / Rows | Legacy Role | Target WinForms Module |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | `MENU` | — | 42 rows (เก็บ trial metadata ที่ `X200:X202`) | หน้าเมนูหลัก 13 ปุ่ม | `MainForm` (Left Navigation Rail) |
| 2 | `FSELL` | `Sheet26` | 101 rows | ฟอร์มกรอกโพยด่วน (Enter-to-next + highlight เหลือง) | `FastEntryView` |
| 3 | `SELL` | — | 4,223 rows | ฐานข้อมูลรายการโพย 7 กลุ่มคอลัมน์ (`B:D`, `F:H`, `J:L`, `N:P`, `R:T`, `V:X`, `Z:AB`) | `BetListView` + Table `bet_lines` |
| 4 | `RATELIMIT` | — | 103 rows | อัตราจ่ายปกติ 7 ชนิด (`B3:C9`) + ตารางเลขอั้น 2 ตัว/3 ตัว (`E:F`, `H:I`) | `RateLimitView` |
| 5 | `PRIZE` | `Sheet5` | 39 rows (Print Area `B5:P40`) | กรอกเลขรางวัล 12 ช่อง, `Max Case`, สรุปผลเทียบรับเองหมด/สูตร 1–3 | `PrizeSummaryView` |
| 6 | `PRIZETP` | — | Print Area `B4:P41` | แม่แบบส่งออกรายงานสรุปรางวัล | `PrizeExcelExporter` / Print Layout |
| 7 | `SUMSELL` | — | ยอดรวม 6 ประเภท + `U3` โต๊ดแปลง | สรุปยอดขายแยกตามเลข (`00–99`, `000–999`, `0–9`) ด้วย `SUMIF` | `SalesSummaryView` (SQL `GROUP BY`) |
| 8 | `DBTP` | — | Template สำหรับชีต `DB` | แม่แบบสรุปยอดหนี้/รางวัลรายลูกค้า + ค้นหาชื่อลูกค้า | `CustomerLedgerView` + Exporter |
| 9 | `NG` | — | 101 rows | ตารางคำนวณชั่วคราวแตกเลขโต๊ด/ก3-ก6/19 ประตู จาก `FSELL` | `NumberExpansionService` (in-memory) |
| 10–12 | `NUM2`, `NUM2CHART`, `RPTNUM2` | `Sheet6` (NUM2) | 100 เลข (`00–99`) | วิเคราะห์ตัดส่ง 2 ตัวบน, กราฟ `Income's analysis`, รายงานตัดส่ง | `RiskCutView (TwoUp)` |
| 13–15 | `NUM2D`, `NUM2DCHART`, `RPTNUM2D` | `Sheet2` (NUM2D) | 100 เลข (`00–99`) | วิเคราะห์ตัดส่ง 2 ตัวล่าง, กราฟ, รายงานตัดส่ง | `RiskCutView (TwoDown)` |
| 16–18 | `NUM3`, `NUM3CHART`, `RPTNUM3` | `Sheet9` (NUM3) | 1,000 เลข (`000–999`) | วิเคราะห์ตัดส่ง 3 ตัวบน (บวก `SUMSELL!U3`), กราฟ, รายงานตัดส่ง | `RiskCutView (ThreeUp)` |
| 19–21 | `NUM3D`, `NUM3DCHART`, `RPTNUM3D` | `Sheet11` (NUM3D) | 1,000 เลข (`000–999`) | วิเคราะห์ตัดส่ง 3 ตัวล่าง (4 รางวัล, `min prof`/`max prof`), กราฟ, รายงาน | `RiskCutView (ThreeDown)` |
| 22–24 | `NUM1-2`, `NUM1-2CHART`, `RPTNUM1-2` | `Sheet13` (NUM1-2) | 10 เลข (`0–9`), 45 คู่ | วิเคราะห์ตัดส่ง วิ่ง 2 ตัว (2 รางวัล), กราฟ 45 คู่, รายงานตัดส่ง | `RiskCutView (RunTwo)` |
| 25–27 | `NUM1-3`, `NUM1-3CHART`, `RPTNUM1-3` | `Sheet15` (NUM1-3) | 10 เลข (`0–9`), 120 ชุด | วิเคราะห์ตัดส่ง วิ่ง 3 ตัว (3 รางวัล), กราฟ 120 ชุด, รายงานตัดส่ง | `RiskCutView (RunThree)` |

> **หมายเหตุ Print Titles**: ชีต `RPTNUM2`, `RPTNUM2D`, `RPTNUM3`, `RPTNUM3D`, `RPTNUM1-2`, `RPTNUM1-3` ทั้งหมดกำหนด `_xlnm.Print_Titles = $1:$5` (ต้องพิมพ์หัวตารางซ้ำทุกหน้าเมื่อ Export/Print)

### 2.2 VBA Modules & Event Handlers Mapping (ครบทั้ง 11 Modules + Events)
| Module / Sheet | Procedures (Verified) | Legacy Behavior | Target Component |
| :--- | :--- | :--- | :--- |
| `ThisWorkbook` | `Workbook_Open`, `Workbook_BeforeClose` | เปิดไฟล์→`chktrial`→Protect `FSELL` `"1234"`→`frmrst`→`MENU`; ปิดไฟล์→Save | App Startup DI / SQLite Auto-save |
| `Module1` | `Rand4Digit`, `clrall`, `clrall2`, `clr2up`, `clr2down`, `clr3up`, `clr3down`, `clr2run`, `clr3run` | ล้างข้อมูลทั้งหมดหรือรายประเภทใน `SELL` โดยยืนยันรหัสสุ่ม | `ConfirmationTokenService` + `BetEntryService.ClearAsync()` (พร้อม Backup ก่อนล้าง) |
| `Module2` | `sortprd2`, `sortprd2d`, `sortprd3`, `sortprd3d`, `sortprd12`, `sortinc12`, `sortprd13`, `sortinc13` | เรียง `product` มาก→น้อย และเรียง `income` น้อย→มาก | `RiskCutEngine` (LINQ `OrderByDescending` / `OrderBy`) |
| `Module3` | `addnum2`, `addnum3`, `addnum3tt`, `addnum19`, `addnumrun` | อ่านผลแตกเลขจาก `NG` แล้ว `PasteSpecial` ต่อท้าย `SELL` | `NumberExpansionService` + `BetEntryService.SubmitFastEntryAsync()` |
| `Module4` | `rptnum2`, `rptnum2d`, `rptnum3`, `rptnum3d`, `rptnum1_2`, `rptnum1_3` | คัดลอก `number, sell, keep/send (F1/F2/F3)` ไปยัง `RPTNUM*` | `CutReportService` |
| `Module5` | `prizecalc`, `gosettle` | สลับปลุก 6 ชีต `NUM*` แล้วสร้างชีต `DB` รวมยอดหนี้/รางวัลรายลูกค้า | `PrizeSettlementEngine` + `CustomerLedgerEngine` |
| `Module6` | `namelist`, `newrpt`, `gomenu`, `gosell`, `gofsell`, `gorate`, `gosum`, `goprize`, `gonum2/2d/3/3d/1_2/1_3`, `goexit` | สร้าง Dropdown + `FILTER()` ใน `DB`, Export `report_*.xlsx`, และ Navigation | `MainForm` Navigation + `SettlementExcelExporter` |
| `Module7` | `chktrial` | Trial 21 วันผูก WMI `MAC` + Drive `C:` Serial + `C:\ProgramData\lotto_<hddsn>.txt` | **เสนอให้ถอดออก** (ดู Section 6 Q2) |
| `Module8` | `rptcut2`, `rptcut2d`, `rptcut3`, `rptcut3d`, `rptcut1_2`, `rptcut1_3` | Export `cut*_<yyyyMMdd_hhmmss>.xlsx` | `CutExcelExporter` (`ClosedXML`) |
| `Module9` | `maxcase`, `printprize`, `addSELL` | หา Worst-case ใส่ `PRIZE!C6:N6`, Export `prize_rpt_*.xlsx`, กด Enter เพื่อ Submit แถว | `PrizeSettlementEngine.FindMaxCase()` + `PrizeExcelExporter` + `FastEntryView.ProcessCmdKey()` |
| `Module10` | `num*calc`, `num*chart`, `num*tab` (18 subs) | คำนวณ/สลับแท็บกราฟและตารางของ 6 ประเภท | `RiskCutView` (TabControl: ตาราง / กราฟ / รายงานตัดส่ง) |
| `Module11` | `frmrst` | รีเซ็ตสีพื้นช่องกรอกใน `FSELL` | UI Focus Style ใน `FastEntryView` |
| `Sheet2, 6, 9, 11, 13, 15` | `Worksheet_Activate` | Copy `SUMSELL` → `NUM*` แล้ว Sort | Reactive / Event-driven Refresh ใน Presenter |
| `Sheet5` | `CommandButton1_Click` | เรียก `prizecalc` | ปุ่ม "คำนวณรางวัล" ใน `PrizeSummaryView` |
| `Sheet26` | `Worksheet_SelectionChange`, `Activate`, `Deactivate` | ไฮไลต์เซลล์เหลือง + Enter ขยับขวา + ดัก Enter เรียก `addSELL` | `FastEntryView` Focus Highlight + `ProcessCmdKey` |

### 2.3 All 13 `MENU` Workflows (Verified from `xl/drawings/drawing1.xml`)
1. `1. อัตราจ่าย / เลขอั้น` → `RateLimitView`
2. `2.1 กรอกโพย` → `FastEntryView`
3. `2.2 ดูโพย` → `BetListView`
4. `3. สรุปยอดขาย` → `SalesSummaryView`
5. `4. ตัดส่ง 2 ตัวบน` → `RiskCutView (TwoUp)`
6. `5. ตัดส่ง 2 ตัวล่าง` → `RiskCutView (TwoDown)`
7. `6. ตัดส่ง 3 ตัวบน` → `RiskCutView (ThreeUp)`
8. `7. ตัดส่ง 3 ตัวล่าง` → `RiskCutView (ThreeDown)`
9. `8. ตัดส่ง วิ่ง 2 ตัว` → `RiskCutView (RunTwo)`
10. `9. ตัดส่ง วิ่ง 3 ตัว` → `RiskCutView (RunThree)`
11. `10. สรุป รางวัล / กำไร-ขาดทุน` → `PrizeSummaryView`
12. `11. สรุป ยอดหนี้ ลูกค้า` → `CustomerLedgerView`
13. `0. ออก` → ปิดโปรแกรมอย่างปลอดภัย (checkpoint/save SQLite)

---

## 3. Exact Domain Rules & Mathematical Formulas

### 3.1 Bet Types & Default Payout Rates (`RATELIMIT!B3:C9`)
| Code | Thai Label | Digit Range | Winning Slots (`PRIZE`) | Default Rate | Limit Table Applied |
| :--- | :--- | :--- | :--- | :---: | :--- |
| `TWO_UP` | `2 ตัวบน` | `00–99` (2 digits) | 1 (`PRIZE!C6`) | `60` | 2-digit limits (`RATELIMIT!E4:F103`) |
| `TWO_DOWN` | `2 ตัวล่าง` | `00–99` (2 digits) | 1 (`PRIZE!D6`) | `60` | 2-digit limits (`RATELIMIT!E4:F103`) |
| `THREE_UP` | `3 ตัวบน` | `000–999` (3 digits) | 1 (`PRIZE!E6`) | `500` | 3-digit limits (`RATELIMIT!H4:I103`) |
| `THREE_DOWN` | `3 ตัวล่าง` | `000–999` (3 digits) | 4 (`PRIZE!F6:I6`) | `120` | 3-digit limits (`RATELIMIT!H4:I103`) |
| `RUN_TWO` | `วิ่ง 2 ตัว` | `0–9` (1 digit) | 2 (`PRIZE!J6:K6`) | `3` | None (normal rate) |
| `RUN_THREE` | `วิ่ง 3 ตัว` | `0–9` (1 digit) | 3 (`PRIZE!L6:N6`) | `2` | None (normal rate) |
| `THREE_TOAD` *(config only)* | `3 ตัวโต๊ด` | — | แปลงเข้า `THREE_UP` | `100` | ใช้คำนวณสัดส่วน `100/500 = 0.2` |

**Sample `RATELIMIT` data present in `lotto_v3.xlsm`**:
- เลขอั้น 2 ตัว (13 เลข, อัตรา `0.5`): `05, 10, 13, 18, 28, 29, 58, 59, 67, 79, 52, 36, 91`
- เลขอั้น 3 ตัว (14 เลข, อัตรา `0.5`): `459, 743, 759, 763, 764, 850, 901, 902, 904, 905, 908, 912, 918, 213`

**Effective Rate Formula**:
```text
effRate(n) = baseRate * (limitFactor(n) ?? 1.0m)
```
> หมายเหตุ: เลขอั้นเก็บเป็น `number_text` ที่มี leading zeros (เช่น `"05"`, `"007"`) แต่ตอน Import จาก Excel ให้ normalize `int → zero-padded string` ตามจำนวนหลัก (`D2` / `D3`) เพราะ Excel เก็บ `"05"` เป็นตัวเลข `5`

### 3.2 Fast Entry Expansion Rules (`FSELL` + `NG` + `Module3`)
ผู้ใช้ระบุ `ชื่อลูกค้า (customerName)` แล้วกรอกใน 5 แถว (ต้อง `amount > 0` จึงบันทึก):

1. **แถว 1 — `2 ตัว` (`addnum2`)**: input `number (00–99)`, `บน`, `ล่าง`
   - `บน > 0` → insert 1 line `(TWO_UP, number, บน)`
   - `ล่าง > 0` → insert 1 line `(TWO_DOWN, number, ล่าง)`
2. **แถว 2 — `3 ตัว (บน / โต๊ด / ล่าง)` (`addnum3tt`)**: input `number (000–999)`, `บน`, `โต๊ด`, `ล่าง`
   - `บน > 0` → insert 1 line `(THREE_UP, number, บน)`
   - `ล่าง > 0` → insert 1 line `(THREE_DOWN, number, ล่าง)`
   - `โต๊ด > 0`:
     - คำนวณ unique permutations ของหลักทั้ง 3 ตัว `U = UniquePermutations(d1, d2, d3)` (`|U| ∈ {1, 3, 6}`)
     - `toadRatio = Rate_3Toad / Rate_3Up` (default `100 / 500 = 0.2`)
     - `perPermAmount = โต๊ด * toadRatio`
     - Insert แต่ละ `p ∈ U` เป็น `(THREE_UP, p, perPermAmount)`
     - `toadAdjustment = โต๊ด - (|U| * perPermAmount)`
     - ถ้า `toadAdjustment != 0` ให้บันทึกเป็นรายการ `(THREE_TOAD_ADJ, number, toadAdjustment)` *(เทียบเท่า `SELL!Z:AB` และ `SUMSELL!U3`)*
     - **ตัวอย่างตรวจสอบ**: กรอก `338` โต๊ด `100` บาท → `U = {338, 383, 833}` (`|U| = 3`), `perPerm = 20`, ลง `3 ตัวบน` 3 รายการรวม `60`, และ `toadAdjustment = 100 - 60 = 40` บาท
     - **หมายเหตุ**: ถ้าเป็น 6 ประตูไม่ซ้ำ (เช่น `123`) → `|U| = 6`, `perPerm = 20`, รวม `120`, `toadAdjustment = 100 - 120 = -20` บาท *(บวก/ลบใน `NUM3` และ `PRIZE` ตามสูตร `O9+O10` และ `O15+O16`)*
3. **แถว 3 — `ก3 / ก6` (`addnum3`)**: input `number (000–999)`, `บน`, `ล่าง`
   - คำนวณ `U = UniquePermutations(d1, d2, d3)`
   - `บน > 0` → insert `(THREE_UP, p, บน)` สำหรับทุก `p ∈ U`
   - `ล่าง > 0` → insert `(THREE_DOWN, p, ล่าง)` สำหรับทุก `p ∈ U`
4. **แถว 4 — `เลขวิ่ง` (`addnumrun`)**: input `digit (0–9)`, `2 ตัว`, `3 ตัว`
   - `2 ตัว > 0` → insert `(RUN_TWO, digit, amount)`
   - `3 ตัว > 0` → insert `(RUN_THREE, digit, amount)`
5. **แถว 5 — `19 ประตู` (`addnum19`)**: input `digit d (0–9)`, `บน`, `ล่าง`
   - `U = Unique({ d*10 + i : i=0..9 } ∪ { i*10 + d : i=0..9 })` (ได้ **19 เลขไม่ซ้ำ** เสมอ เพราะ `dd` ซ้ำ 1 ตัว)
   - `บน > 0` → insert `(TWO_UP, p, บน)` สำหรับทุก `p ∈ U`
   - `ล่าง > 0` → insert `(TWO_DOWN, p, ล่าง)` สำหรับทุก `p ∈ U`

**Keyboard Navigation Flow (`Sheet26` + `Module9.addSELL`)**:
- `Enter` ในช่องตัวเลข → ขยับไปช่องยอดเงินถัดไปทางขวา
- `Enter` ในช่องสุดท้ายของแถว (`2 ตัว ล่าง`, `3 ตัว ล่าง`, `ก3/ก6 ล่าง`, `วิ่ง 3 ตัว`, `19 ประตู ล่าง`) → ยืนยันบันทึกแถว → เคลียร์/โฟกัสกลับช่องแรกของแถวเดิม

### 3.3 Risk-Hedging / Cut Engine (`สูตร 1`, `สูตร 2`, `สูตร 3`)
สำหรับแต่ละประเภท (`N = 100` สำหรับ 2 ตัว, `1000` สำหรับ 3 ตัว, `10` สำหรับวิ่ง):
1. รวมยอดขาย `sell[n]` ต่อเลข `n`
2. คำนวณ `product[n] = sell[n] * effRate[n]`
3. เรียงลำดับจาก `product[n]` **มากไปน้อย** ได้ลำดับ `1 .. N` (tie-break ด้วยเลขน้อย→มาก เพื่อให้ผลคงที่)
4. ให้ผู้ใช้กำหนดค่า `rank = r` (`1 <= r <= N`)
   - ค่าเริ่มต้นตาม `lotto_v3.xlsm`: `NUM2=45`, `NUM2D=69`, `NUM3=699`, `NUM3D=780`, `NUM1-2=9`, `NUM1-3=8`
   - กำหนด `pivot = P[r]` (เทียบเท่าเซลล์ `C7 = INDIRECT("$F$" & (r + 11))`)
5. คำนวณเส้นตัดยอดจ่าย (`cutLimit`) ทั้ง 3 สูตร:
   - **สูตร 1 (`F.1 cut`)**:
     $$\text{cut}_1 = P[r]$$
   - **สูตร 2 (`F.2 cut`)**:
     $$\text{cut}_2 = \frac{\sum_{i=r+1}^{N} P[i]}{r} + P[r]$$
   - **สูตร 3 (`F.3 cut`)**:
     - สำหรับ `NUM2`, `NUM2D`, `NUM3`, `NUM3D`:
       $$\text{cut}_3 = \frac{\sum_{i=B+1}^{N} P[i]}{r} + P[r]$$
       โดย `B = baseRate` *(ตรวจสอบกับ XML: `G9 = (SUM(INDIRECT("$F$" & $Y$3 + 12):$F$111)/$C$6) + $C$7` — หาก `B >= N` เช่น `NUM3` default `B=500 < 1000` ได้ปกติ แต่ถ้าผู้ใช้ตั้ง `B >= N` ให้ผลรวมเป็น `0`)*
     - สำหรับ `NUM1-2` (`2 ตัววิ่ง`, 2 รางวัล):
       $$\text{cut}_3 = \frac{\sum_{i=2B+1}^{10} P[i]}{r} + P[r]$$
     - สำหรับ `NUM1-3` (`3 ตัววิ่ง`, 3 รางวัล):
       $$\text{cut}_3 = \frac{\sum_{i=3B+1}^{10} P[i]}{r} + P[r]$$
6. สำหรับทุกเลข `i = 1 .. N` และสูตร `f ∈ {1, 2, 3}`:
   - `cutPayout[i] = min(cut_f, product[i])`
   - `remainPayout[i] = product[i] - cutPayout[i]`
   - `keep[i] = floor(cutPayout[i] / effRate[i])` *(กรณี `effRate[i] == 0` ให้ `keep[i] = 0`)*
   - `send[i] = sell[i] - keep[i]`
   - `totalKeep = SUM(keep[i])`, `totalSend = SUM(send[i])`
7. **Profit / `Income's analysis` & Min/Max**:
   - **`NUM2`, `NUM2D`**:
     `income[i] = totalKeep - cutPayout[i]`
   - **`NUM3`**:
     `income[i] = totalKeep - cutPayout[i] + toadAdjustment`
   - **`NUM3D`** (ออก 4 รางวัล — ตรวจสอบตรงกับสูตร `K12` และ `L12`):
     - `minProf[i]` = กรณีเลวร้ายที่สุดที่เลข `i` ถูกพร้อมอีก 3 เลขที่มี `cutPayout` สูงสุด:
       - ถ้า `i ∈ {1..4}`: `totalKeep - SUM(cutPayout[1..4])`
       - ถ้า `i > 4`: `totalKeep - SUM(cutPayout[1..3]) - cutPayout[i]`
     - `maxProf[i]` = กรณีดีที่สุดที่เลข `i` ถูกพร้อมอีก 3 เลขที่มี `cutPayout` ต่ำสุด:
       - ถ้า `i ∈ {N-3..N}`: `totalKeep - SUM(cutPayout[N-3..N])`
       - ถ้า `i < N-3`: `totalKeep - SUM(cutPayout[N-2..N]) - cutPayout[i]`
   - **`NUM1-2`** (วิ่ง 2 ตัว, คู่ไม่ซ้ำ $\binom{10}{2} = 45$ คู่ `(a, b)`):
     `income(a, b) = totalKeep - cutPayout[a] - cutPayout[b]`
   - **`NUM1-3`** (วิ่ง 3 ตัว, ชุด 3 ตัวไม่ซ้ำ $\binom{10}{3} = 120$ ชุด `(a, b, c)`):
     `income(a, b, c) = totalKeep - cutPayout[a] - cutPayout[b] - cutPayout[c]`

### 3.4 Golden Reference Fixture (Verified from `lotto_v3.xlsm` Cached Values)
ชุดข้อมูลตัวอย่างจริงที่ฝังอยู่ในชีต `SELL` และผลลัพธ์จริงที่ Excel แคชไว้ใน `NUM2` และ `PRIZE`:
- **Input (`SELL`)**: 200 รายการ (`2 ตัวบน = 100` รายการ ยอด `8,645` บาท, `2 ตัวล่าง = 100` รายการ ยอด `8,266` บาท, ยอดรวม `16,911` บาท)
- **Parameters (`NUM2`)**: `baseRate = 60`, `rank = 45`, `toadAdjustment = 0`
- **Verified Outputs (`NUM2` & `PRIZE` เมื่อออก `2 ตัวบน = 00`)**:

| Metric | สูตร 1 | สูตร 2 | สูตร 3 |
| :--- | :---: | :---: | :---: |
| `cutLimit` (`C7`, `G8`, `G9`) | `4,740` | `8,553.333333333334` | `7,142` |
| `totalKeep` (`I10`, `N10`, `S10`) | `7,104` | `8,609` | `8,376` |
| `totalSend` (`J10`, `O10`, `T10`) | `1,541` | `36` | `269` |
| `min income` (`K7`, `P7`, `U7`) | `2,364` | `55.666666666666` | `1,234` |
| `max income` (`K8`, `P8`, `U8`) | `5,904` | `7,409` | `7,176` |
| Sample `00` (`sell=150`, `product=9000`): `keep / send` | `79 / 71` | `142 / 8` | `119 / 31` |
| `PRIZE` (ออก `00`): `ยอดรับถูก` / `ยอดส่งถูก` | `4,740 / 4,260` | `8,553.33 / 446.67` | `7,142 / 1,858` |
| `PRIZE` (ออก `00`): `กำไร` | `2,364` | `55.67` | `1,234` |
| `PRIZE` (รับเองหมด): `ยอดซื้อ / ยอดถูก / กำไร` | `8,645 / 9,000 / -355` | — | — |

> **สำคัญ**: ตัวเลขชุดนี้จะถูกใช้เป็น Golden Parity Fixture ใน Phase 1 และ Phase 6 เพื่อพิสูจน์ว่า `Lotto.Domain.RiskCutEngine` คำนวณตรงกับ Excel 100%

### 3.5 Prize Settlement, `Max Case` & Customer Ledger (`PRIZE`, `DBTP`)
- **Prize Input 12 ช่อง** (`PRIZE!C6:N6`): `2 ตัวบน (1)`, `2 ตัวล่าง (1)`, `3 ตัวบน (1)`, `3 ตัวล่าง (4)`, `วิ่ง 2 ตัว (2)`, `วิ่ง 3 ตัว (3)` — เว้นว่างหรือใส่ `-` หมายถึงไม่มีรางวัลช่องนั้น
- **`Max Case` (`Module9.maxcase`)**: กรอกชุดเลขที่ให้ยอดจ่ายสูงสุด (Rank #1 ของ `NUM2`, `NUM2D`, `NUM3`, Rank #1–#4 ของ `NUM3D`, และหลักสิบ/หน่วยของ `2 ตัวบน` → `วิ่ง 2 ตัว`, หลักร้อย/สิบ/หน่วยของ `3 ตัวบน` → `วิ่ง 3 ตัว`) เพื่อทำ Stress Test
- **Comparison Matrix (`PRIZE`)**: แสดง `ยอดซื้อทั้งหมด`, `ยอดถูกรางวัล (รับ/ส่ง/รวม)`, `ยอดส่งทั้งหมด`, `ยอดส่งสุทธิ = ยอดส่งทั้งหมด - ยอดส่งถูก`, `ยอดรับทั้งหมด`, `กำไร`, และ `กำไรสุทธิ (+ toadAdjustment)` เทียบ 4 โหมด: **รับเองหมด / สูตร 1 / สูตร 2 / สูตร 3**
- **Customer Debt Ledger (`DBTP` / `DB`)**:
  - รวม `ยอดซื้อ` ของลูกค้าแต่ละราย (`bet_lines` + `toadAdjustment`)
  - คำนวณ `ยอดถูกรางวัล` ตามเลขรางวัล 12 ช่อง × `effRate` ของแต่ละเลข
  - `ยอดหนี้สุทธิ = ยอดซื้อ - ยอดถูกรางวัล` (ค่าบวก = ลูกค้าต้องจ่ายเจ้ามือ / ค่าลบ = เจ้ามือต้องจ่ายลูกค้า)
  - แสดง KPI ด้านบน: `จ่ายรางวัลรวม`, `จำนวนคนที่ต้องจ่าย`, `ยอดเก็บหนี้รวม`, `ยอดสุทธิทั้งหมด`, และค้นหาดูรายการโพยรายบุคคล

### 3.6 Legacy Bugs & Anomalies Found in `lotto_v3.xlsm`
| # | Location | Observed Issue (Verified) | Proposed Fix in WinForms |
| :--- | :--- | :--- | :--- |
| 1 | `Module3.addnum3tt` / `addnum3` | เมื่อกรอกเลขตอง (เช่น `111`) `UNIQUE` คืน 1 ค่า แต่ VBA Copy range 3 แถว (`P7:R9`, `P20:R22`, `P27:R29`) ทำให้ติดแถวว่าง | `NumberExpansionService` ใช้ `HashSet<string>` คืนเฉพาะ permutation ที่มีจริง (1, 3, หรือ 6 ค่า) |
| 2 | `Module1.Rand4Digit` | สูตร `Int((9999 - 100 + 1) * Rnd() + 100)` สุ่มได้เลข 3 หลัก (`100..999`) ด้วย และเทียบ String กับ Integer | ใช้ `RandomNumberGenerator.GetInt32(1000, 10000)` ได้ 4 หลักเสมอ (`1000..9999`) |
| 3 | `NUM2`–`NUM1-3` (`I12` vs `G12`) | `keep = ROUNDDOWN(cutPayout / effRate, 0)` แต่ `income` และ `PRIZE` ใช้ `cutPayout` ทศนิยม (เช่น `8,553.33`) ทำให้ต่างจาก `keep * effRate` เล็กน้อย | ใช้ `decimal` และกำหนดโหมด `Parity Mode` (Default = Exact Excel Parity; ดู Section 6 Q4) |
| 4 | `Module7.chktrial` + `ThisWorkbook` | WMI `Win32_NetworkAdapterConfiguration` ล่ม/ช้าบนเครื่องไม่มี IP หรือเปลี่ยนการ์ดเน็ต; รหัสผ่าน `"1234"` ฝังในโค้ด | ถอด WMI DRM ออก (ดู Section 6 Q2) |
| 5 | `Module1.clrall` | ล้างข้อมูลทับในชีตเดียวโดยไม่สำรอง | ทำ Auto-backup SQLite (`VACUUM INTO`) ก่อนล้าง + เก็บเป็น Multi-period |

---

## 4. Epics, User Stories & Acceptance Criteria (Gherkin)

### Epic 1: Draw Period & Rate/Limit Configuration (MoSCoW: Must)
- **US-001** *(Must)*: As a เจ้ามือหวย, I want to สร้าง/สลับงวดหวย (`draw_period`) และตั้งค่าอัตราจ่ายปกติกับเลขอั้น พร้อมเปอร์เซ็นต์จ่าย (`0.0–1.0`), so that คำนวณยอดเสี่ยงแยกตามงวดได้โดยไม่ปนกัน
  - [ ] Given ผู้ใช้เปิดงวดใหม่ When ตั้งค่าอัตราจ่าย `2 ตัวบน = 60` และเพิ่มเลขอั้น `"05" = 0.5` Then ระบบบันทึกเป็น `effRate = 30` โดยยังคงรูปแบบเลข `"05"` (leading zero)
  - [ ] Given ผู้ใช้กรอกอัตราจ่ายติดลบหรือเกิน `1.0` สำหรับตัวคูณเลขอั้น When กดบันทึก Then `ErrorProvider` แจ้งเตือนข้างช่องและไม่บันทึกข้อมูลลง SQLite

### Epic 2: Fast Entry & Slip Management (MoSCoW: Must)
- **US-002** *(Must)*: As a ผู้คีย์โพย, I want to กรอกโพยผ่านฟอร์ม Keyboard-first รองรับ `2 ตัว`, `3 ตัว/โต๊ด`, `ก3/ก6`, `เลขวิ่ง`, `19 ประตู` ด้วยปุ่ม Enter เท่านั้น, so that คีย์ข้อมูลได้เร็วเทียบเท่าหรือเร็วกว่า `FSELL`
  - [ ] Given กรอกชื่อลูกค้า `"toto"`, เลข `"338"`, โต๊ด `100` When กด Enter Then ระบบแตกเป็น 3 รายการ (`338`, `383`, `833`) ยอด `20` บาทเข้า `THREE_UP` และบันทึก `toadAdjustment = 40` บาทใน `bet_slips` เดียวกันแบบ atomic transaction
  - [ ] Given กรอกเลข `"5"` ในแถว `19 ประตู` บน `10` บาท When กด Enter Then ระบบสร้าง 19 รายการไม่ซ้ำ (`05, 15, ..., 50, 51, ..., 59, 65, ..., 95`) รวม `190` บาท
  - [ ] Given กรอกชื่อลูกค้าว่าง หรือเลขไม่ใช่ตัวเลข หรือยอด ≤ 0 When กด Enter Then ไม่เขียนลงฐานข้อมูล และแสดงข้อความแก้ไขข้างช่อง
- **US-003** *(Must)*: As a ผู้ดูแลข้อมูล, I want to ดู/ค้นหา/ลบโพยล่าสุด (Undo) หรือล้างข้อมูลรายประเภทโดยมีรหัสยืนยัน 4 หลักและสำรองข้อมูลอัตโนมัติ, so that ป้องกันการลบผิดพลาด
  - [ ] Given ผู้ใช้กด "ล้าง 2 ตัวบน" When กรอกรหัสยืนยัน 4 หลักตรง Then ระบบทำ `VACUUM INTO` backup ก่อนลบเฉพาะ `TWO_UP` ของงวดปัจจุบันและบันทึก `audit_logs`
  - [ ] Given ผู้ใช้กรอกรหัสยืนยันผิด When กดตกลง Then ไม่ลบข้อมูลใด ๆ

### Epic 3: Sales Summary (MoSCoW: Must)
- **US-004** *(Must)*: As a เจ้ามือหวย, I want to ดูยอดขายรวมแยกตามประเภททั้ง 6 ประเภท + ยอดแปลงโต๊ด + ยอดรวมรายเลข, so that ตรวจสอบยอดขายก่อนตัดส่งได้ทันที
  - [ ] Given มีรายการขายหลายรายการของเลข `"00"` When เปิดหน้าสรุปยอดขาย Then แสดงผลรวมตรงกับ `SUM` รายเลขของ `SELL` และคำนวณเสร็จใน `< 50 ms`

### Epic 4: Risk-Hedging / Cut Engine & Charts (MoSCoW: Must)
- **US-005** *(Must)*: As a เจ้ามือหวย, I want to ปรับค่า `rank` และเปรียบเทียบ `สูตร 1`, `สูตร 2`, `สูตร 3` พร้อมตาราง `keep`/`send`/`income` และกราฟ `Income's analysis` ทั้ง 6 ประเภท, so that ตัดสินใจเลือกจุดตัดส่งที่เหมาะสมที่สุด
  - [ ] Given โหลด Golden Fixture จาก `lotto_v3.xlsm` (`NUM2`, `rank=45`, `baseRate=60`) When คำนวณ Then `cutLimit` = `4,740 / 8,553.33 / 7,142`, `totalKeep` = `7,104 / 8,609 / 8,376`, `minIncome` = `2,364 / 55.67 / 1,234`
  - [ ] Given `rank` ถูกตั้งเป็น `0` หรือเกิน `N` When ผู้ใช้กดคำนวณ Then ปฏิเสธด้วย validation message (ป้องกัน Divide-by-zero)

### Epic 5: Prize Settlement & `Max Case` (MoSCoW: Must)
- **US-006** *(Must)*: As a เจ้ามือหวย, I want to กรอกเลขรางวัล 12 ช่อง หรือกด `Max Case` เพื่อดูกำไร-ขาดทุนเทียบ 4 โหมด (`รับเองหมด`, `สูตร 1–3`), so that สรุปผลได้แม่นยำ
  - [ ] Given ออกรางวัล `2 ตัวบน = 00` และช่องอื่นว่าง (`-`) When คำนวณ Then กำไรสูตร 1 = `2,364`, รับเองหมด = `-355` ตรงกับ `PRIZE` ใน Excel

### Epic 6: Customer Ledger & Reporting (MoSCoW: Must / Should)
- **US-007** *(Must)*: As a เจ้ามือหวย, I want to ดูตารางสรุปยอดหนี้/รางวัลรายลูกค้า กรองตามชื่อลูกค้า และดูรายการโพยที่ลูกค้าคนนั้นซื้อ, so that เก็บเงินหรือจ่ายรางวัลได้ถูกต้อง
  - [ ] Given ลูกค้ามีทั้งยอดซื้อและยอดถูกรางวัล When เปิดหน้าสรุปยอดหนี้ Then `ยอดหนี้สุทธิ = ยอดซื้อ - ยอดถูกรางวัล` และ KPI ด้านบนรวมตรงกับแถวทั้งหมด
- **US-008** *(Should)*: As a ผู้ใช้งาน, I want to Export รายงานตัดส่ง, สรุปรางวัล, และสรุปยอดหนี้เป็น `.xlsx` (ไม่ต้องมี Excel) และสั่งพิมพ์ผ่าน Print Preview/PDF ได้
  - [ ] Given ชื่อลูกค้าขึ้นต้นด้วย `=cmd|' /C calc'!A0` When Export `.xlsx` Then ระบบ sanitize เป็น text ปลอดภัย ไม่ทำงานเป็นสูตร Excel

### Epic 7: Legacy `.xlsm` Import & Backup (MoSCoW: Should)
- **US-009** *(Should)*: As a ผู้ใช้เดิมของ `lotto_v3.xlsm`, I want to นำเข้าข้อมูลจากไฟล์ `lotto_v3.xlsm` (`RATELIMIT`, `SELL`, `PRIZE`) เข้ามาเป็นงวดหนึ่งใน SQLite ได้ในคลิกเดียว โดยไม่รัน VBA Macro
  - [ ] Given เลือกไฟล์ `.xlsm` ที่ถูกต้อง When Import Then ดึงข้อมูลเฉพาะ OOXML cell values (ไม่อ่าน/ไม่รัน `vbaProject.bin`) และแสดงสรุปจำนวนรายการที่นำเข้าสำเร็จพร้อมแจ้งแถวที่ผิดพลาด

---

## 5. Non-Functional Requirements
- **Performance**: คำนวณ `NUM3` / `NUM3D` (1,000 เลข) และ `NUM1-3` (120 ชุด) `< 50 ms`; โหลด `DataGridView` 1,000+ แถวลื่นไหลด้วย `DoubleBuffered` / virtual binding
- **Reliability & Data Integrity**: SQLite WAL + `PRAGMA foreign_keys = ON` + `PRAGMA synchronous = FULL` + Auto-backup ก่อนล้างข้อมูล
- **DPI & Thai Typography**: รองรับ High-DPI (`PerMonitorV2`), ฟอนต์ไทยอ่านง่าย (เช่น `Segoe UI` / `Sarabun` / `Tahoma` fallback), การแสดงเงิน `#,##0` / `#,##0.00` และ Culture คงที่ (`InvariantCulture` สำหรับ DB/เลข, `th-TH` หรือ `en-US` สำหรับ UI ตามตั้งค่า)
- **Usability & Accessibility**: ทุกหน้าทำงานด้วยคีย์บอร์ดได้ครบ (`TabIndex`, `Enter`, `Esc`, `Ctrl+S`), คอนทราสต์ตัวอักษรชัดเจน ไม่สื่อความหมายด้วยสีอย่างเดียว (เช่น ยอดขาดทุนมีเครื่องหมาย `-` กำกับสีแดง)
- **Security**: Offline-only, Zero VBA execution, Parameterized SQL 100%, Excel formula-injection sanitization

---

## 6. Approved Decisions (Locked `2026-12-28`)

| # | Decision Topic | Selected Choice | Impact |
| :---: | :--- | :--- | :--- |
| 1 | **Target .NET Version** | **b. `.NET 8.0-windows` LTS** (`net8.0-windows` / `net8.0`, C# 12) | ต้องติดตั้งทั้ง `.NET 8 SDK` และ `.NET 8 Windows Desktop Runtime` ก่อนเริ่ม Phase 1 |
| 2 | **Legacy Trial Lock (`chktrial` + `"1234"`)** | **ถอดออกทั้งหมด** | ไม่พอร์ต WMI HDD/MAC lock และรหัสผ่านชีต `"1234"` |
| 3 | **Draw Period Storage** | **a. Multi-Period History ใน SQLite** | เก็บย้อนหลังได้หลายงวด สลับดู/เปรียบเทียบได้ (`WAL` + `STRICT`) |
| 4 | **Decimal & Rounding Mode** | **a. Exact Excel Parity Mode** | `keep = decimal.Truncate(cutPayout / effRate)` และ `income = totalKeep - cutPayout` |
| 5 | **Legacy Data Import** | **a. One-click Import `.xlsm`** | ดึง `RATELIMIT`, `SELL`, `PRIZE` ด้วย `ClosedXML` โดยไม่รัน VBA |
