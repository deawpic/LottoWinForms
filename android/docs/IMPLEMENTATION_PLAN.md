# Master Implementation Plan: `LottoWinForms` → `LottoAndroid` Migration

> **Status**: Phase 0 Completed & Q1–Q5 Approved (`2026-12-30`: `1.a, 2.a, 3.a, 4.a, 5.a`) — Proceeding with Phase 1–6 implementation under `android/`.
> **Locked Project Root**: `android/` (Gradle root, modules, wrapper และไฟล์โค้ด Android ทั้งหมดอยู่ภายใต้ `android/`)
> **Related Docs**:
> - [SPEC_LOTTO_ANDROID.md](file:///c:/Ai_code/Lotto_agent/android/docs/SPEC_LOTTO_ANDROID.md)
> - [ARCHITECTURE_ANDROID.md](file:///c:/Ai_code/Lotto_agent/android/docs/ARCHITECTURE_ANDROID.md)
> - [AGENT_UPGRADE_PLAN.md](file:///c:/Ai_code/Lotto_agent/android/docs/AGENT_UPGRADE_PLAN.md)

---

## 0. Environment Prerequisites (Verified 2026-12-30)

| Tool / SDK | Status | Verified Output / Notes |
| :--- | :--- | :--- |
| Windows OS / PowerShell 5.1 | ✅ Ready | Workspace `c:\Ai_code\Lotto_agent` |
| Python | ✅ Ready | `Python 3.13.5` (harness + XML inspection) |
| **OpenJDK 21 LTS (Temurin)** | ✅ Ready | `openjdk version "21.0.11" 2026-04-21 LTS` |
| **Android SDK (`ANDROID_HOME`)** | ✅ Ready | `C:\Users\User\AppData\Local\Android\Sdk` (`platforms`: `android-34`, `android-36`, `android-36.1`; `build-tools`: `34.0.0`, `35.0.0`, `36.1.0`, `37.0.0`; `platform-tools/adb.exe`, `emulator`, `cmdline-tools`, `system-images`, `licenses`) |
| `.NET 8 SDK` (WinForms reference) | ✅ Ready | `8.0.428` (`dotnet workload list` empty — no MAUI workload installed) |
| `gradle` on PATH | ⚠️ Not Installed | Will bundle Gradle Wrapper (`android/gradlew.bat`) in Phase 1 |
| `flutter` | ⚠️ Not Installed | Not required for Native Kotlin + Compose |

> **Governance Reminder**: ปฏิบัติตาม **Iron Law #5 (Strict Zero-Test Policy by Default)** — ทุก Phase ใช้ static build gates (`compileDebugKotlin`, `assembleDebug`, `lintDebug`) และ CLI Golden Parity (`:tools:parity-check:run`) โดย **ไม่เขียน/ไม่รัน unit tests** เว้นแต่ผู้ใช้สั่งชัดเจน

---

## 1. Phase-by-Phase Roadmap

### Phase 0: Agent/Skill/Harness Upgrade & Android Docs
- **Owner**: `architect_agent`
- **Tasks**:
  - [x] 0.1 สแกน `C:\ai_skills\antigravity-awesome-skills\skills_index.json` (4,028 skills; 166 matches; 40 ID-matched Android/Kotlin/Mobile/CI skills)
  - [x] 0.2 สร้าง 4 สกิลใหม่ใน `.agents/skills/`: `kotlin-android-dev`, `android-compose-ui`, `android-sqlite-saf`, `android-qa-ci`
  - [x] 0.3 อัปเดตสกิลเดิม `code-review` (Section 7 Android failure modes) และ `qa-automation` (Gradle commands)
  - [x] 0.4 อัปเกรด `AGENTS.md` (9 agents + Task-Keyed Router), `harness/verifier.py`, `harness/prompt_builder.py`, `harness/state_machine.py`, และ `.gitignore`
  - [x] 0.5 เขียนเอกสาร `android/docs/{SPEC_LOTTO_ANDROID, ARCHITECTURE_ANDROID, AGENT_UPGRADE_PLAN, IMPLEMENTATION_PLAN}.md`
- **Verification Gate**: `python -m py_compile harness/verifier.py harness/prompt_builder.py harness/state_machine.py` exit `0` + ทุก skill path ใน `ROLE_SKILLS_MAP` และ `android/docs/*.md` มีอยู่จริง

### Phase 1: Gradle Scaffolding & Pure Kotlin Domain (`:core:domain` + `:tools:parity-check`)
- **Owner**: `android_core_agent` (reviewed by `reviewer_agent`)
- **Tasks**:
  - [ ] 1.1 สร้าง Gradle project root ที่ `android/` (`android/settings.gradle.kts`, `android/build.gradle.kts`, `android/gradle/libs.versions.toml` และ Gradle Wrapper `android/gradlew` / `android/gradlew.bat`)
  - [ ] 1.2 Port Models/Enums/ValueObjects (`MoneyScale`, `DrawPeriod`, `PayoutRate`, `NumberLimit`, `Customer`, `BetSlip`, `BetLine`, `RiskCutConfig`, `DrawResults`, `AuditLogEntry`, `LotteryNumber`)
  - [ ] 1.3 Port `NumberExpansionService` (2D, 3D/โต๊ด + residual `toadAdjustment`, ก3/ก6, วิ่ง, 19 ประตู, แก้บั๊ก `111`)
  - [ ] 1.4 Port `PayoutCalculator`, `RiskCutEngine` (สูตร 1–3 ทั้ง 6 ประเภท + `NUM3D` 4-draw + `NUM1-2` 45 คู่ + `NUM1-3` 120 ชุด), `PrizeSettlementEngine` (12 slots + `MaxCase` + 4-mode matrix), `CustomerLedgerEngine`
  - [ ] 1.5 สร้าง `:tools:parity-check` CLI เทียบ `../lotto_v3.xlsm` เต็มชุด (98 checks)
- **Verification Gate**: `.\gradlew.bat :tools:parity-check:run --args="../lotto_v3.xlsm" --no-daemon` → **98/98 PASS (`diff = 0`)**

### Phase 2: Bundled SQLite Persistence, SAF Backup/Restore & OOXML I/O (`:core:data`)
- **Owner**: `android_core_agent`
- **Tasks**:
  - [ ] 2.1 ตั้งค่า Bundled SQLite (`androidx.sqlite:sqlite-bundled` หรือ `io.requery:sqlite-android` — ยืนยันเวอร์ชันจริงก่อนเพิ่ม)
  - [ ] 2.2 สร้าง `SqliteConnectionFactory` (`foreign_keys=ON`, `WAL`, `synchronous=FULL`, `busy_timeout=5000`, `BEGIN IMMEDIATE`) และ `SchemaMigrator` (9 `STRICT` tables + 4 indexes `user_version = 1` ตรงกับ WinForms)
  - [ ] 2.3 สร้าง `LottoRepositoryImpl` (Parameterized SQL, chunk `IN` ≤ 500 IDs, `DeleteBetLines` + orphan slip cleanup + audit log)
  - [ ] 2.4 สร้าง `SafBackupService` (`VACUUM INTO`, `PRAGMA integrity_check == "ok"`, auto `pre_restore`, atomic swap)
  - [ ] 2.5 สร้าง `LegacyXlsmImporter` (`ZipInputStream` + `XmlPullParser`, ZIP bomb limit, XXE off, ไม่รัน VBA)
  - [ ] 2.6 สร้าง `OoxmlXlsxExporter` (formula-injection escaping) และ `PdfReportGenerator` (`PdfDocument` + Thai font)
- **Verification Gate**: `.\gradlew.bat :core:data:compileDebugKotlin --no-daemon` exit `0` + ตรวจ schema compatibility เทียบ `lotto.db` จาก WinForms

### Phase 3: Use-Cases, Validators & Hilt DI
- **Owner**: `android_core_agent`
- **Tasks**:
  - [ ] 3.1 Port `InputValidator` (reject partial parse, negative/zero amounts, invalid digit length, invalid rank)
  - [ ] 3.2 Port `ConfirmationTokenService` (`SecureRandom` 4 หลัก `1000..9999`)
  - [ ] 3.3 สร้าง Application use-cases / repository facades และ Hilt `AppModule` bindings
- **Verification Gate**: `.\gradlew.bat :app:compileDebugKotlin --no-daemon` exit `0`

### Phase 4: Material 3 Shell, Entry, BetList & Summary (`:app` Part 1)
- **Owner**: `android_ui_agent`
- **Tasks**:
  - [ ] 4.1 สร้าง Material 3 `Theme` (ฟอนต์ไทย `Noto Sans Thai` + `tnum` tabular numerals, high-contrast color tokens)
  - [ ] 4.2 สร้าง `MainActivity`, Type-Safe Navigation Compose, Adaptive BottomNav (5 hubs) / Tablet Rail, `PeriodManagerSheet`, `ConfirmClearDialog`, `MoreHubScreen` (Import/Backup/Restore + `FLAG_SECURE` toggle)
  - [ ] 4.3 สร้าง `RateLimitScreen` (อัตราจ่าย 7 ชนิด + เลขอั้น 2/3 ตัว)
  - [ ] 4.4 สร้าง `FastEntryScreen` + Custom Numeric Keypad (`บน/ล่าง/โต๊ด/กลับ/19 ประตู/วิ่ง`) + Last Slip Undo bar
  - [ ] 4.5 สร้าง `BetListScreen` (เมนู 2.2: `LazyColumn` stable `key`, filter chips, Swipe-to-Delete, Multi-select Contextual TopBar, Long-Press Delete Slip)
  - [ ] 4.6 สร้าง `SalesSummaryScreen` (KPI 6 ประเภท + `toadAdjustment` + ยอดรายเลข)
- **Verification Gate**: `.\gradlew.bat assembleDebug --no-daemon` exit `0`

### Phase 5: RiskCut Charts, Prize Settlement & Customer Ledger (`:app` Part 2)
- **Owner**: `android_ui_agent`
- **Tasks**:
  - [ ] 5.1 สร้าง Reusable `RiskCutScreen` ใช้ร่วมกันทั้ง 6 ประเภท (`2บน`, `2ล่าง`, `3บน`, `3ล่าง`, `วิ่ง2`, `วิ่ง3`) พร้อมแท็บสีชัดเจน
  - [ ] 5.2 สร้างกราฟ `Income's Analysis` (F1/F2/F3 และ 6 เส้น `NUM3D`) รองรับภาษาไทย 100% + interactive touch readout
  - [ ] 5.3 สร้างแท็บรายงานตัดส่ง + Export `.xlsx` / PDF / ShareSheet
  - [ ] 5.4 สร้าง `PrizeSummaryScreen` (12 ช่องรางวัล, `Max Case`, ตารางเปรียบเทียบ 4 โหมด, Export/Share)
  - [ ] 5.5 สร้าง `CustomerLedgerScreen` (KPI ยอดซื้อ/รางวัล/หนี้สุทธิ, ค้นหา, รายการโพยรายบุคคล, PDF/PrintManager/ShareSheet)
- **Verification Gate**: `.\gradlew.bat assembleDebug lintDebug --no-daemon` exit `0`

### Phase 6: Final Parity Audit, Cross-DB Check, Release CI & Documentation
- **Owner**: `qa_agent` + `reviewer_agent`
- **Tasks**:
  - [ ] 6.1 รัน Full Parity Audit (`:tools:parity-check:run --args="../lotto_v3.xlsm"`) → **98/98 PASS (`diff = 0`)**
  - [ ] 6.2 ทดสอบ `lotto.db` Round-Trip จริง: WinForms backup → Android restore → แก้ไข/สำรอง → WinForms restore
  - [ ] 6.3 ตรวจ Security & Lint: `allowBackup="false"`, zero `Double` money, zero `!!` hazards, formula-injection escaping, `.\gradlew.bat lintDebug assembleRelease --no-daemon`
  - [ ] 6.4 สร้าง `.github/workflows/android-release.yml` (JDK 21 + Gradle cache + signed APK + SHA-256 + Release บน `android-v*` tags)
  - [ ] 6.5 สร้าง `android/docs/QA_REPORT.md` และ `android/MANUAL_ANDROID.md` (ภาษาไทย)
- **Verification Gate**: Release build exit `0` + 98/98 parity + `android/docs/QA_REPORT.md` แยก Passed / Failed / Did Not Run ชัดเจน

---

## 2. Summary Matrix (Harness-Ready)

| Phase | Owner Agent | Main Target Paths | Verification Gate |
| :---: | :--- | :--- | :--- |
| **0** | `architect_agent` | `.agents/skills/*`, `AGENTS.md`, `harness/*`, `android/docs/*` | `py_compile` + skill/doc path verification ✅ |
| **1** | `android_core_agent` | `android/core/domain/*`, `android/tools/parity-check/*` | `:tools:parity-check:run` → **98/98 PASS** |
| **2** | `android_core_agent` | `android/core/data/*` | `:core:data:compileDebugKotlin` + DB parity check |
| **3** | `android_core_agent` | `android/core/domain/validator/*`, `android/app/.../di/*` | `:app:compileDebugKotlin` |
| **4** | `android_ui_agent` | `android/app/.../ui/{theme,navigation,fastentry,betlist,ratelimit,salessummary}/*` | `assembleDebug` |
| **5** | `android_ui_agent` | `android/app/.../ui/{riskcut,prize,ledger}/*` | `assembleDebug lintDebug` |
| **6** | `qa_agent` | `.github/workflows/android-release.yml`, `android/docs/QA_REPORT.md`, `android/MANUAL_ANDROID.md` | `assembleRelease` + 98/98 parity + Round-Trip DB |
