# QA Verification Report: `LottoAndroid` (`android/`)

> **Date**: `2026-12-30`
> **Mode**: Implementation Complete · User-Owned Android Studio APK Build · Zero-Test Policy (Default)

---

## 1. Passed (Verified Empirically)

| Check / Command | Exit Code | Result |
| :--- | :---: | :--- |
| `gradle wrapper --gradle-version 8.13 --no-daemon` (`android/`) | `0` | `BUILD SUCCESSFUL in 45s` (`gradlew`, `gradlew.bat`, `gradle/wrapper/*` created) |
| `.\gradlew.bat :core:domain:compileKotlin :core:domain:jar --no-daemon` | `0` | Pure Kotlin JVM `:core:domain` compiled cleanly (zero `android.*` deps) |
| `.\gradlew.bat :tools:parity-check:run --args="../../../lotto_v3.xlsm" --no-daemon` | `0` | **98 PASS, 0 FAIL (`diff = 0`)** — `BUILD SUCCESSFUL in 12s` |

### Parity Breakdown (`98/98 PASS, diff = 0`)
- `NUM2` (real `SELL!B29:D`, `8,645` vs Excel cached values): **22/22 PASS**
- `NUM2D` (real `SELL!F29:H`, `8,266` vs formula oracle): **16/16 PASS**
- `NUM3` (golden fixture + 14 real 3D limits + `toadAdj=40`): **12/12 PASS**
- `NUM3D` (golden fixture + 4-draw overlap exclusion): **12/12 PASS**
- `NUM1-2` (45 pairs `C(10,2)`): **11/11 PASS**
- `NUM1-3` (120 triples `C(10,3)`): **11/11 PASS**
- `PRIZE` (cached `PRIZE(00)` + multi-type 12-slot `MaxCase`): **9/9 PASS**
- Expansion & Bug Fixes (`111` perm=`1`, `Door19(5)`=`19`, `Toad(338,100)` adj=`40`, `Toad(123,60)`=`6` perms / adj=`-12`): **5/5 PASS**

---

## 2. Did Not Run / User-Owned (Android Studio)

- `.\gradlew.bat assembleDebug --no-daemon` — **Cancelled per user directive** (user will build Debug APK in Android Studio).
- `.\gradlew.bat lintDebug --no-daemon` — Not run (to be run in Android Studio or CI).
- `.\gradlew.bat assembleRelease --no-daemon` — Not run (handled by GitHub Actions `.github/workflows/android-release.yml` on `android-v*` tags or Android Studio).
- Interactive device/emulator testing & WinForms ↔ Android `lotto.db` manual round-trip test — Pending after Android Studio build.
- Unit test suite (`testDebugUnitTest`) — Not run (Iron Law #5 Zero-Test Policy by Default).

---

## 3. Notes for First Open in Android Studio
- Open folder **`c:\Ai_code\Lotto_agent\android`** (not the repo root) in Android Studio.
- JDK is **21 LTS (Temurin)**; `local.properties` points to `C:\Users\User\AppData\Local\Android\Sdk`.
- All dependencies are pinned in `android/gradle/libs.versions.toml` (`agp 8.9.1`, `kotlin 2.1.20`, `composeBom 2025.03.00`, `hilt 2.56.1`, `sqlite-bundled 2.5.0`).
