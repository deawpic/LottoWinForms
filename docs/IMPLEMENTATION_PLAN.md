# Master Implementation Plan: Agent Upgrade & `lotto_v3.xlsm` → WinForms Migration

> **Status**: Phases 0–5 Completed & Verified · Phase 6: `6.1`, `6.2`, `6.3`, `6.5` Verified (`2026-12-28`) — เหลือ `6.4` (`dotnet publish`) + ตรวจ GUI รอบสุดท้ายหลังแก้ font/card layout และเมนู 2.2
> **Related Docs**:
> - [SPEC_LOTTO_WINFORMS.md](file:///c:/Ai_code/Lotto_agent/docs/SPEC_LOTTO_WINFORMS.md)
> - [ARCHITECTURE_WINFORMS.md](file:///c:/Ai_code/Lotto_agent/docs/ARCHITECTURE_WINFORMS.md)
> - [AGENT_UPGRADE_PLAN.md](file:///c:/Ai_code/Lotto_agent/docs/AGENT_UPGRADE_PLAN.md)
> - [QA_REPORT.md](file:///c:/Ai_code/Lotto_agent/docs/QA_REPORT.md)

---

## 0. Environment Prerequisites (Verified 2026-12-28)

| Tool / Runtime | Status | Verified Output / Action Needed |
| :--- | :--- | :--- |
| Windows OS / PowerShell 5.1 | ✅ Ready | Native Windows workspace `c:\Ai_code\Lotto_agent` |
| Python | ✅ Ready | `Python 3.13.5` (ใช้รัน `harness` และสคริปต์ parity/extract) |
| `.NET Core Runtime` | ✅ Present (v10) | `Microsoft.NETCore.App 10.0.12` *(หมายเหตุ: เลือกเป้าหมาย `.NET 8 LTS` ตาม Q1: b)* |
| `.NET Windows Desktop Runtime` | ✅ Present (v10) | `Microsoft.WindowsDesktop.App 10.0.12` *(ต้องติดตั้งเพิ่ม v8 Desktop Runtime)* |
| **`.NET 8 SDK + Desktop Runtime (LTS)`** | ✅ **Ready** | `dotnet --version` → `8.0.428`, `Microsoft.WindowsDesktop.App 8.0.34` (exit `0`) |

> **Governance Reminder**: ปฏิบัติตาม **Iron Law #5 (Strict Zero-Test Policy by Default)** — ทุก Phase ใช้การตรวจสอบแบบเบา (`dotnet build --no-restore -nologo -v quiet`, static checks, และ CLI Golden Parity check) โดย **ไม่เขียน/ไม่รัน unit test runner** เว้นแต่ผู้ใช้จะสั่งชัดเจน

---

## 1. Phase-by-Phase Roadmap

### Phase 0: Environment Setup, Agent/Skill Upgrade & Harness Enhancement
- **Owner**: `architect_agent` + User (ติดตั้ง SDK)
- **Tasks**:
  - [x] 0.1 ติดตั้ง `.NET 8 SDK` (LTS, รวม `.NET 8 Windows Desktop Runtime` ตามการตัดสินใจ Q1: b) และยืนยันด้วย `dotnet --list-sdks` (`8.0.428` / `8.0.34`)
  - [x] 0.2 สร้างสกิลปรับแต่งใหม่ใน `.agents/skills/`:
    - `csharp-winforms-dev/SKILL.md` (จาก `csharp-pro`)
    - `sqlite-desktop-data/SKILL.md` (จาก `sqlite-development`)
    - `excel-vba-migration/SKILL.md` (จาก `legacy-modernizer`)
    - `windows-shell-safety/SKILL.md` (จาก `windows-agent-shell`)
    - `winforms-ui-ux/SKILL.md` (สร้างใหม่)
  - [x] 0.3 ปรับปรุงสกิลเดิม: `software-architecture/SKILL.md` (merge `dotnet-architect`), `code-review/SKILL.md` (merge `clean-code-guard`), `qa-automation/SKILL.md` (เพิ่ม `.NET` static gate), `docs/policies/unittest-policy.md`
  - [x] 0.4 อัปเดต `AGENTS.md` เพิ่ม Task-Keyed Router Table + Locked Decisions + 7-agent roster
  - [x] 0.5 อัปเกรด `harness/verifier.py`, `harness/prompt_builder.py`, `harness/state_machine.py`, `harness/cli.py` และ `.gitignore`
- **Verification Gate**: `dotnet --list-sdks` exit `0` + `python -m py_compile harness/*.py` exit `0` + `python -m harness.cli status` แสดงผลภาษาไทยปกติ

### Phase 1: Solution Scaffolding & Pure Domain Engine (`Lotto.Domain`)
- **Owner**: `dotnet_backend_agent` (reviewed by `reviewer_agent`)
- **Tasks**:
  - [x] 1.1 สร้าง `LottoWinForms.sln` และ 4 โปรเจกต์ (`Lotto.Domain`, `Lotto.Application`, `Lotto.Infrastructure`, `Lotto.WinForms`) พร้อมเปิด `<Nullable>enable</Nullable>` และ `<ImplicitUsings>enable</ImplicitUsings>`
  - [x] 1.2 สร้าง Entities, Enums, ValueObjects (`LotteryNumber`, `BetType`, `RiskFormula`)
  - [x] 1.3 สร้าง `NumberExpansionService` (2 ตัว, 3 ตัว/โต๊ด + residual `toadAdjustment`, ก3/ก6, วิ่ง, 19 ประตู — แก้บั๊กเลขตอง `111`)
  - [x] 1.4 สร้าง `PayoutCalculator` (`effRate = baseRate * (limitFactor ?? 1.0m)`)
  - [x] 1.5 สร้าง `RiskCutEngine` (สูตร 1, 2, 3 สำหรับทั้ง 6 ประเภท รวมถึง `NUM3D` 4-draw min/max, `NUM1-2` 45 คู่, `NUM1-3` 120 ชุด)
  - [x] 1.6 สร้าง `PrizeSettlementEngine` (12 ช่องรางวัล, `MaxCase`, 4-mode matrix) และ `CustomerLedgerEngine`
  - [x] 1.7 สร้าง `tools/parity_check/` CLI เปรียบเทียบผลจาก `lotto_v3.xlsm` Golden Fixture (`NUM2` 200 รายการ, `rank=45`, `baseRate=60`)
- **Verification Gate**: `dotnet build LottoWinForms.sln -c Release --no-restore "-p:TreatWarningsAsErrors=true" -nologo -v quiet` exit `0` (`0 Warning(s) 0 Error(s)`) + `parity_check` **29/29 PASS (`diff=0`)**

### Phase 2: SQLite Persistence, Backup & Excel I/O (`Lotto.Infrastructure`)
- **Owner**: `dotnet_backend_agent`
- **Tasks**:
  - [x] 2.1 เพิ่ม NuGet packages ที่ระบุใน ADR (ตรวจเวอร์ชันเข้ากันได้ก่อนเพิ่ม): `Microsoft.Data.Sqlite`, `Dapper`, `ClosedXML`
  - [x] 2.2 สร้าง `SqliteConnectionFactory` (บังคับ `foreign_keys=ON`, `WAL`, `synchronous=FULL`, `busy_timeout=5000`) และ `SchemaMigrator` (`001_init.sql` `STRICT` + Composite Indexes)
  - [x] 2.3 สร้าง Dapper Repositories (Parameterized queries 100%, `BEGIN IMMEDIATE` write transactions)
  - [x] 2.4 สร้าง `SqliteBackupService` (`VACUUM INTO` + safe restore check)
  - [x] 2.5 สร้าง `LegacyXlsmImporter` (อ่านเฉพาะ OOXML cell values ไม่รัน VBA)
  - [x] 2.6 สร้าง `CutExcelExporter`, `PrizeExcelExporter`, `SettlementExcelExporter` (sanitize formula injection +ตั้ง Print Titles `$1:$5`)
  - [x] 2.7 สร้าง `ReportPrintService` (`PrintDocument` สำหรับพิมพ์รายงาน/สลิป) *(วางที่ `src/Lotto.WinForms/Services/ReportPrintService.cs` เนื่องจากใช้ `System.Drawing.Printing` บน `net8.0-windows`)*
- **Verification Gate**: `dotnet build LottoWinForms.sln -c Release --no-restore "-p:TreatWarningsAsErrors=true" -nologo -v quiet` exit `0` *(หมายเหตุ: `LottoRepository` แก้ Dapper `Int64`/`CAST(COALESCE(SUM(...), 0) AS INTEGER)` แล้ว)*

### Phase 3: Application Use-Cases & Validation (`Lotto.Application`)
- **Owner**: `dotnet_backend_agent`
- **Tasks**:
  - [x] 3.1 สร้าง Interfaces (`ILottoRepository`, `IBackupService`, `IExcelImporter`, `IExcelExporter`, `IReportPrintService`)
  - [x] 3.2 สร้าง Strict Validators (reject partial parse, negative/zero amounts, invalid digit length, invalid `rank`)
  - [x] 3.3 สร้าง `ConfirmationTokenService` (CSPRNG 4 หลัก `1000..9999`)
  - [x] 3.4 สร้าง Services: `PeriodService`, `BetEntryService` (FastEntry, Undo Last Slip, Safe Clear + Auto-Backup), `SalesSummaryService`, `CutAnalysisService`, `SettlementService` *(รวมใน `src/Lotto.Application/Services/WorkspaceServices.cs`)*
- **Verification Gate**: `dotnet build LottoWinForms.sln -c Release --no-restore "-p:TreatWarningsAsErrors=true" -nologo -v quiet` exit `0`

### Phase 4: WinForms Shell & Entry/Catalog Screens (`Lotto.WinForms` Part 1)
- **Owner**: `winforms_ui_agent`
- **Tasks**:
  - [x] 4.1 เพิ่ม NuGet: `Microsoft.Extensions.DependencyInjection`, `ScottPlot.WinForms`
  - [x] 4.2 ตั้งค่า `Program.cs` (`PerMonitorV2` High-DPI, DI container, Global Exception Handler, Thai-safe `AppTheme`)
  - [x] 4.3 สร้าง `MainForm` (Left Navigation Rail ครบ 13 รายการ, Period Selector, Import/Backup toolbar, StatusBar) + `PeriodManagerDialog` + `ConfirmClearDialog`
  - [x] 4.4 สร้าง `RateLimitView` + Presenter (อัตราจ่าย 7 ชนิด + ตารางเลขอั้น 2/3 ตัว + `ErrorProvider`)
  - [x] 4.5 สร้าง `FastEntryView` + Presenter (5 แถว, Keyboard-first Enter-to-next/submit, Active Field Highlight, แสดง Last Slip + Undo button)
  - [x] 4.6 สร้าง `BetListView` + Presenter (Double-buffered `DataGridView`, filter ตามประเภท/ลูกค้า/เลข, Safe Clear รายประเภท/ทั้งหมด)
  - [x] 4.7 สร้าง `SalesSummaryView` + Presenter (KPI ยอดรวม 6 ประเภท + `toadAdjustment` + ตารางยอดรายเลข)
- **Verification Gate**: `dotnet build LottoWinForms.sln -c Release --no-restore "-p:TreatWarningsAsErrors=true" -nologo -v quiet` exit `0`

### Phase 5: Risk-Cut Analysis, Charts, Prize & Customer Settlement (`Lotto.WinForms` Part 2)
- **Owner**: `winforms_ui_agent`
- **Tasks**:
  - [x] 5.1 สร้าง Reusable `RiskCutView` + `RiskCutPresenter` ใช้ร่วมกันทั้ง 6 เมนู (`2 ตัวบน`, `2 ตัวล่าง`, `3 ตัวบน`, `3 ตัวล่าง`, `วิ่ง 2 ตัว`, `วิ่ง 3 ตัว`)
  - [x] 5.2 เชื่อม `ScottPlot.WinForms` (`FormsPlot`) วาดกราฟ `Income's analysis` (3 เส้น F1/F2/F3 และ 6 เส้นสำหรับ `NUM3D`) พร้อม interactive hover/legend
  - [x] 5.3 เพิ่ม Tab รายงานตัดส่ง (`RPTNUM*`) + ปุ่ม Export `.xlsx` / Print
  - [x] 5.4 สร้าง `PrizeSummaryView` + Presenter (กรอกรางวัล 12 ช่อง, ปุ่ม `Max Case`, ตารางเปรียบเทียบ 4 โหมด, Export/Print)
  - [x] 5.5 สร้าง `CustomerLedgerView` + Presenter (KPI จ่ายรางวัล/เก็บหนี้, ค้นหาชื่อลูกค้า, ดูรายการโพยรายบุคคล, Export/Print)
- **Verification Gate**: `dotnet build LottoWinForms.sln -c Release --no-restore "-p:TreatWarningsAsErrors=true" -nologo -v quiet` exit `0` *(หมายเหตุ: ปรับ `AddFormulaCard`/`AddKpi` เป็น `TableLayoutPanel` `AutoSize` แล้ว — รอผู้ใช้ตรวจ GUI รอบสุดท้าย)*

### Phase 6: Final Parity Audit, Release Packaging & QA Gate
- **Owner**: `qa_agent` + `reviewer_agent`
- **Tasks**:
  - [x] 6.1 รัน Full Parity Audit เทียบ `lotto_v3.xlsm` ครบทุกประเภท (`NUM2`, `NUM2D`, `NUM3`, `NUM3D`, `NUM1-2`, `NUM1-3`, `PRIZE`, `DB`, รวมถึงเคสโต๊ดและเลขตอง `111`) *(Verified: **98/98 PASS, `diff=0`, `EXIT:0`** — `NUM2`+`PRIZE(00)` เทียบค่า cache จริงในไฟล์, `NUM2D` ใช้ยอดจริง `SELL!F29:H` (`8,266.00`), `NUM3`/`NUM3D`/`NUM1-2`/`NUM1-3`/`PRIZE(MaxCase)` เทียบ independent Excel-formula oracle เนื่องจาก cache ในชีตเหล่านี้เป็น `0`; ไม่มีชีตชื่อ `DB` ในไฟล์จริง มีเพียง template `DBTP`)*
  - [x] 6.2 ตรวจ Static Hardening: `dotnet build LottoWinForms.sln -c Release /p:TreatWarningsAsErrors=true -nologo` *(Verified: `0 Warning(s) 0 Error(s)`, exit `0`)*
  - [x] 6.3 ตรวจ Security: formula-injection escaping, no VBA execution, parameterized SQL, backup/restore
  - [ ] 6.4 Package Windows Release: `dotnet publish src/Lotto.WinForms/Lotto.WinForms.csproj -c Release -r win-x64 --self-contained false` (หรือ `--self-contained true` หากต้องการรันเครื่องที่ไม่มี .NET Desktop Runtime) *(Did Not Run: ยังไม่มีโฟลเดอร์ `publish/`)*
  - [x] 6.5 ออกรายงาน `docs/QA_REPORT.md` แยกชัดเจนระหว่าง Passed / Failed / Did Not Run
- **Verification Gate**: Release build exit `0` ✅ · `docs/QA_REPORT.md` verified ✅ · Publish **Did Not Run** · Full multi-sheet parity **Pending**

---

## 2. Summary Matrix (Harness-Ready)

| Phase | Owner Agent | Main Target Paths | Verification Command / Gate | Definition of Done |
| :---: | :--- | :--- | :--- | :--- |
| **0** | `architect_agent` | `.agents/skills/*`, `AGENTS.md`, `harness/*`, `.gitignore` | `dotnet --list-sdks` + `python -m py_compile harness/*.py` | SDK พร้อม, สกิลปรับแต่งครบ, Harness รองรับ `.NET` |
| **1** | `dotnet_backend_agent` | `LottoWinForms.sln`, `src/Lotto.Domain/*`, `tools/parity_check/*` | `dotnet build` + parity CLI check | สูตรตรง `lotto_v3.xlsm` Golden Fixture 100% |
| **2** | `dotnet_backend_agent` | `src/Lotto.Infrastructure/*` | `dotnet build` + `.xlsm` import smoke | SQLite WAL+STRICT พร้อม, Import/Export ไม่ใช้ Excel |
| **3** | `dotnet_backend_agent` | `src/Lotto.Application/*` | `dotnet build` | Use-cases + Validators + 4-digit token ครบ |
| **4** | `winforms_ui_agent` | `src/Lotto.WinForms/*` (Shell, Entry, BetList, Summary, Rates) | `dotnet build` | คีย์โพยผ่านคีย์บอร์ดและจัดการงวดได้ |
| **5** | `winforms_ui_agent` | `src/Lotto.WinForms/Views/{RiskCut,PrizeSummary,CustomerLedger}/*` | `dotnet build` + manual UI check | ครบ 13 เมนู, 6 กราฟ, MaxCase, ยอดหนี้ลูกค้า |
| **6** | `qa_agent` | `docs/QA_REPORT.md`, `publish/` | `dotnet build -c Release /p:TreatWarningsAsErrors=true` + `publish` | Release binary พร้อมใช้งาน + รายงาน QA ครบ |

---

## 3. Rollback & Risk Mitigations
- **Parallel Run (Strangler Transition)**: เก็บไฟล์ `lotto_v3.xlsm` เดิมไว้ในโหมด Read-Only ตลอดช่วง migration เพื่อใช้เทียบตัวเลขจริงจนกว่าจะผ่าน 1–2 งวดจริง
- **Database Safety**: ทุกการล้างข้อมูลและการอัปเกรด schema ทำ `VACUUM INTO` backup อัตโนมัติลง `%LOCALAPPDATA%\LottoWinForms\backups\`
- **WinForms Build Risk**: โปรเจกต์ล็อกเป้าหมายไว้ที่ `net8.0-windows` LTS ตาม `ADR-001` (ติดตั้ง `.NET 8 SDK` ก่อนเริ่ม Phase 1)
