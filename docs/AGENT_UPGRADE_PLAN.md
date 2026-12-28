# Multi-Agent & Skills Upgrade Plan (Grounded in `C:\ai_skills` Scan)

> **Status**: Implemented & Verified (`2026-12-28` — อัปเกรด `AGENTS.md`, `.agents/skills/*`, `harness/*`, `.gitignore` เรียบร้อยแล้ว, ยังไม่เริ่ม migrate)
> **Scan Scope**: `C:\ai_skills` (4 repositories), `AGENTS.md`, `.agents/skills/*` (8 skills), `harness/*` (8 Python modules)

---

## 1. Current State Audit & Gap Analysis (Verified from Repo)

### 1.1 Existing `.agents/skills/` (8 Skills)
ปัจจุบันทุกสกิลถูกออกแบบมาสำหรับ Web / Python / TypeScript เท่านั้น:
- `product-management`, `software-architecture`, `backend-development`, `frontend-development`, `code-review`, `qa-automation`, `systematic-debugging`, `anti-hallucination-guardian`
- **ช่องว่างสำคัญ (Gaps) สำหรับงาน WinForms Migration**:
  1. ไม่มีแนวทาง **C# / .NET** (`nullable`, `records`, `async/await`, `decimal`, `IDisposable`, `dotnet build`) — ปัจจุบันอ้างแต่ `tsc --noEmit`, `mypy --quick`, `ruff check`
  2. ไม่มีแนวทาง **WinForms Desktop UI** (High-DPI `PerMonitorV2`, MVP Passive View, `*.Designer.cs` hygiene, `DataGridView` double-buffering/virtualization, UI thread marshaling, Keyboard-first Enter flow, Thai typography)
  3. ไม่มีแนวทาง **SQLite Desktop Reliability** (`WAL`, `PRAGMA foreign_keys = ON`, `STRICT` tables, `BEGIN IMMEDIATE`, `VACUUM INTO` backup)
  4. ไม่มีแนวทาง **Legacy Excel/VBA Migration & Golden Parity Verification** (สูตร, `ROUNDDOWN`, leading-zero normalization, OOXML vs VBA safety)
  5. ไม่มีแนวทาง **Windows PowerShell 5.1 & UTF-8 Thai Encoding Safety** (กันปัญหา mojibake และ `$LASTEXITCODE`)

