# LottoWinForms

Native Windows desktop application migrated from legacy `lotto_v3.xlsm` to **.NET 8.0-windows LTS (C# 12, WinForms)** with SQLite (`WAL` + `STRICT`) multi-period storage, exact Excel calculation parity, and zero VBA execution.

## Key Features

- **Exact Excel Parity**: Matches `lotto_v3.xlsm` formulas (`ROUNDDOWN` / `decimal.Truncate`, `toadAdjustment`, `NUM2`, `NUM2D`, `NUM3`, `NUM3D`, `NUM1-2`, `NUM1-3`, `PRIZE`) — verified **98/98 PASS (`diff = 0`)**.
- **No Legacy DRM / Macros**: Removed `Module7.chktrial` and `"1234"` sheet password completely. Read-only `.xlsm` import via `ClosedXML` without Excel COM or macro execution.
- **Multi-Period SQLite Storage**: Local database with `WAL`, `STRICT` tables, `foreign_keys = ON`, `synchronous = FULL`, and `BEGIN IMMEDIATE` transactions.
- **Custom Grid Delete (Menu 2.2)**: Per-row delete button, multi-select + `Delete` key, and right-click context menu (delete selected rows / delete entire slip) with orphan slip cleanup and audit logging.
- **Charts & Thai Typography**: `ScottPlot.WinForms` `Income's Analysis` chart with proper Thai font detection and high-contrast owner-drawn tabs.
- **Safe Backup & Restore**: One-click `VACUUM INTO` backup to a user-selected folder and validated restore with automatic `pre_restore` safety backup.

## Solution Structure

| Project | Target | Purpose |
| :--- | :--- | :--- |
| `src/Lotto.Domain` | `net8.0` | Pure domain models, decimal money math, expansion & risk-cut engine |
| `src/Lotto.Application` | `net8.0` | Use-case services, DTOs, and interfaces (`ILottoRepository`, `IBackupService`) |
| `src/Lotto.Infrastructure` | `net8.0` | SQLite/Dapper repository, `VACUUM INTO` backup/restore, `ClosedXML` import/export |
| `src/Lotto.WinForms` | `net8.0-windows` | Passive MVP Views, `PerMonitorV2` High-DPI UI, `ScottPlot.WinForms` charts |
| `tools/parity_check` | `net8.0` | Standalone CLI oracle comparing engine output against `lotto_v3.xlsm` |

## Prerequisites

- **Windows 10 / 11 (x64)**
- **.NET 8.0 SDK** (for building from source)

## Build & Run

```powershell
# Restore & build (Release, warnings as errors)
dotnet restore LottoWinForms.sln
dotnet build LottoWinForms.sln -c Release --no-restore "-p:TreatWarningsAsErrors=true" -nologo -v quiet

# Run the WinForms app
dotnet run --project src/Lotto.WinForms/Lotto.WinForms.csproj -c Release --no-build

# Run Excel parity audit (requires lotto_v3.xlsm in repo root)
dotnet run --project tools/parity_check/parity_check.csproj --no-build -c Release -- lotto_v3.xlsm
```

## Publish Single-File `.exe`

To build a standalone single-file Windows x64 executable (includes .NET 8 runtime):

```powershell
dotnet publish src/Lotto.WinForms/Lotto.WinForms.csproj `
  -c Release `
  -r win-x64 `
  --self-contained true `
  -p:PublishSingleFile=true `
  -p:IncludeNativeLibrariesForSelfExtract=true `
  -p:EnableCompressionInSingleFile=true `
  -p:DebugType=none `
  -o publish/single-file
```

## GitHub Actions CI & Automatic Release

Workflow: [`.github/workflows/release.yml`](.github/workflows/release.yml)

- **Push to `main` / Pull Request**: Builds `LottoWinForms.sln` in `Release` (`TreatWarningsAsErrors=true`) and runs `tools/parity_check` if `lotto_v3.xlsm` is present.
- **Push a version tag (`v*`)**: Builds, publishes the self-contained single-file `LottoWinForms-win-x64.exe` + SHA-256 checksum, uploads artifacts, and automatically creates a **GitHub Release** with the `.exe` attached.
- **Manual trigger (`workflow_dispatch`)**: Run from the **Actions** tab anytime to produce a downloadable `.exe` artifact.

```powershell
# Example: trigger an automatic GitHub Release
git tag v1.0.0
git push origin v1.0.0
```

## Default Database Location

- Database: `%LOCALAPPDATA%\LottoWinForms\lotto.db`
- Default backups folder: `%LOCALAPPDATA%\LottoWinForms\backups\`

Keeping the database in `%LOCALAPPDATA%` avoids `Program Files` write-permission issues, accidental overwrites on app update, and OneDrive/cloud-sync WAL corruption.

## Documentation

- User Manual (Thai): [MANUAL.md](MANUAL.md)
- Specification: [docs/SPEC_LOTTO_WINFORMS.md](docs/SPEC_LOTTO_WINFORMS.md)
- Architecture: [docs/ARCHITECTURE_WINFORMS.md](docs/ARCHITECTURE_WINFORMS.md)
- Implementation Plan: [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md)
- QA & Parity Report: [docs/QA_REPORT.md](docs/QA_REPORT.md)
