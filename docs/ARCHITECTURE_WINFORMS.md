# Software Architecture Specification: `LottoWinForms`

> **Status**: Approved — Locked to `.NET 8.0-windows` LTS (`2026-12-28`, ยังไม่มีการสร้างโปรเจกต์ C# หรือติดตั้งแพ็กเกจ)
> **Grounded In**: [SPEC_LOTTO_WINFORMS.md](file:///c:/Ai_code/Lotto_agent/docs/SPEC_LOTTO_WINFORMS.md)
> **Guiding Principle**: Start Simple — Modular Monolith 4 โปรเจกต์ แบบ Offline Desktop ที่ทดสอบง่าย แยก Domain ออกจาก WinForms UI อย่างชัดเจน

---

## 1. High-Level Architecture

### 1.1 Architectural Pattern: Clean Architecture + WinForms MVP (Passive View)
**Why this beats alternatives:**
- **ไม่เลือก Code-Behind Monolith**: ทำให้สูตรหวยปะปนกับ `DataGridView` และ Events แก้ไข/ตรวจสอบ parity ยาก
- **ไม่เลือก Web/API Backend แยก Process**: ระบบใช้งานแบบ Offline เครื่องเดียว การเพิ่ม HTTP Server/Electron/WebView2 สร้างภาระเกินจำเป็นและลดความเร็วในการคีย์ผ่านคีย์บอร์ด
- **ไม่เลือก Microservices / CQRS / MediatR**: เกินความจำเป็นสำหรับเครื่องเดียว ใช้ Direct Service Injection (Microsoft.Extensions.DependencyInjection) เพียงพอและอ่านง่าย

```mermaid
flowchart TD
    UI["Lotto.WinForms\n(Forms, UserControls, Presenters, ScottPlot)"]
    APP["Lotto.Application\n(Use-Case Services, Validators, DTOs, Interfaces)"]
    DOM["Lotto.Domain\n(Entities, Enums, NumberExpansion, RiskCutEngine, PrizeEngine)"]
    INF["Lotto.Infrastructure\n(SQLite WAL + Dapper, Migrations, ClosedXML I/O, Print/Backup)"]
    DB[("SQLite DB\nlotto.db (WAL)")]
    XLSX[("Excel Files\n.xlsm / .xlsx")]

    UI --> APP
    UI --> DOM
    APP --> DOM
    INF --> APP
    INF --> DOM
    INF --> DB
    INF --> XLSX
```

### 1.2 Solution & Folder Structure
```text
LottoWinForms.sln
├── src/
│   ├── Lotto.Domain/                  # Pure C# (Zero NuGet deps)
│   │   ├── Entities/                  # DrawPeriod, BetSlip, BetLine, PayoutRate, NumberLimit, Customer
│   │   ├── Enums/                     # BetType, RiskFormula, ConfirmationScope
│   │   ├── ValueObjects/              # LotteryNumber (validated zero-padded string), Money
│   │   └── Services/
│   │       ├── NumberExpansionService.cs   # 2D, 3D, โต๊ด, ก3/ก6, วิ่ง, 19 ประตู
│   │       ├── PayoutCalculator.cs         # effRate = baseRate * (limitFactor ?? 1.0)
│   │       ├── RiskCutEngine.cs            # สูตร 1, 2, 3 + 45 pairs / 120 triples / 3D-down min/max
│   │       ├── PrizeSettlementEngine.cs    # 12 prize slots + MaxCase + 4-mode matrix
│   │       └── CustomerLedgerEngine.cs     # ยอดซื้อ - ยอดถูก = ยอดหนี้สุทธิ
│   │
│   ├── Lotto.Application/             # Orchestration & Contracts (Zero UI/DB deps)
│   │   ├── Interfaces/                # ILottoRepository, IBackupService, IExcelImporter, IExcelExporter
│   │   ├── DTOs/                      # Request/Response records
│   │   ├── Validators/                # Strict input validation (no partial parses, positive amount)
│   │   └── Services/
│   │       ├── PeriodService.cs
│   │       ├── BetEntryService.cs     # FastEntry submission, safe clear w/ 4-digit token, undo
│   │       ├── SalesSummaryService.cs
│   │       ├── CutAnalysisService.cs
│   │       ├── SettlementService.cs
│   │       └── ConfirmationTokenService.cs # Cryptographic 4-digit (1000..9999)
│   │
│   ├── Lotto.Infrastructure/          # Microsoft.Data.Sqlite, Dapper, ClosedXML
│   │   ├── Persistence/
│   │   │   ├── SqliteConnectionFactory.cs  # Enforces WAL, foreign_keys=ON, busy_timeout
│   │   │   ├── SchemaMigrator.cs           # PRAGMA user_version + forward SQL scripts
│   │   │   ├── Migrations/001_init.sql
│   │   │   └── Repositories/               # Parameterized Dapper repositories
│   │   ├── Backup/
│   │   │   └── SqliteBackupService.cs      # VACUUM INTO + restore validation
│   │   ├── Excel/
│   │   │   ├── LegacyXlsmImporter.cs       # Read-only OOXML import (never executes VBA)
│   │   │   ├── CutExcelExporter.cs         # Formula-injection-safe .xlsx (PrintTitles $1:$5)
│   │   │   ├── PrizeExcelExporter.cs
│   │   │   └── SettlementExcelExporter.cs
│   │   └── Printing/
│   │       └── ReportPrintService.cs       # Native System.Drawing.Printing.PrintDocument
│   │
│   └── Lotto.WinForms/                # WinExe (net8.0-windows, PerMonitorV2 High-DPI)
│       ├── Program.cs                 # DI Host, Global Exception Handler, DPI Bootstrap
│       ├── Theme/AppTheme.cs          # Single source of colors, Thai fonts, spacing
│       ├── Shell/MainForm.cs          # Left Nav Rail (13 menu items) + Period Picker + StatusBar
│       ├── Views/                     # Passive Views (UserControl) + Presenters
│       │   ├── RateLimit/
│       │   ├── FastEntry/             # Keyboard-first Enter-to-next + highlight
│       │   ├── BetList/               # Virtual/DoubleBuffered grid + filter + safe clear
│       │   ├── SalesSummary/
│       │   ├── RiskCut/               # Reusable control for all 6 bet types + ScottPlot chart
│       │   ├── PrizeSummary/          # 12 prize slots + MaxCase + 4-mode matrix
│       │   └── CustomerLedger/        # Debt summary + customer detail drill-down
│       └── Dialogs/
│           ├── ConfirmClearDialog.cs  # 4-digit code confirmation
│           └── PeriodManagerDialog.cs
└── tools/
    └── parity_check/                  # Opt-in CLI comparison tool against lotto_v3.xlsm (non-test)
```

---

## 2. Data Schema, SQLite Pragmas & Indexing Strategy

> Applied from `C:\ai_skills\antigravity-awesome-skills\skills\sqlite-development\SKILL.md`

### 2.1 Mandatory Connection Pragmas (ทุก Connection)
```sql
PRAGMA foreign_keys = ON;        -- บังคับ FK ทุก connection (SQLite default = OFF)
PRAGMA journal_mode = WAL;       -- อ่าน/เขียนพร้อมกันไม่ล็อก UI
PRAGMA synchronous = FULL;       -- ป้องกันข้อมูลหายกรณีไฟดับ/โปรแกรมค้าง
PRAGMA busy_timeout = 5000;      -- รอ lock สูงสุด 5 วินาทีก่อนคืน SQLITE_BUSY
```
- ทุก Write Transaction **ต้องเริ่มด้วย `BEGIN IMMEDIATE`** (ไม่ใช่ `BEGIN DEFERRED`) เพื่อป้องกัน upgrade deadlock
- ห้ามวางไฟล์ `lotto.db` (WAL) บน Network Share (SMB/NFS) — ค่าเริ่มต้นเก็บที่ `%LOCALAPPDATA%\LottoWinForms\lotto.db` (หรือ Portable folder ข้าง `.exe` ตามการตั้งค่า)
- การสำรองข้อมูลใช้ `VACUUM INTO '<backup_path>'` หรือ Online Backup API เท่านั้น **ห้าม** raw file copy ขณะเชื่อมต่อเปิดอยู่

### 2.2 Entity-Relationship Diagram
```mermaid
erDiagram
    draw_periods ||--o{ payout_rates : has
    draw_periods ||--o{ number_limits : has
    draw_periods ||--o{ bet_slips : contains
    draw_periods ||--o{ risk_cut_configs : configures
    draw_periods ||--o{ draw_results : records
    draw_periods ||--o{ audit_logs : logs
    customers ||--o{ bet_slips : places
    bet_slips ||--o{ bet_lines : expands_into

    draw_periods {
        INTEGER id PK
        TEXT period_code UK
        TEXT draw_date
        TEXT status
    }
    customers {
        INTEGER id PK
        TEXT name UK
    }
    bet_slips {
        INTEGER id PK
        INTEGER period_id FK
        INTEGER customer_id FK
        TEXT entry_mode
        TEXT raw_number
    }
    bet_lines {
        INTEGER id PK
        INTEGER period_id FK
        INTEGER slip_id FK
        INTEGER customer_id FK
        TEXT bet_type
        TEXT number_text
        TEXT amount_dec
        INTEGER is_toad_adjustment
    }
```

### 2.3 SQLite `STRICT` Schema (`001_init.sql`)
> หมายเหตุ: SQLite ไม่มี `DECIMAL` native type ใน `STRICT` tables จึงเก็บยอดเงินแม่นยำสูงเป็น `TEXT` (serialized invariant decimal เช่น `"150.00"`) หรือ `INTEGER` minor units (สตางค์ × 10000) — **เลือกใช้ `INTEGER` ในหน่วย `amount_satang_x100` (1 บาท = 10,000 units, รองรับทศนิยม 4 ตำแหน่งแม่นยำ ไม่คลาดเคลื่อน floating-point และ `SUM` ใน SQL ได้เร็วกว่า `TEXT`)**

```sql
CREATE TABLE IF NOT EXISTS draw_periods (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    period_code TEXT    NOT NULL UNIQUE,       -- e.g. '2026-12-30'
    title       TEXT    NOT NULL,
    status      TEXT    NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'SETTLED', 'ARCHIVED')),
    created_at  TEXT    NOT NULL,              -- ISO-8601 UTC
    updated_at  TEXT    NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS payout_rates (
    period_id   INTEGER NOT NULL,
    bet_type    TEXT    NOT NULL CHECK (bet_type IN (
                    'TWO_UP', 'TWO_DOWN', 'THREE_UP', 'THREE_DOWN',
                    'RUN_TWO', 'RUN_THREE', 'THREE_TOAD')),
    base_rate   INTEGER NOT NULL CHECK (base_rate >= 0), -- อัตราจ่ายปกติ × 1 (เช่น 60, 500, 100)
    updated_at  TEXT    NOT NULL,
    PRIMARY KEY (period_id, bet_type),
    FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE
) STRICT;

CREATE TABLE IF NOT EXISTS number_limits (
    period_id       INTEGER NOT NULL,
    digit_length    INTEGER NOT NULL CHECK (digit_length IN (2, 3)),
    number_text     TEXT    NOT NULL,          -- zero-padded: '05', '459'
    multiplier_bps  INTEGER NOT NULL CHECK (multiplier_bps BETWEEN 0 AND 10000), -- 5000 = 0.5x
    PRIMARY KEY (period_id, digit_length, number_text),
    FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE
) STRICT;

CREATE TABLE IF NOT EXISTS customers (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    name        TEXT    NOT NULL UNIQUE COLLATE NOCASE,
    note        TEXT    NOT NULL DEFAULT '',
    created_at  TEXT    NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS bet_slips (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    period_id    INTEGER NOT NULL,
    customer_id  INTEGER NOT NULL,
    entry_mode   TEXT    NOT NULL CHECK (entry_mode IN (
                     'TWO_DIRECT', 'THREE_DIRECT_TOAD', 'THREE_PERM', 'RUN', 'DOOR_19', 'IMPORT_XLSM')),
    raw_input    TEXT    NOT NULL,             -- เช่น '338|100|0|0' เพื่อ audit / undo
    created_at   TEXT    NOT NULL,
    FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE,
    FOREIGN KEY (customer_id) REFERENCES customers(id) ON DELETE RESTRICT
) STRICT;

CREATE TABLE IF NOT EXISTS bet_lines (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    period_id           INTEGER NOT NULL,
    slip_id             INTEGER NOT NULL,
    customer_id         INTEGER NOT NULL,
    bet_type            TEXT    NOT NULL CHECK (bet_type IN (
                            'TWO_UP', 'TWO_DOWN', 'THREE_UP', 'THREE_DOWN',
                            'RUN_TWO', 'RUN_THREE', 'THREE_TOAD_ADJ')),
    number_text         TEXT    NOT NULL,      -- '00'..'99', '000'..'999', '0'..'9'
    amount_scaled       INTEGER NOT NULL,      -- บาท × 10,000 (รองรับทศนิยม 4 ตำแหน่งและค่าลบสำหรับ TOAD_ADJ)
    created_at          TEXT    NOT NULL,
    FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE,
    FOREIGN KEY (slip_id) REFERENCES bet_slips(id) ON DELETE CASCADE,
    FOREIGN KEY (customer_id) REFERENCES customers(id) ON DELETE RESTRICT
) STRICT;

CREATE TABLE IF NOT EXISTS risk_cut_configs (
    period_id       INTEGER NOT NULL,
    bet_type        TEXT    NOT NULL CHECK (bet_type IN (
                        'TWO_UP', 'TWO_DOWN', 'THREE_UP', 'THREE_DOWN',
                        'RUN_TWO', 'RUN_THREE')),
    rank_value      INTEGER NOT NULL CHECK (rank_value >= 1),
    selected_formula INTEGER NOT NULL DEFAULT 1 CHECK (selected_formula IN (1, 2, 3)),
    updated_at      TEXT    NOT NULL,
    PRIMARY KEY (period_id, bet_type),
    FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE
) STRICT;

CREATE TABLE IF NOT EXISTS draw_results (
    period_id   INTEGER NOT NULL,
    slot_code   TEXT    NOT NULL CHECK (slot_code IN (
                    'TWO_UP', 'TWO_DOWN', 'THREE_UP',
                    'THREE_DOWN_1', 'THREE_DOWN_2', 'THREE_DOWN_3', 'THREE_DOWN_4',
                    'RUN_TWO_1', 'RUN_TWO_2',
                    'RUN_THREE_1', 'RUN_THREE_2', 'RUN_THREE_3')),
    number_text TEXT    NOT NULL,              -- '-' หรือเลข zero-padded
    PRIMARY KEY (period_id, slot_code),
    FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE CASCADE
) STRICT;

CREATE TABLE IF NOT EXISTS audit_logs (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    period_id   INTEGER,
    action      TEXT    NOT NULL,              -- 'CLEAR_ALL', 'CLEAR_TYPE', 'UPDATE_RATE', 'IMPORT_XLSM', 'BACKUP'
    detail_json TEXT    NOT NULL,
    created_at  TEXT    NOT NULL,
    FOREIGN KEY (period_id) REFERENCES draw_periods(id) ON DELETE SET NULL
) STRICT;
```

### 2.4 Composite Indexes & Query Patterns
```sql
-- 1. SUMSELL / NUM* aggregation (O(rows_in_period) แทน SUMIF 1M แถว)
CREATE INDEX IF NOT EXISTS idx_bet_lines_period_type_num
    ON bet_lines(period_id, bet_type, number_text);

-- 2. Customer ledger / Customer drill-down
CREATE INDEX IF NOT EXISTS idx_bet_lines_period_customer
    ON bet_lines(period_id, customer_id, bet_type);

-- 3. Slip undo / Bet list newest-first
CREATE INDEX IF NOT EXISTS idx_bet_slips_period_created
    ON bet_slips(period_id, id DESC);

-- 4. Delete / FK cascade performance
CREATE INDEX IF NOT EXISTS idx_bet_lines_slip_id
    ON bet_lines(slip_id);
```

### 2.5 Migration Strategy
- ใช้ `PRAGMA user_version` เป็นเลขเวอร์ชัน schema (`0 → 1 → ...`)
- ก่อนรัน migration ใหม่ทุกครั้ง ให้เรียก `VACUUM INTO '<db>.pre_vN.bak'` อัตโนมัติ
- ทุก migration รันใน `BEGIN IMMEDIATE ... COMMIT` พร้อม rollback หากเกิด error
- ห้ามใช้ `SELECT *` ใน repository code — ระบุชื่อคอลัมน์ชัดเจนเสมอ

---

## 3. WinForms UI/UX Architecture & Component Contracts

### 3.1 Main Shell (`MainForm`)
```text
+-------------------------------------------------------------------------+
| [Logo] Lotto Manager   งวด: [2026-12-30 ▼] [+งวดใหม่] [นำเข้า.xlsm] [สำรอง] |
+---------------------+---------------------------------------------------+
| 1. อัตราจ่าย/เลขอั้น   |                                                   |
| 2.1 กรอกโพย         |              Active Content Host                  |
| 2.2 ดูโพย           |           (Swapped UserControl View)              |
| 3. สรุปยอดขาย        |                                                   |
| 4. ตัดส่ง 2 ตัวบน     |                                                   |
| 5. ตัดส่ง 2 ตัวล่าง    |                                                   |
| 6. ตัดส่ง 3 ตัวบน     |                                                   |
| 7. ตัดส่ง 3 ตัวล่าง    |                                                   |
| 8. ตัดส่ง วิ่ง 2 ตัว    |                                                   |
| 9. ตัดส่ง วิ่ง 3 ตัว    |                                                   |
| 10. สรุปรางวัล/กำไร   |                                                   |
| 11. สรุปยอดหนี้ลูกค้า  |                                                   |
| 0. ออก              |                                                   |
+---------------------+---------------------------------------------------+
| DB: lotto.db (WAL) | ยอดขายรวม: 16,911.00 | 200 รายการ | Backup: ล่าสุด 10:15 |
+-------------------------------------------------------------------------+
```

### 3.2 Reusable `RiskCutView` & Chart Architecture
ทั้ง 6 ประเภท (`NUM2`, `NUM2D`, `NUM3`, `NUM3D`, `NUM1-2`, `NUM1-3`) ใช้ **Control เดียวกัน** (`RiskCutView` + `RiskCutPresenter`) โดย inject `BetType` เข้าไป:
- Header: `NumericUpDown` ปรับ `Rank` (พร้อม Debounce/ปุ่มคำนวณ), สรุป KPI Card ของ `สูตร 1`, `สูตร 2`, `สูตร 3` (`cutLimit`, `totalKeep`, `totalSend`, `minProf`, `maxProf`), และปุ่ม `Export .xlsx`
- `TabControl`:
  - Tab 1: **ตารางคำนวณตัดส่ง** (`DataGridView` แบบ `DoubleBuffered` + `ReadOnly` + Virtual/BindingSource รองรับ 1,000 แถวไม่กระตุก)
  - Tab 2: **กราฟ `Income's analysis`** (`ScottPlot.WinForms` `FormsPlot` วาด 3 เส้น F1/F2/F3 หรือ 6 เส้นสำหรับ `NUM3D` พร้อม Hover Crosshair/Legend)
  - Tab 3: **รายงานตัดส่ง (`RPTNUM*`)** แสดงคอลัมน์ `ลำดับ, เลข, ยอดซื้อ, รับ/ส่ง สูตร 1, 2, 3`

### 3.3 WinForms UI State Matrix
| State | Required Implementation |
| :--- | :--- |
| **First Use / Empty** | หากยังไม่มีงวดหรือรายการขาย แสดง Panel อธิบาย + ปุ่ม CTA ("สร้างงวดใหม่" / "นำเข้าจาก lotto_v3.xlsm" / "ไปหน้ากรอกโพย") |
| **Filtered Empty** | แยกจาก Empty จริง แสดงข้อความ "ไม่พบรายการตามตัวกรอง" + ปุ่ม "ล้างตัวกรอง" |
| **Loading (Async)** | งาน Import/Export/Recalc ขนาดใหญ่รันผ่าน `Task.Run` + `CancellationToken` และ disable เฉพาะปุ่มที่กำลังทำงาน (Cursor `WaitCursor` + ProgressBar) |
| **Validation** | `ErrorProvider` แสดงไอคอนและข้อความข้างช่องที่ผิด ไม่ใช้ `MessageBox` เด้งขัดจังหวะขณะคีย์ |
| **Busy Guard** | ปิดปุ่ม Submit/Export ระหว่างกำลังบันทึก เพื่อป้องกันการกด Enter ซ้ำ/double-submit |
| **Error** | แสดงข้อความภาษาไทยเข้าใจง่าย + ปุ่ม Retry โดยรักษาค่าที่ผู้ใช้กรอกไว้ และไม่โชว์ raw stack trace บน UI |
| **Destructive Confirm** | `ConfirmClearDialog` บังคับพิมพ์รหัสสุ่ม 4 หลัก (`1000–9999`) พร้อมแสดงจำนวนรายการและยอดเงินที่จะถูกลบ |

### 3.4 Interface Contracts (`Lotto.Application`)
- `IBetEntryService`:
  - `Task<SubmitSlipResult> SubmitFastEntryAsync(FastEntryRequest req, CancellationToken ct)`
  - `Task<int> UndoLastSlipAsync(long periodId, CancellationToken ct)`
  - `Task<ClearResult> ClearBetsAsync(long periodId, BetType? betType, string expectedToken, string enteredToken, CancellationToken ct)`
- `IRiskCutEngine`:
  - `RiskCutReport Calculate(BetType type, IReadOnlyList<NumberAggregate> aggregates, decimal baseRate, IReadOnlyDictionary<string, decimal> limits, int rank, decimal toadAdjustment)`
- `ILegacyXlsmImporter`:
  - `Task<ImportSummary> ImportAsync(string xlsmPath, long targetPeriodId, CancellationToken ct)`
- `IExcelExporter`:
  - `Task ExportCutReportAsync(RiskCutReport report, string outputPath, CancellationToken ct)`
  - `Task ExportPrizeReportAsync(PrizeSettlementResult result, string outputPath, CancellationToken ct)`
  - `Task ExportCustomerLedgerAsync(CustomerLedgerReport report, string outputPath, CancellationToken ct)`

---

## 4. Security & STRIDE Threat Model (Local Desktop)

| Component / Boundary | STRIDE Category | Threat | Mitigation / Control |
| :--- | :--- | :--- | :--- |
| `.xlsm` Legacy Importer | Tampering / Code Execution | ไฟล์ `.xlsm` ฝัง VBA malicious macro | อ่านเฉพาะ OOXML worksheet values ผ่าน `ClosedXML` ห้ามใช้ Excel COM และห้ามโหลด/รัน `vbaProject.bin` |
| `.xlsx` Report Exporter | Tampering (Formula Injection) | ชื่อลูกค้าขึ้นต้นด้วย `=`, `+`, `-`, `@`, `\t`, `\r` | Sanitize string ก่อนเขียนลง cell (บังคับ Cell DataType = Text หรือ prefix `'`) |
| SQLite Data Layer | Tampering / SQL Injection | Concatenation ชื่อลูกค้าเข้ากับ SQL | ใช้ Dapper Parameterized Queries 100% + `PRAGMA foreign_keys = ON` + `STRICT` tables |
| Clear / Delete Operations | Repudiation / Data Loss | ล้างข้อมูลผิดงวดหรือไม่มีหลักฐาน | บังคับ `ConfirmClearDialog` (CSPRNG 4 หลัก), Auto-backup `VACUUM INTO`, และเขียน `audit_logs` |
| `lotto.db` Local File | Information Disclosure | ไฟล์ฐานข้อมูลวางในโฟลเดอร์แชร์สาธารณะ | เก็บใน `%LOCALAPPDATA%\LottoWinForms\` และไม่ log ข้อมูลโพย/ชื่อลูกค้าลง debug log |
| Input Parsing | Denial of Service | กรอกตัวเลขมหาศาล, ว่าง, NaN, `rank = 0` | Parse-once strict validator (`decimal.TryParse` with `NumberStyles.Number`, range checks, max payload guard) |

---

## 5. Architecture Decision Records (MADR)

### ADR-001: Target Runtime — `.NET 8.0-windows` LTS (`net8.0-windows`, C# 12)
- **Status**: Accepted (`2026-12-28` — ผู้ใช้เลือก `Q1: b`)
- **Context**: เครื่องพัฒนาตรวจสอบแล้วมี `Microsoft.NETCore.App 10.0.12` และ `Microsoft.WindowsDesktop.App 10.0.12` แต่ผู้ใช้เลือก **LTS** เพื่อความเสถียรระยะยาวและความเข้ากันได้ของ NuGet
- **Options**:
  - A) `net10.0-windows` (Pros: ตรงกับ Runtime บนเครื่อง; Cons: เวอร์ชันใหม่กว่า)
  - B) `net8.0-windows` LTS (Pros: LTS เสถียรและ NuGet รองรับครบ; Cons: ต้องติดตั้งเพิ่มทั้ง `.NET 8 SDK` และ `.NET 8 Windows Desktop Runtime` ก่อน Phase 1)
- **Decision**: เลือก **`net8.0-windows` LTS** (C# 12) สำหรับ `Lotto.WinForms` และ `net8.0` สำหรับ `Lotto.Domain`/`Application`/`Infrastructure`

### ADR-002: UI Architecture — WinForms MVP (Passive View)
- **Status**: Accepted
- **Context**: ต้องการ native Windows app ที่ตอบสนองคีย์บอร์ดไวและดูแลง่ายระยะยาว
- **Options**: A) WinForms Code-Behind, B) WinForms MVP (Passive View), C) WPF/MVVM
- **Decision**: เลือก **WinForms MVP (Passive View)** เพราะแยก business logic ออกไปทดสอบ parity ได้เต็มที่โดยไม่ผูกกับ Control, ใช้โครงสร้างที่ Agent สร้างและแก้ได้แม่นยำกว่า XAML binding ที่ซับซ้อน

### ADR-003: Persistence — SQLite (`Microsoft.Data.Sqlite` + Dapper)
- **Status**: Accepted
- **Context**: ต้องการเก็บข้อมูลหลายงวด เร็ว Offline ไม่ต้องลง DB server
- **Options**: A) SQLite + Dapper, B) SQLite + EF Core, C) JSON/CSV files
- **Decision**: เลือก **SQLite + Dapper** เพราะคุม `PRAGMA`, `BEGIN IMMEDIATE`, `STRICT`, `VACUUM INTO` และ SQL aggregation (`GROUP BY`) ได้โดยตรง ไม่มี EF migration overhead และเร็วมากสำหรับ 50,000+ rows

### ADR-004: Excel I/O — `ClosedXML` (Pure Managed)
- **Status**: Accepted
- **Context**: ต้องอ่าน `.xlsm` เดิม และ Export `.xlsx` (`cut*`, `prize_rpt_*`, `report_*`) พร้อม Print Titles `$1:$5`
- **Options**: A) `ClosedXML` (MIT, ไม่ต้องมี Excel), B) Excel COM Interop (ต้องมี Excel, เสี่ยงค้าง/รัน macro), C) CSV อย่างเดียว (เสีย formatting/print titles)
- **Decision**: เลือก **`ClosedXML`** (ตรวจสอบเวอร์ชันที่รองรับ `.NET 8` ตอน `dotnet add package`)

### ADR-005: Charts — `ScottPlot.WinForms`
- **Status**: Accepted
- **Context**: ต้องวาดกราฟ `Income's analysis` ทั้ง 6 หน้า (รองรับ 45, 100, 120, 1,000 จุด, สูงสุด 6 เส้นพร้อมกันใน `NUM3D`)
- **Options**: A) `ScottPlot.WinForms` (MIT, เร็ว, modern interactive zoom/crosshair), B) Custom GDI+ (ต้องเขียนแกน/legend/tooltip เอง), C) `System.Windows.Forms.DataVisualization` (legacy / ช้าใน .NET ใหม่)
- **Decision**: เลือก **`ScottPlot.WinForms`**

### ADR-006: Monetary Precision & Excel Parity
- **Status**: Accepted (`2026-12-28` — ผู้ใช้เลือก `Q4: a`)
- **Context**: Excel คำนวณด้วย IEEE-754 double (`8,553.333333333334`) และใช้ `ROUNDDOWN(G12/E12, 0)`
- **Decision**: ใช้ `decimal` ใน `Lotto.Domain` และ `INTEGER` (`× 10,000`) ใน SQLite เพื่อหลีกเลี่ยง floating-point drift พร้อมกำหนด Rounding Rule ตรงตาม `lotto_v3.xlsm`: `keep = decimal.Truncate(cutPayout / effRate)` และ `income = totalKeep - cutPayout` (Parity tolerance `< 0.01` บาทสำหรับการเปรียบเทียบกับ Excel double)
