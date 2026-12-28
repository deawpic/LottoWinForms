# QA Verification Report: `LottoWinForms` (`lotto_v3.xlsm` → `.NET 8.0-windows` WinForms)

> **Date**: `2026-12-28`
> **Target Runtime**: `.NET 8.0-windows` LTS (`SDK 8.0.428`, `Microsoft.WindowsDesktop.App 8.0.34`, C# 12)
> **Policy**: Zero-Test Policy by Default (Iron Law #5) — no unit test files created or executed.

---

## 1. Summary of Verification Results

| Gate | Command / Method | Result | Evidence |
| :--- | :--- | :--- | :--- |
| **Environment Check** | `dotnet --list-sdks` / `dotnet --list-runtimes` | **PASSED** | `8.0.428`, `Microsoft.NETCore.App 8.0.34`, `Microsoft.WindowsDesktop.App 8.0.34` (`EXIT:0`) |
| **Release Build (Strict)** | `dotnet build LottoWinForms.sln -c Release "-p:TreatWarningsAsErrors=true" -nologo -v quiet` | **PASSED** | `Build succeeded. 0 Warning(s) 0 Error(s)` (`EXIT:0`, 6.19s) |
| **Golden Parity CLI** | `dotnet run --project tools/parity_check/parity_check.csproj --no-build -c Release -- lotto_v3.xlsm` | **PASSED** | **98 / 98 checks passed**, `diff = 0` (`EXIT:0`) |
| **Unit Test Suite** | Not executed (Zero-Test Policy) | **DID NOT RUN** | No `*Tests.cs` files created; user did not opt into Testing Mode |
| **Manual GUI Visual Run** | Not executed in headless shell | **DID NOT RUN** | Interactive click-through & High-DPI rendering should be checked manually by user |

---

## 2. Verified Full Parity Output (`tools/parity_check`)

- Source: `lotto_v3.xlsm` (`RATELIMIT` 2D=`13`, 3D=`14`)
- **All 98 checks passed (`diff = 0`, `EXIT:0`)**:
  - **`NUM2`** (real `SELL!B29:D`, 100 rows, `8,645.00` vs Excel cached values): **22 / 22 PASS**
    - `cutLimit`: F1=`4,740`, F2=`8,553.3333`, F3=`7,142`
    - `totalKeep`: F1=`7,104`, F2=`8,609`, F3=`8,376`
    - `totalSend`: F1=`1,541`, F2=`36`, F3=`269`
    - `minIncome`: F1=`2,364`, F2=`55.6667`, F3=`1,234` | `maxIncome`: F1=`5,904`, F2=`7,409`, F3=`7,176`
    - Sample `00` (`keep/send`): F1=`79/71`, F2=`142/8`, F3=`119/31`
  - **`NUM2D`** (real `SELL!F29:H`, 100 rows, `8,266.00`, `rank=69`, `baseRate=60` vs Excel-formula oracle; sheet cache is `0`): **16 / 16 PASS**
  - **`NUM3`** (golden fixture + real 3D limits + `toadAdjustment=40`, `rank=699`, `baseRate=500` vs Excel-formula oracle): **12 / 12 PASS**
  - **`NUM3D`** (golden fixture + 4-draw overlap exclusion, `rank=780`, `baseRate=120` vs Excel-formula oracle): **12 / 12 PASS**
  - **`NUM1-2`** (45 unique pairs `C(10,2)`, `rank=9`, `baseRate=3`, F3 start `2*baseRate+1=7`): **11 / 11 PASS**
  - **`NUM1-3`** (120 unique triples `C(10,3)`, `rank=8`, `baseRate=2`, F3 start `3*baseRate+1=7`): **11 / 11 PASS**
  - **`PRIZE`** (cached `PRIZE(00)`: All-In=`-355`, F1=`2,364`, F2=`55.6667`, F3=`1,234` + multi-type 12-slot `MaxCase`): **9 / 9 PASS**
  - **Expansion & Bug Fixes**: `111` perm count=`1`, `Door19(5)` count=`19`, `Toad(338,100)` adj=`40`, `Toad(123,60)` unique perms=`6` & adj=`-12`: **5 / 5 PASS**
  - *Note*: `lotto_v3.xlsm` does not contain a sheet named `DB` (only template `DBTP`). Cached sheets `NUM2D`/`NUM3`/`NUM3D`/`NUM1-2`/`NUM1-3` are `0` in the saved workbook, so those were verified against an independent Excel-formula oracle extracted read-only from the workbook XML.

---

## 3. Architecture & Governance Checklist

- [x] **4-project Clean Architecture**: `Lotto.Domain`, `Lotto.Application`, `Lotto.Infrastructure`, `Lotto.WinForms` + `tools/parity_check`
- [x] **Zero VBA / Zero Excel COM**: Managed OOXML only (`ClosedXML 0.104.*`)
- [x] **Legacy DRM Removed**: `Module7.chktrial` WMI lock and `"1234"` password omitted
- [x] **Decimal Money Math**: `decimal` throughout `Lotto.Domain`, scaled `INTEGER` (`× 10,000`) in SQLite `STRICT` tables
- [x] **SQLite Durability & Security**: `foreign_keys = ON`, `journal_mode = WAL`, `synchronous = FULL`, `busy_timeout = 5000`, `BEGIN IMMEDIATE`, parameterized Dapper SQL, `VACUUM INTO` backups
- [x] **Excel Formula-Injection Safe Export**: `ExcelSafety.SetSafeText` neutralizes leading `=`, `+`, `-`, `@`, `\t`, `\r` and prints `$1:$5` Print Titles on cut reports
- [x] **CSPRNG Confirmation Code**: `RandomNumberGenerator.GetInt32(1000, 10000)` in `ConfirmClearDialog`
- [x] **High-DPI & Charts**: `HighDpiMode.PerMonitorV2`, centralized `AppTheme`, `DoubleBuffered` `DataGridView`, `ScottPlot.WinForms` `FormsPlot`
- [x] **Known NuGet Note**: `NU1701` (OpenTK transitive dependency inside `ScottPlot.WinForms 5.0.56`) suppressed cleanly in `Lotto.WinForms.csproj`

---

## 4. How to Run / Publish

```powershell
# Run in Release mode
dotnet run --project src/Lotto.WinForms/Lotto.WinForms.csproj -c Release

# Publish standalone executable folder for Windows x64
dotnet publish src/Lotto.WinForms/Lotto.WinForms.csproj -c Release -r win-x64 --self-contained false -o publish/LottoWinForms
```
