# Multi-Agent & Skills Upgrade Plan (Android Migration — Grounded in `C:\ai_skills\antigravity-awesome-skills`)

> **Status**: Implemented & Verified (`2026-12-30` — อัปเกรด `.agents/skills/*`, `AGENTS.md`, `harness/*`, `.gitignore` เรียบร้อยแล้ว, ยังไม่เริ่มเขียนโค้ด Android)
> **Scan Scope**: `C:\ai_skills\antigravity-awesome-skills\skills_index.json` (**4,028** skills), `AGENTS.md`, `.agents/skills/*` (13 skills เดิม), `harness/*`

---

## 1. Scan Results from `C:\ai_skills\antigravity-awesome-skills`

- **Catalog Index**: `C:\ai_skills\antigravity-awesome-skills\skills_index.json` — รวม **4,028** skills
- **Keyword Matches** (`android`, `kotlin`, `compose`, `jetpack`, `maui`, `flutter`, `mobile`, `room`, `gradle`, `sqlite`, `apk`, `material`, `chart`, `excel`, `xlsx`, `github-actions`): **166** skills
- **ID-Matched Android/Kotlin/Mobile/CI Skills**: **40** skills

### Selected Source Skills Inspected & Adopted
| Source Path (`C:\ai_skills\antigravity-awesome-skills\skills\...`) | License | Used For |
| :--- | :--- | :--- |
| `android-dev/SKILL.md` + `references/native-android.md` | CC-BY-4.0 | Clean Architecture, Gradle modules, stack selection, ViewModel `StateFlow` |
| `android-jetpack-compose-expert/SKILL.md` | MIT | Compose StateFlow/Screen-Content split, type-safe navigation, `collectAsStateWithLifecycle()` |
| `super-code/kotlin/SKILL.md` | CC-BY-4.0 | Idiomatic Kotlin, null safety (no `!!`), stdlib collection transforms |
| `kotlin-coroutines-expert/SKILL.md` | MIT | Structured concurrency, `Dispatchers.IO`/`Default`, rethrow `CancellationException`, `StateFlow`/`SharedFlow` |
| `mobile-design/SKILL.md` + `platform-android.md` | MIT | Material Design 3, `48.dp` touch targets, `sp`/`dp`, thumb zone, `LazyColumn` performance |
| `mobile-security-coder/SKILL.md` | MIT | `allowBackup="false"`, zero sensitive logs, `FileProvider`, safe storage |
| `sqlite-development/SKILL.md` *(+ existing `sqlite-desktop-data`)* | — | Bundled SQLite for `STRICT` + `VACUUM INTO`, `WAL`, `BEGIN IMMEDIATE`, `foreign_keys = ON` |
| `android_ui_verification/SKILL.md` | MIT | Optional ADB emulator verification (`uiautomator dump`, `screencap`, `logcat`) |
| `github-actions-advanced/SKILL.md` | — | Hardened Android Release CI (JDK 21, Gradle cache, keystore secrets cleanup) |

*(ข้ามสกิลที่ไม่เกี่ยวข้องกับขอบเขต เช่น Flutter/React Native/Expo, APK reverse engineering/red-team, และ Makepad)*

---

## 2. Gap Analysis (Before Upgrade)

1. **Skills (`.agents/skills/`)**: มีเฉพาะสกิล .NET/WinForms/Web — ไม่มีแนวทาง Kotlin `BigDecimal`, Jetpack Compose Material 3, Android Bundled SQLite/SAF, หรือ Gradle/ADB/Android CI
2. **Harness (`harness/`)**:
   - `verifier.py`: ไม่ ignore `.gradle/`, `build/`, `.kotlin/`, `.cxx/`, `*.apk`, `*.aab`, `*.dex`, `*.iml`; ไม่ exempt `.xml`/`.toml` จาก blast-radius cap; ไม่มีตัวตรวจ `.kt`/`.kts`/`.xml`/`.toml`/`.properties` และไม่มี `verify_gradle_build()`
   - `prompt_builder.py`: `ROLE_SKILLS_MAP` ไม่มี `android_core_agent` / `android_ui_agent`
   - `state_machine.py`: `state_for_agent()` ไม่รู้จัก `android_core_agent` / `android_ui_agent`
3. **`.gitignore`**: ยังไม่มี rule กัน Android build outputs และ signing keystores (`*.keystore`, `*.jks`, `android/local.properties`, `*.apk`, `*.aab`)

---

## 3. Detailed Skill Adoption & Tailoring Matrix

