# Software Architecture Specification: `LottoAndroid`

> **Status**: Approved — Decisions Q1–Q5 Locked (`2026-12-30`: `1.a, 2.a, 3.a, 4.a, 5.a`)
> **Locked Project Root**: `android/` (Gradle root `cwd = android/`, path ไปยัง `lotto_v3.xlsm` คือ `../lotto_v3.xlsm`)
> **Grounded In**: [SPEC_LOTTO_ANDROID.md](file:///c:/Ai_code/Lotto_agent/android/docs/SPEC_LOTTO_ANDROID.md) & WinForms `src/`
> **Guiding Principle**: Start Simple — Clean Architecture Gradle Multi-Module แบบ Offline-First ที่แยก Domain 100% และแลกเปลี่ยน `lotto.db` กับ `LottoWinForms` ได้โดยตรง

---

## 1. High-Level Architecture

### 1.1 Pattern: Clean Architecture + MVVM/MVI (`StateFlow` + One-Shot `Channel`)
```mermaid
flowchart TD
    UI["app (Jetpack Compose Material 3)\nScreens, ViewModels, Navigation, Charts, Hilt DI"]
    DATA["core:data (Android Library)\nBundled SQLite, SAF Backup/Restore, OOXML I/O, PDF"]
    DOM["core:domain (Pure Kotlin JVM)\nBigDecimal Engines, Models, Validators, Repo Interfaces"]
    CLI["tools:parity-check (Pure Kotlin JVM CLI)\n98/98 Golden Fixture Oracle vs lotto_v3.xlsm"]
    DB[("lotto.db (SQLite STRICT + WAL)\nuser_version = 1 (WinForms compatible)")]
    SAF["Android SAF / FileProvider\n.db Backup, .xlsm Import, .xlsx/.pdf Share"]

    UI --> DATA
    UI --> DOM
    DATA --> DOM
    CLI --> DOM
    DATA --> DB
    DATA --> SAF
```

### 1.2 Gradle Multi-Module Structure (Locked Project Root: `android/`)
> คำสั่ง Gradle ทั้งหมดรันจาก working directory `android/` (เช่น `Push-Location android; .\gradlew.bat assembleDebug --no-daemon; Pop-Location`) และอ้างอิงไฟล์ Golden Fixture ที่ `../lotto_v3.xlsm`
```text
android/
├── docs/                                # Specification, Architecture, Plans, QA Report
├── gradle/
│   └── libs.versions.toml               # Single source of truth for dependency versions
├── build.gradle.kts
├── settings.gradle.kts
├── gradlew / gradlew.bat
├── core/
│   ├── domain/                          # Pure Kotlin JVM (Zero android.* deps)
│   │   └── src/main/kotlin/com/lotto/domain/
│   │       ├── model/                   # MoneyScale, DrawPeriod, BetSlip, BetLine, DrawResults, etc.
│   │       ├── enums/                   # BetType, PeriodStatus, EntryMode, RiskFormula
│   │       ├── value/                   # LotteryNumber (zero-padded validated String)
│   │       ├── service/
│   │       │   ├── NumberExpansionService.kt
│   │       │   ├── PayoutCalculator.kt
│   │       │   ├── RiskCutEngine.kt
│   │       │   ├── PrizeSettlementEngine.kt
│   │       │   ├── CustomerLedgerEngine.kt
│   │       │   └── ConfirmationTokenService.kt  # SecureRandom 1000..9999
│   │       ├── validator/InputValidator.kt
│   │       └── repository/Contracts.kt  # LottoRepository, BackupService, LegacyXlsmImporter, ReportExporter
│   └── data/                            # Android Library
│       └── src/main/kotlin/com/lotto/data/
│           ├── db/
│           │   ├── SqliteConnectionFactory.kt   # Bundled SQLite + WAL/FK/FULL/busy_timeout
│           │   ├── SchemaMigrator.kt            # Exact 9 STRICT tables + 4 indexes (v1)
│           │   └── LottoRepositoryImpl.kt       # Parameterized SQL + BEGIN IMMEDIATE + 500-ID chunks
│           ├── backup/
│           │   └── SafBackupService.kt          # VACUUM INTO + integrity_check + auto pre_restore
│           ├── excel/
│           │   ├── ExcelSafety.kt               # Formula-injection prefix escaping
│           │   ├── LegacyXlsmImporter.kt        # ZipInputStream + XmlPullParser (no VBA, XXE off)
│           │   └── OoxmlXlsxExporter.kt         # Lightweight OOXML .xlsx writer
│           └── pdf/
│               └── PdfReportGenerator.kt        # Android PdfDocument Thai-safe tables
├── app/                                 # Android Application (minSdk 26, targetSdk 36)
│   ├── src/main/AndroidManifest.xml     # allowBackup="false", FileProvider
│   ├── src/main/res/xml/                # file_paths.xml, data_extraction_rules.xml
│   └── src/main/kotlin/com/lotto/app/
│       ├── LottoApplication.kt          # @HiltAndroidApp
│       ├── MainActivity.kt              # Edge-to-edge + Navigation host
│       ├── di/AppModule.kt              # Hilt bindings
│       ├── ui/theme/                    # Material 3 Colors, Thai Typography, Shapes
│       ├── ui/navigation/               # Type-safe @Serializable routes + adaptive shell
│       ├── ui/components/               # FastEntryKeypad, ConfirmClearDialog, StatusStates
│       └── ui/feature/
│           ├── fastentry/               # FastEntryScreen + ViewModel + UiState
│           ├── betlist/                 # BetListScreen (swipe + multi-select + delete slip)
│           ├── ratelimit/               # RateLimitScreen
│           ├── salessummary/            # SalesSummaryScreen
│           ├── riskcut/                 # Reusable RiskCutScreen (6 types) + IncomeChart
│           ├── prize/                   # PrizeSummaryScreen (12 slots + MaxCase + 4 modes)
│           ├── ledger/                  # CustomerLedgerScreen + detail sheet
│           └── more/                    # Period sheet, Import/Backup/Restore, Privacy toggle
└── tools/
    └── parity-check/                    # Pure Kotlin JVM CLI (98/98 parity audit vs lotto_v3.xlsm)
```

---

## 2. Key Architecture Decision Records (ADRs)

### ADR-001: Native Kotlin + Jetpack Compose vs `.NET MAUI`
- **Decision**: Recommended **Native Kotlin + Jetpack Compose + Material 3** (pending Q1 confirmation).
- **Rationale**: เครื่องนักศึกษามี OpenJDK `21.0.11` LTS และ Android SDK (`android-34/36/36.1`, `build-tools 34–37`, `adb`, `emulator`) พร้อมใช้งานแล้ว ขณะที่ `.NET MAUI` ยังไม่ได้ติดตั้ง workload และไฟล์ `Lotto.WinForms` ไม่สามารถนำ UI มารันบน Android ได้โดยตรง นอกจากนี้ Compose ให้ประสบการณ์สัมผัสและประสิทธิภาพ `LazyColumn`/IME ที่เหนือกว่า
- **Consequence**: ต้อง port `:core:domain` จาก C# เป็น Kotlin 1 ครั้ง แต่ป้องกัน drift ด้วย `:tools:parity-check` ที่ต้องผ่าน 98/98 (`diff = 0`) เหมือน C#

### ADR-002: Bundled SQLite vs Room ORM (WinForms `lotto.db` Binary Parity)
- **Decision**: Recommended **Bundled SQLite** (`androidx.sqlite:sqlite-bundled` หรือ `io.requery:sqlite-android` — ตรวจเวอร์ชันล่าสุดตอน Phase 2) แทน Room default system SQLite (pending Q3 confirmation).
- **Rationale**:
  1. SQLite ที่ติดมากับ Android OEM รุ่นเก่า (`minSdk 26`) ไม่รองรับ `STRICT` tables (3.37+) หรือ `VACUUM INTO` (3.27+)
  2. Room มักบังคับ schema metadata/migration hashes และ type affinities ที่อาจขัดกับไฟล์ `lotto.db` จาก `LottoWinForms`
  3. ใช้ SQL ชุดเดียวกับ `SchemaMigrator.cs` ทำให้ไฟล์ `.db` จาก Windows และ Android เปิดแทนกันได้แบบ 100% binary round-trip

### ADR-003: Exact `BigDecimal` Rounding Parity
- **Decision**: ใช้ `java.math.BigDecimal` (สร้างจาก `String` หรือ `Long` เท่านั้น) พร้อม `RoundingMode.DOWN` สำหรับ `decimal.Truncate` และ `RoundingMode.HALF_UP` (scale 4) สำหรับ `perPerm`
- **Consequence**: หลีกเลี่ยง `Double`/`Float` ในการคำนวณเงินทั้งหมด ยืนยันผลลัพธ์ด้วย `:tools:parity-check`

### ADR-004: Zero-POI OOXML `.xlsm` / `.xlsx` Strategy
- **Decision**: ใช้ JDK `ZipInputStream` + `XmlPullParser` (Android) / StAX (JVM) แทน Apache POI
- **Rationale**: Apache POI มีขนาด APK ใหญ่ (`>15 MB`), เสี่ยงชน method/XML deps บน Android และช้ากว่าในการอ่านไฟล์ `.xlsm` ขนาดเล็ก เราต้องการเฉพาะอ่านค่า cell ดิบ (ไม่รัน VBA) และเขียน `.xlsx` ตารางสรุปอย่างง่าย

### ADR-005: Charting (`Income's Analysis`)
- **Decision**: ใช้ Compose-native library (`Vico`) หรือ Compose `Canvas` + Android `TextMeasurer`/Thai `Typeface`
- **Rationale**: ควบคุมการ render ฟอนต์ภาษาไทยบนแกน X/Y และ Legend ได้โดยตรง ป้องกันปัญหา tofu boxes (`□`) แบบที่เคยเจอบน Desktop

### ADR-006: SAF Backup/Restore & `FileProvider`
- **Decision**: ใช้ Storage Access Framework (`CreateDocument` / `OpenDocument`) และ `FileProvider` เท่านั้น พร้อม `android:allowBackup="false"`
- **Rationale**: สอดคล้อง Android Scoped Storage (API 29–36), ไม่ต้องขอสิทธิ์อันตราย และป้องกันการรั่วไหลของข้อมูลโพยขึ้น cloud backup อัตโนมัติ

---

## 3. STRIDE Threat Model (Offline Android Financial App)

| Threat | Example Attack / Failure | Mitigation |
| :--- | :--- | :--- |
| **Spoofing** | ผู้ไม่หวังดีเปิดเครื่องที่ปลดล็อกอยู่แล้วเข้าถึงโพย | Option เปิด/ปิด Biometric/PIN app lock (roadmap v1.1) + `FLAG_SECURE` ซ่อนหน้าจอจาก Recents |
| **Tampering** | นำเข้าไฟล์ `.db` ที่เสียหายหรือถูกตัดตอนขณะ restore | เปิดอ่าน read-only ตรวจ `PRAGMA integrity_check == "ok"` + ตรวจตาราง `draw_periods` + สำรอง `pre_restore` อัตโนมัติก่อนสลับไฟล์ |
| **Repudiation** | ลบโพยหรือเปลี่ยนผลรางวัลแล้วไม่มีหลักฐาน | บันทึก `DELETE_SELECTED_LINES`, `DELETE_SLIP`, `CLEAR_BETS`, `RESTORE_BACKUP` ลงตาราง `audit_logs` ใน transaction เดียวกัน |
| **Information Disclosure** | Android Auto Backup ดูด `lotto.db` ขึ้น cloud หรือข้อมูลหลุดใน `Logcat` | ตั้ง `android:allowBackup="false"` + `data_extraction_rules.xml`, ห้าม log ชื่อลูกค้า/ยอดเงิน, แชร์ไฟล์ผ่าน `FileProvider` แบบ temp read grant เท่านั้น |
| **Denial of Service** | ไฟล์ `.xlsm` แบบ ZIP bomb หรือการกดปุ่มบันทึกซ้ำรัว ๆ | จำกัดขนาด/จำนวน entry เมื่อแตก ZIP, ปิด XXE, disable ปุ่มระหว่าง async operation (Busy state) |
| **Elevation / Injection** | SQL injection ผ่านชื่อลูกค้า, Excel formula injection (`=CMD\|...`), หรือ VBA macro execution | Parameterized SQL 100%, chunk `IN` ≤ 500 IDs, prefix `'` หน้าข้อความที่ขึ้นต้นด้วย `=`, `+`, `-`, `@`, `\t`, `\r`, ข้าม `xl/vbaProject.bin` ทั้งหมด |

---

## 4. Planned GitHub Actions Android Release CI (`.github/workflows/android-release.yml`)

จะสร้างจริงใน **Phase 6** (แยก tag namespace จาก WinForms `v*` เป็น `android-v*`):
- **Triggers**:
  - `push` / `pull_request` ที่แตะ `android/**`
  - `push` tags `android-v*` (สร้าง GitHub Release + แนบ `.apk` และ `.sha256` อัตโนมัติ)
  - `workflow_dispatch`
- **Environment**: `ubuntu-latest` + `actions/setup-java@v4` (Temurin JDK 21) + `gradle/actions/setup-gradle@v4`
- **Steps**:
  1. `chmod +x android/gradlew`
  2. `./gradlew lintDebug assembleDebug --no-daemon`
  3. `./gradlew :tools:parity-check:run --args="../lotto_v3.xlsm" --no-daemon` (ถ้ามีไฟล์)
  4. On `refs/tags/android-v*`: Decode keystore จาก `secrets.ANDROID_KEYSTORE_BASE64` → `./gradlew assembleRelease --no-daemon` → คำนวณ `sha256sum` → ลบ keystore ใน `if: always()` → upload artifact & `softprops/action-gh-release@v2`