### 1.2 Existing `harness/` Gaps (Verified by Reading Source Files)
| File | Current Limitation (Exact Code) | Required Upgrade |
| :--- | :--- | :--- |
| [verifier.py](file:///c:/Ai_code/Lotto_agent/harness/verifier.py) | `verify_artifacts()` ตรวจเฉพาะ `.py`, `.json`, `.md` — ไม่มี `.cs`, `.csproj`, `.sln`, `.sql`, `.resx` หรือ `dotnet build` gate | เพิ่ม validator สำหรับ `.cs`/`.csproj`/`.sln`/`.sql`/`.resx` และ optional `dotnet build --no-restore -nologo -v quiet` |
| [verifier.py](file:///c:/Ai_code/Lotto_agent/harness/verifier.py#L18-L22) | `IGNORE_BOUNDARY_FILES` ละเว้นเฉพาะ `stack.json`, `.gitignore`, `.tmp` — ไม่ละเว้น `bin/`, `obj/`, `*.user` | เพิ่ม ignore patterns สำหรับ `.NET` build artifacts (`bin/`, `obj/`, `*.user`, `*.suo`) |
| [verifier.py](file:///c:/Ai_code/Lotto_agent/harness/verifier.py#L101-L107) | `check_blast_radius()` ยกเว้นเฉพาะ `.md` (limit 200 lines / 4 files) — จะบล็อก WinForms `*.Designer.cs` และ `*.resx` ที่ IDE/generator สร้างเกิน 200 บรรทัด | ยกเว้น `*.Designer.cs`, `*.resx`, และ `.sql` migrations ออกจาก cap 200 บรรทัด (แต่ยังคงอยู่ใน `allowed_files` boundary) |
| [prompt_builder.py](file:///c:/Ai_code/Lotto_agent/harness/prompt_builder.py#L16-L23) | `ROLE_SKILL_MAP` map ได้ **1 skill ต่อ 1 role** และมีแค่ 6 role เดิม | เปลี่ยนเป็น `ROLE_SKILLS_MAP: Dict[str, List[str]]` เพื่อ compose หลายสกิลแบบ JIT ตาม role (พร้อม token budget limit) |
| [state_machine.py](file:///c:/Ai_code/Lotto_agent/harness/state_machine.py#L51-L61) | `state_for_agent()` รองรับชื่อ role คงที่ 6 ชื่อ | รองรับ role ใหม่ (`migration_analyst_agent`, `dotnet_backend_agent`, `winforms_ui_agent`) และรักษา backward compatibility ของ alias `backend_agent`/`frontend_agent` |
| [cli.py](file:///c:/Ai_code/Lotto_agent/harness/cli.py) | ไม่มีบังคับ UTF-8 stdout สำหรับข้อความไทยบน Windows PowerShell 5.1 | เพิ่ม `sys.stdout.reconfigure(encoding="utf-8", errors="replace")` (หรือ `PYTHONUTF8=1` note) |

---

## 2. `C:\ai_skills` Scan Results & Selection Matrix

### 2.1 Repositories Scanned
| Repository Path | Total Skills | Disposition | Notes |
| :--- | :---: | :--- | :--- |
| `C:\ai_skills\antigravity-awesome-skills\skills` | **3,846** canonical *(12,418 incl. plugin bundles)* | **Primary Source** | แหล่งหลักที่คัดเลือกสกิลคุณภาพดีที่สุดและมี metadata ครบ |
| `C:\ai_skills\antigravity-skills\skills` | ~100+ | **Secondary / Overlap** | ส่วนใหญ่ซ้ำกับ `antigravity-awesome-skills` (เช่น `csharp-pro`, `dotnet-architect`, `legacy-modernizer`) — ใช้ฉบับใน `awesome-skills` ที่อัปเดตกว่า |
| `C:\ai_skills\forensic-ai-skills` | 30 | **Skip (Excluded)** | เป็นนิติวิทยาศาสตร์อาชญากรรม/ห้องแล็บ (DNA, toxicology, bloodstain) ไม่เกี่ยวข้องกับโปรเจกต์ |
| `C:\ai_skills\rea` | 8 | **Reference Only** | `reverse-engineer-anything` เน้นแกะ compiled binary/Electron/JS — ไม่จำเป็นสำหรับ `.xlsm` เพราะเราแกะ OOXML/MS-OVBA ด้วย Python ได้ตรงกว่าและสมบูรณ์แล้ว |

### 2.2 Detailed Skill Adoption / Tailoring Matrix
| Target Skill in `.agents/skills/` | Action | Exact Source(s) in `C:\ai_skills` | Keep / Tailor / Remove Rules |
| :--- | :--- | :--- | :--- |
| `csharp-winforms-dev/SKILL.md` | **Create (Tailor)** | `antigravity-awesome-skills/skills/csharp-pro/SKILL.md` | **Keep**: Modern C#, nullable reference types, records, pattern matching, `async/await`, SOLID, XML docs. **Add**: `decimal` money math, `IDisposable` discipline, `dotnet build` static verification. **Remove**: ASP.NET/Blazor/Microservices และคำสั่งเขียน unit test อัตโนมัติ (ขัด Iron Law #5) |
| `software-architecture/SKILL.md` | **Enhance (Merge)** | `antigravity-awesome-skills/skills/dotnet-architect/SKILL.md` *(+ existing)* | **Keep**: Clean Architecture, DI, Dapper, Result/error handling, immutable records. **Remove**: Kubernetes, Redis, MediatR, Azure/ASP.NET boilerplate เพื่อให้ยึดหลัก Start Simple สำหรับ desktop app |
| `sqlite-desktop-data/SKILL.md` | **Create (Adopt & Tailor)** | `antigravity-awesome-skills/skills/sqlite-development/SKILL.md` | **Keep**: `PRAGMA foreign_keys = ON`, `WAL`, `synchronous = FULL`, `busy_timeout`, `BEGIN IMMEDIATE`, `STRICT` tables, 12-step rebuild migration, `VACUUM INTO` backup. **Add**: Dapper parameterized SQL patterns & Windows local path rules (`%LOCALAPPDATA%`) |
| `excel-vba-migration/SKILL.md` | **Create (Tailor)** | `antigravity-awesome-skills/skills/legacy-modernizer/SKILL.md` | **Keep**: Inventory observable inputs/outputs/side effects, strangler/slice replacement, parity fixtures, rollback triggers. **Add**: Excel/OOXML/VBA forensic rules (`SUMIF`→`GROUP BY`, `ROUNDDOWN`→`decimal.Truncate`, leading zeros, no macro execution, formula-injection sanitization). **Adjust**: ใช้ CLI parity comparison แทนการบังคับเขียน unit test อัตโนมัติ |
| `windows-shell-safety/SKILL.md` | **Create (Adopt & Tailor)** | `antigravity-awesome-skills/skills/windows-agent-shell/SKILL.md` | **Keep**: PowerShell 5.1 quoting, `$LASTEXITCODE` checks, ห้าม `Get-Content \| Set-Content` กับไฟล์ UTF-8 (กัน mojibake ภาษาไทย!), `PYTHONUTF8=1`, forward-slash rules. **Remove**: ส่วน Claude Code auto-mode เฉพาะเครื่อง Mac/Linux |
| `code-review/SKILL.md` | **Enhance (Merge)** | `antigravity-awesome-skills/skills/clean-code-guard/SKILL.md` *(+ existing)* | **Keep**: Existing 5-element refutation gate & 5-axis checklist. **Add**: LLM failure modes จาก `clean-code-guard` (hallucinated NuGet packages, broad catch-all swallowing exceptions, copy-paste drift, Designer.cs pollution, UI-thread blocking) |
| `AGENTS.md` (Router Table) | **Restructure** | `antigravity-awesome-skills/skills/agent-instructions/SKILL.md` + `agent-orchestration-improve-agent/SKILL.md` | **Apply Pattern**: เพิ่มตาราง **Task-Keyed Router ("When you are... \| Rule \| Open")** ในส่วนต้น `< 32 KiB` ให้ Agent เปิดสกิลตรงจังหวะงานจริง ไม่ซ้ำซ้อนและไม่ลืมกฎ |
| `winforms-ui-ux/SKILL.md` | **Create New (Gap)** | *ไม่มีใน `C:\ai_skills`* (สร้างใหม่โดยอิงมาตรฐาน Microsoft WinForms .NET + `frontend-development` เดิม) | **Cover**: MVP Passive View, `*.Designer.cs` discipline (ห้ามใส่ business logic), `PerMonitorV2` High-DPI, `DataGridView` double-buffer/virtualization, `Task.Run` + `Invoke` thread safety, Keyboard-first `ProcessCmdKey`, `ErrorProvider`, UI State Matrix 7 สถานะ, Thai font & currency formatting |
| `qa-automation/SKILL.md` | **Enhance (Minor)** | *(existing)* | เพิ่มคำสั่ง static verification ของ .NET (`dotnet build --no-restore -nologo -v quiet`) และ opt-in test flag (`dotnet test --filter <TestName> --verbosity quiet --no-restore`) ภายใต้ Max-2-Attempts |

> **สำคัญ**: ทุกสกิลที่นำเข้ามาปรับแต่งจะผ่าน **Iron Law #5 Audit** เพื่อตัดคำสั่งที่บังคับเขียน/รัน unit test อัตโนมัติออก และคงไว้เฉพาะ **Zero-Test by Default** (เปิดใช้ Testing Mode เฉพาะเมื่อผู้ใช้สั่งชัดเจน)

---

## 3. Upgraded Multi-Agent Roster & `AGENTS.md` Router

### 3.1 7-Agent Roster (Backward-Compatible)
| Agent ID | Alias | Primary Responsibility | Composed Skills Loaded (JIT) |
| :--- | :--- | :--- | :--- |
| `pm_agent` | — | PRD, User Stories, Golden Parity Spec, Open Decisions | `product-management` |
| `architect_agent` | — | Clean Architecture, SQLite `STRICT` Schema, ADRs, STRIDE | `software-architecture`, `sqlite-desktop-data` |
| `migration_analyst_agent` | *(new)* | Forensic `.xlsm`/VBA extraction, formula mapping, parity fixture verification | `excel-vba-migration`, `anti-hallucination-guardian`, `windows-shell-safety` |
| `dotnet_backend_agent` | `backend_agent` | `Lotto.Domain`, `Lotto.Application`, `Lotto.Infrastructure` (SQLite, Dapper, ClosedXML, Printing) | `csharp-winforms-dev`, `sqlite-desktop-data`, `windows-shell-safety`, `systematic-debugging` |
| `winforms_ui_agent` | `frontend_agent` | `Lotto.WinForms` (MVP Views, Presenters, `ScottPlot`, Keyboard flow, High-DPI) | `winforms-ui-ux`, `csharp-winforms-dev`, `windows-shell-safety`, `systematic-debugging` |
| `reviewer_agent` | — | Cross-boundary review, 5-element refutation gate, LLM failure-mode audit | `code-review`, `anti-hallucination-guardian` |
| `qa_agent` | — | `dotnet build` gate, parity check CLI verification, `docs/QA_REPORT.md` | `qa-automation`, `excel-vba-migration`, `windows-shell-safety`, `anti-hallucination-guardian` |

### 3.2 Proposed Task-Keyed Router Table for `AGENTS.md`
| When you are… | The rule that applies (easy to miss) | Open |
| :--- | :--- | :--- |
| Inspecting `lotto_v3.xlsm` or porting Excel/VBA formulas | Never execute VBA; verify exact formula & `ROUNDDOWN` parity against golden fixtures | `.agents/skills/excel-vba-migration/SKILL.md` |
| Writing C# Domain/Application code | Use `decimal` for money, nullable enabled, no phantom NuGet packages, Zero-Test default | `.agents/skills/csharp-winforms-dev/SKILL.md` |
| Writing SQLite DDL, migrations, or Dapper queries | Enable `foreign_keys = ON`, `WAL`, `synchronous = FULL`, `BEGIN IMMEDIATE`, `STRICT`, `VACUUM INTO` backup | `.agents/skills/sqlite-desktop-data/SKILL.md` |
| Building or editing WinForms Views / `Designer.cs` / Charts | MVP Passive View only; no business logic in Forms; `PerMonitorV2` DPI; `ErrorProvider`; async off UI thread | `.agents/skills/winforms-ui-ux/SKILL.md` |
| Running PowerShell / Python commands on Windows | PS 5.1 has no `&&`/`\|\|`; check `$LASTEXITCODE`; never edit UTF-8 Thai files via `Get-Content \| Set-Content` | `.agents/skills/windows-shell-safety/SKILL.md` |
| Reviewing diffs across layers | Apply 5-element refutation gate + LLM failure modes (swallowed exceptions, fake fallbacks, Designer pollution) | `.agents/skills/code-review/SKILL.md` |
| Verifying a build or claiming completion | Run `dotnet build --no-restore -nologo -v quiet`; separate Passed / Failed / Did Not Run | `.agents/skills/qa-automation/SKILL.md` |

---

## 4. Exact Deterministic Harness Upgrades (`harness/`)

Planned atomic changes for Phase 0 (after user approval):

1. **`harness/verifier.py`**:
   - Expand `IGNORE_BOUNDARY_FILES` / path ignore check to exclude `bin/`, `obj/`, `*.user`, `*.suo`, `.vs/`.
   - Add `DESIGNER_EXEMPT_SUFFIXES = (".designer.cs", ".resx", ".sql")` alongside `".md"` in `check_blast_radius()`.
   - Extend `verify_artifacts()` to validate:
     - `.cs`: non-empty, valid UTF-8, balanced braces quick-check (fast pre-gate).
     - `.csproj` / `.sln` / `.resx`: well-formed XML (for `.csproj`/`.resx`) or valid header (for `.sln`).
     - `.sql`: non-empty, valid UTF-8, no obvious unparameterized format markers (`{0}` inside SQL).
     - Optional project gate: if a `.csproj`/`.sln` exists in verified artifacts or workspace root, run `dotnet build <target> --no-restore -nologo -v quiet` (timeout 120s) when `run_dotnet_build=True` or on `qa_agent` pop.
2. **`harness/prompt_builder.py`**:
   - Upgrade `ROLE_SKILL_MAP` → `ROLE_SKILLS_MAP: Dict[str, List[str]]` supporting the 7 agents (+ backward-compatible aliases `backend_agent`, `frontend_agent`).
   - Add compact skill-injection budget check (warn/truncate only non-critical references if prompt grows excessively) and update `is_design_role` / rule-2 wording to note `*.Designer.cs` exemption.
3. **`harness/state_machine.py`**:
   - Update `state_for_agent()` to map `migration_analyst_agent` → `SystemState.PLANNING` (or new `ANALYSIS`), `dotnet_backend_agent` → `SystemState.CODING`, `winforms_ui_agent` → `SystemState.CODING`.
   - Pass `exempt_extensions` / designer exemptions when invoking `check_blast_radius()`.
4. **`harness/cli.py`**:
   - Configure UTF-8 stdout/stderr (`reconfigure(encoding="utf-8", errors="replace")`) so Thai text renders cleanly in PowerShell 5.1 pipes.
5. **`.gitignore`**:
   - Ensure `.NET` artifacts (`bin/`, `obj/`, `*.user`, `*.db`, `*.db-wal`, `*.db-shm`, `*.bak`) are ignored.