| Target Skill in `.agents/skills/` | Action | Keep / Tailor / Remove Rules (Iron Law #5 Audit) |
| :--- | :--- | :--- |
| `kotlin-android-dev/SKILL.md` | **Create** | **Keep**: Clean Architecture (`:core:domain`, `:core:data`, `:app`), Hilt, Kotlin null safety, Coroutines/Flow. **Add**: `BigDecimal(String)` + `RoundingMode.DOWN`/`HALF_UP` parity mapping vs C# `decimal`, `MoneyScale.FACTOR = 10_000L`, `libs.versions.toml` grounding. **Remove**: คำสั่งเขียน/รัน unit test อัตโนมัติ (Zero-Test Default) |
| `android-compose-ui/SKILL.md` | **Create** | **Keep**: Material 3, `48.dp` targets, `sp`/`dp`, `collectAsStateWithLifecycle()`, `LazyColumn` stable `key`. **Add**: 5-hub BottomNav + tablet Rail, Custom Fast-Entry Keypad, Thai typography + `tnum` tabular numerals, 7 mandatory UI states, Thai-safe charting |
| `android-sqlite-saf/SKILL.md` | **Create** | **Keep**: `WAL`, `foreign_keys = ON`, `synchronous = FULL`, `BEGIN IMMEDIATE`, `STRICT`, `VACUUM INTO`. **Add**: Bundled SQLite requirement, WinForms `lotto.db` v1 9-table schema parity, SAF `CreateDocument`/`OpenDocument` Backup/Restore protocol, `allowBackup="false"`, zero-POI OOXML ZIP bomb/XXE/formula-injection guards |
| `android-qa-ci/SKILL.md` | **Create** | **Keep**: Gradle static gates, optional ADB verification, GitHub Actions JDK 21/Gradle cache/keystore secret hygiene. **Add**: 98/98 `:tools:parity-check:run` gate, `android-v*` tag separation from desktop `v*`, honest Passed/Failed/Did Not Run reporting, Zero-Test opt-in (`testDebugUnitTest --tests`) |
| `code-review/SKILL.md` | **Enhance** | เพิ่ม Section **7. Android / Kotlin / Jetpack Compose Failure-Mode Checks** (คง Section 1–6 เดิมครบถ้วน) |
| `qa-automation/SKILL.md` | **Enhance** | เพิ่มคำสั่ง Gradle ใน Opt-in Testing Mode และ Lightweight Static Verification (คงเนื้อหาเดิมครบถ้วน) |

---

## 4. Upgraded 9-Agent Roster (Backward-Compatible)

| Agent ID | Role | Composed Skills (`ROLE_SKILLS_MAP`) |
| :--- | :--- | :--- |
| `pm_agent` | Requirements, PRD, Open Decisions | `product-management` |
| `architect_agent` | Clean Architecture, Schema, ADRs, STRIDE | `software-architecture`, `sqlite-desktop-data` |
| `migration_analyst_agent` | Legacy `.xlsm`/VBA forensic parity | `excel-vba-migration`, `anti-hallucination-guardian`, `windows-shell-safety` |
| `dotnet_backend_agent` *(alias `backend_agent`)* | WinForms `.NET 8` Domain/App/Infra | `csharp-winforms-dev`, `sqlite-desktop-data`, `windows-shell-safety` |
| `winforms_ui_agent` *(alias `frontend_agent`)* | WinForms Desktop MVP Views/Charts | `winforms-ui-ux`, `csharp-winforms-dev`, `windows-shell-safety` |
| **`android_core_agent`** *(new)* | Android `:core:domain`, `:core:data`, `BigDecimal`, SQLite/SAF, OOXML | `kotlin-android-dev`, `android-sqlite-saf`, `windows-shell-safety` |
| **`android_ui_agent`** *(new)* | Android `:app` Compose Material 3, ViewModels, Charts, Keypad | `android-compose-ui`, `kotlin-android-dev`, `windows-shell-safety` |
| `reviewer_agent` | Cross-boundary audit + WinForms/Android failure modes | `code-review`, `anti-hallucination-guardian` |
| `qa_agent` | Build gates, parity CLI, QA report | `qa-automation`, `android-qa-ci`, `excel-vba-migration`, `windows-shell-safety` |

---

## 5. Harness & Repo Upgrades Applied

- [harness/verifier.py](file:///c:/Ai_code/Lotto_agent/harness/verifier.py):
  - Added Android dirs/suffixes to `IGNORE_BOUNDARY_DIRS` / `IGNORE_BOUNDARY_SUFFIXES` (`.gradle`, `build`, `.kotlin`, `.cxx`, `.apk`, `.aab`, `.dex`, `.iml`) and `.xml`/`.toml` to `DEFAULT_BLAST_EXEMPT_SUFFIXES`.
  - Added static artifact checks for `.kt`, `.kts` (shared brace/UTF-8 check), `.xml`, `.toml` (`tomllib`), and `.properties`.
  - Added `verify_gradle_build()` helper using `gradlew.bat` / `gradlew`.
- [harness/prompt_builder.py](file:///c:/Ai_code/Lotto_agent/harness/prompt_builder.py): Added `android_core_agent` and `android_ui_agent` to `ROLE_SKILLS_MAP`, `STRUCTURED_OUTPUT_INSTRUCTIONS`, and blast-radius exemption text.
- [harness/state_machine.py](file:///c:/Ai_code/Lotto_agent/harness/state_machine.py): Mapped `android_core_agent` and `android_ui_agent` → `SystemState.CODING`.
- [.gitignore](file:///c:/Ai_code/Lotto_agent/.gitignore): Added Android/Gradle/keystore exclusions.
- [AGENTS.md](file:///c:/Ai_code/Lotto_agent/AGENTS.md): Added 4 Android Task-Keyed Router rows, Pending Android Migration section, and expanded Team Directory to 9 agents.
