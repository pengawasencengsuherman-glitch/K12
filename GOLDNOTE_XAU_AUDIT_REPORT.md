# Laporan Audit Kode & Keamanan Menyeluruh — GoldNote XAU

| Atribut Audit | Nilai |
| --- | --- |
| **Nama Aplikasi** | GoldNote XAU |
| **Versi** | `versionName = "4.7"` / `versionCode = 17` |
| **Package / Namespace** | `com.example` (di-prompt disebut repo: `percobaan-9`; sumber impor aktual: `pengawasencengsuherman-glitch/Percobaan-8`) |
| **Application ID** | `com.aistudio.zuhrixau.vkmqtz` |
| **SDK / Toolchain** | `minSdk = 24`, `compileSdk = 37`, `targetSdk = 37`, Java 11, AGP `9.1.1`, Gradle `9.3.1`, Kotlin `2.4.21`, KSP `2.3.14` |
| **Cakupan File Sumber** | **115 file Kotlin (`.kt`)** (`main`, `debug`, `release`) + file konfigurasi Gradle, Manifest, XML keamanan, dan `firestore.rules` |
| **Catatan Cakupan** | Pembacaan penuh dilakukan pada mayoritas file. Dua file sangat panjang dibaca sebagian pada ekor file: `AcademicQuantEngines.kt` (baris 1–1131 dari 1266) dan `BacktestEngine.kt` (baris 1–920 dari 1459; bagian konstanta `BACKTEST_VERIFIED_ENGINES` dan konfigurasi inti terverifikasi penuh). |
| **Mode Audit** | Read-only (tidak ada perubahan source code aplikasi selama audit) |

---

## Ringkasan Eksekutif

1. **Arsitektur Kuantitatif Berlapis & Matang**: Proyek mengimplementasikan **11 live signal engines** (lintas 7 `StrategyFamily`), **7 engine V2 orthogonal**, **3 engine V3 akademik**, subset **H1 Core-4**, filter bayangan **Hakim Shadow Filter**, konfluensi berbobot (`DualEngineConfluence`) dengan pembobotan adaptif (`AdaptiveWeightTracker`), serta anti-overfit gate (`QuantDiagnostics`).
2. **Ketiadaan `app/google-services.json` (CRITICAL — C-1)**: File `app/google-services.json` **TIDAK DITEMUKAN** di repositori. Peringatan disembunyikan oleh `MissingGoogleServicesStrategy.WARN` di `app/build.gradle.kts`, sehingga Firebase Auth, Cloud Firestore Sync, App Check, dan Gemini AI Logic akan nonaktif pada runtime sampai file proyek Firebase asli ditambahkan.
3. **Potensi OOM/DoS pada Impor CSV (HIGH — H-1)**: `CalculatorScreen.kt:95` membaca seluruh isi file CSV ke memori menggunakan `.bufferedReader()?.use { it.readText() }` tanpa batas ukuran byte, dan `CsvOhlcImporter.kt` juga tidak membatasi ukuran/jumlah baris (berbeda dari `ControlScreen.kt:124` yang menerapkan batas `5 MB` via `readBoundedUtf8`).
4. **Drift Validasi antara `firestore.rules`, `CloudSyncModels.kt`, dan `SettingsStore.kt` (HIGH — H-2)**: Terdapat beberapa ketidaksesuaian rentang numerik (mis. `commissionRtPerLot` `0..200` vs `0..500`, `baseRiskPct` `0.05..10.0` vs `0.05..5.0` vs `0.1..5.0`), status `'CANCELLED'` di rules yang tidak ada pada enum `SignalStatus`, serta tidak adanya validasi urutan logis harga (`sl < entry < tp1 <= tp2` untuk BUY / sebaliknya untuk SELL) di sisi server.
5. **Data Race pada `sRawHistory` (HIGH — H-3)**: `ZuhriRepository.kt:392` (`slowSyncJob`) membaca `sRawHistory.size` di luar `recomputeMutex`, sementara mutasi list dilakukan di bawah mutex pada struktur `MutableList` yang tidak thread-safe.
6. **Rute Mati / Fitur Tidak Terjangkau (HIGH — H-4)**: `NavTab.CALC` (`CalculatorScreen`, berisi Backtest Lab, impor CSV OHLC, kalkulator lot, Monte Carlo, Forensic Diagnostics, dan Hypothesis Registry) tidak tercantum dalam `NAV_ITEMS` dan tidak pernah dituju dari elemen UI mana pun (`MainActivity.kt:185-188, 540`).
7. **Postur Rahasia Bersih dari Private Key Hardcoded**: Tidak ditemukan private API key hardcoded (`AIza...`, `sk-...`, `ghp_...`). Hanya terdapat `recaptcha_site_key` publik di `app/src/main/res/values/firebase_applet_config.xml:4` (`6Ldl****MOq`, redacted).
8. **Tiga Live Engine Belum Masuk Backtest Historis M15**: `BacktestEngine.kt:183-187` secara eksplisit memisahkan 8 `BACKTEST_VERIFIED_ENGINES` dan menandai `ZF-Core`, `MACRO-X`, serta `RELVAL-G` sebagai `UNBACKTESTED_ENGINES` (karena keterbatasan seri makro historis).
9. **Backup JSON Belum Mencakup Seluruh State Persisten**: `BackupSerializer` tidak menyertakan `soloEngineStatsJson`, `hypothesisRegistryJson`, PnL/DD harian-mingguan-bulanan, `serviceEnabled`, `muteM15V1Alerts`, `signal_journal_notes_v1` (`SharedPreferences`), maupun seluruh database kedua `aurum_lab.db`.
10. **Ketergantungan & Celah Kualitas Menengah**: `okhttp = "4.10.0"` (`gradle/libs.versions.toml:33`) sudah cukup usang (rilis 2022), `BootRestartReceiver.kt:36` memakai `CoroutineScope(Dispatchers.IO)` tak terkelola, serta `firestore.rules` memungkinkan backdating `timestamp` (`ts <= request.time`) dan delete `/users/{userId}` meninggalkan subkoleksi yatim (*orphan*).

---

## Bagian A: Signal Engine

### A.1 Daftar File & Kelas yang Terlibat Menghasilkan Sinyal

| Lapisan | File / Path | Kelas / Objek Utama | Peran |
| --- | --- | --- | --- |
| **Core — Primary & Confluence** | `app/src/main/java/com/example/core/ZfCoreEngine.kt` | `ZfCoreEngine` | Engine primer berbasis playbook A/B/C/D, regime 2×2, stress index, cooldown, drawdown lock |
| **Core — Primary & Confluence** | `app/src/main/java/com/example/core/DualEngineConfluence.kt` | `DualEngineConfluence` | Agregasi sinyal 11 live engines lintas 7 `StrategyFamily` dengan *diminishing returns* & penalti konflik |
| **Core — Primary & Confluence** | `app/src/main/java/com/example/core/AdaptiveWeightTracker.kt` | `AdaptiveWeightTracker` | Pembobotan adaptif Bayesian/shrinkage tiap engine berdasarkan hasil historis |
| **Core — Primary & Confluence** | `app/src/main/java/com/example/core/HakimShadowFilter.kt` | `HakimShadowFilter` | Filter bayangan (*shadow-only* default) 1 suara per `StrategyFamily` + cost-to-SL gate |
| **Core — Primary & Confluence** | `app/src/main/java/com/example/core/XauCommittee.kt` | `XauCommittee` | Koordinasi/komite sinyal XAU |
| **Core — 10 Live Companion Engines** | `app/src/main/java/com/example/core/ApexQuantEngine.kt` | `ApexQuantEngine` (`APEX-Q V1`) | Trend momentum multi-pillar (Supertrend, HMA, LinReg R², Donchian, CLV) |
| **Core — 10 Live Companion Engines** | `app/src/main/java/com/example/core/StratStructEngine.kt` | `StratStructEngine` (`STRAT-X V1`) | Struktur pasar (Fractal BOS, Ichimoku, MACD, Stoch, H1 structure) |
| **Core — 10 Live Companion Engines** | `app/src/main/java/com/example/core/PulseVolEngine.kt` | `PulseVolEngine` (`PULSE-V V1`) | Kompresi & ekspansi volatilitas (TTM Squeeze, FVG, ROC, body impulse, ATR ratio) |
| **Core — 10 Live Companion Engines** | `app/src/main/java/com/example/core/MacroIntermarketEngine.kt` | `MacroIntermarketEngine` (`MACRO-X`) | Konfirmasi lintas pasar (DXY, US10Y, Silver SI=F, SMT XAU-DXY) tanpa OHLCV XAU |
| **Core — 10 Live Companion Engines** | `app/src/main/java/com/example/core/SpectraQuantEngine.kt` | `SpectraQuantEngine` (`SPECTRA-Z V1`) | Osilator spektral & ekuilibrium (Aroon, CCI, Ehlers Fisher, Prev-Day 50%, M5 EMA) |
| **Core — 10 Live Companion Engines** | `app/src/main/java/com/example/core/VortexMicroEngine.kt` | `VortexMicroEngine` (`VORTEX-M V1`) | Mikrostruktur (Lo-MacKinlay VR, PSAR, MFI, Order Block, Volume Profile POC) |
| **Core — 10 Live Companion Engines** | `app/src/main/java/com/example/core/ChronoFixEngine.kt` | `ChronoFixEngine` (`CHRONO-F V1`) | Waktu sesi & LBMA Fix (Asian sweep, LBMA Fix flow, ORB proxy, session drift) |
| **Core — 10 Live Companion Engines** | `app/src/main/java/com/example/core/RelValSpreadEngine.kt` | `RelValSpreadEngine` (`RELVAL-G`) | Relative value spread (GSR XAG-XAU, DXY beta alpha, US10Y elasticity, spot-futures basis) |
| **Core — 10 Live Companion Engines** | `app/src/main/java/com/example/core/EntropyKalmanEngine.kt` | `EntropyKalmanEngine` (`ENTROPY-K V1`) | Kalman 2-state, Page-Hinkley CUSUM, Permutation Entropy, Hurst R/S, Garman-Klass |
| **Core — 10 Live Companion Engines** | `app/src/main/java/com/example/core/EmaAdxRsiEngine.kt` | `EmaAdxRsiEngine` (`EMAX-17 V1`) | Crossover EMA(17/65) terfilter ADX(14), RSI(14), dan DI |
| **Core — V2, V3 & H1 Core-4** | `app/src/main/java/com/example/core/OrthogonalQuantEngines.kt` | 7 engine V2 orthogonal | `STRAT-X V2`, `APEX-Q V2`, `ENTROPY-K V2`, `PULSE-V V2`, `SPECTRA-Z V2`, `CHRONO-F V2`, `VORTEX-M V2` |
| **Core — V2, V3 & H1 Core-4** | `app/src/main/java/com/example/core/AcademicQuantEngines.kt` | 3 engine V3 akademik + DSR | `EWMAC-C V1`, `VOLTGT-T V1`, `SESSDRIFT-L V1` + Deflated Sharpe Ratio |
| **Core — V2, V3 & H1 Core-4** | `app/src/main/java/com/example/core/H1CoreEngine.kt` | `H1CoreEngine` | Eksekusi H1 Core-4 (`VOLTGT-T V1`, `APEX-Q V2`, `STRAT-X V2`, `PULSE-V V2`) |
| **Core — Pendukung, Guard & Evaluasi** | `app/src/main/java/com/example/core/Indicators.kt` | Utilitas indikator teknikal | Perhitungan ATR, ADX, EMA, RSI, dll. |
| **Core — Pendukung, Guard & Evaluasi** | `app/src/main/java/com/example/core/MarketGuards.kt` | Guard pasar & `buildPullbackZone` | Validasi spread, likuiditas, zona pullback, proteksi whipsaw |
| **Core — Pendukung, Guard & Evaluasi** | `app/src/main/java/com/example/core/MarketSessionClock.kt` | `MarketSessionClock` | Jam sesi London/NY/Asia, weekend & rollover detection |
| **Core — Pendukung, Guard & Evaluasi** | `app/src/main/java/com/example/core/BasisCalibrator.kt` | `BasisCalibrator` | Kalibrasi basis spot vs futures XAU |
| **Core — Pendukung, Guard & Evaluasi** | `app/src/main/java/com/example/core/SignalAutoResolver.kt` | `SignalAutoResolver` | Resolusi otomatis TP/SL/Time-Stop/Expiry sinyal aktif |
| **Core — Pendukung, Guard & Evaluasi** | `app/src/main/java/com/example/core/QuickLotCalculator.kt` | `QuickLotCalculator` | Kalkulator lot anti-Martingale (`0.25%–0.50%`) |
| **Core — Pendukung, Guard & Evaluasi** | `app/src/main/java/com/example/core/BacktestEngine.kt` | `BacktestEngine` | Backtest historis M15 + daftar `BACKTEST_VERIFIED_ENGINES` / `UNBACKTESTED_ENGINES` |
| **Core — Pendukung, Guard & Evaluasi** | `app/src/main/java/com/example/core/QuantDiagnostics.kt` | `evaluateAntiOverfitGate` | Stress test 2× cost, top-N removal, block bootstrap |
| **Core — Pendukung, Guard & Evaluasi** | `app/src/main/java/com/example/core/EngineAccounting.kt` | `EngineAccounting` | Pembukuan metrik per engine |
| **Core — Pendukung, Guard & Evaluasi** | `app/src/main/java/com/example/core/LiveEngineRecap.kt`, `SignalRecapCalculator.kt`, `SignalFilterHelper.kt`, `SignalCopyFormatter.kt`, `Models.kt`, `BlueprintReference.kt` | Model & rekap sinyal | Enum status/regime, rekap kinerja, pemformat teks salin sinyal |
| **Data — Feed & Pipeline** | `app/src/main/java/com/example/data/FreeMarketClient.kt` | `FreeMarketClient` | Pengambilan quote XAU, OHLCV, makro (HTTPS-only, cap respons `4 MB`) |
| **Data — Feed & Pipeline** | `app/src/main/java/com/example/data/ZuhriIndicatorPipeline.kt` | `ZuhriIndicatorPipeline` | Pemrosesan pipeline indikator dari OHLCV |
| **Data — Feed & Pipeline** | `app/src/main/java/com/example/data/ZuhriRepository.kt` | `ZuhriRepository` | Orkestrator utama polling, recompute, persistence, emit sinyal, cooldown |
| **Data — Feed & Pipeline** | `app/src/main/java/com/example/data/ZuhriRepositoryHelpers.kt` | Helper repositori | Utilitas bantu state & kalkulasi repositori |
| **Data — Feed & Pipeline** | `app/src/main/java/com/example/data/ZuhriSignalCoordinator.kt` | `ZuhriSignalCoordinator` | Koordinasi penerbitan & penguncian sinyal |
| **Data — Feed & Pipeline** | `app/src/main/java/com/example/data/ZuhriShadowCoordinator.kt` | `ZuhriShadowCoordinator` | Koordinasi shadow trades (cap `3` active shadows) |
| **Service** | `app/src/main/java/com/example/service/ZuhriSignalService.kt` | `ZuhriSignalService` | Foreground service 24/5 pemantau & pemicu scan latar belakang |
| **Service** | `app/src/main/java/com/example/service/SignalNotifier.kt` | `SignalNotifier` | Notifikasi status, sinyal M15, dan dual confluence |
| **Service** | `app/src/main/java/com/example/service/VoiceAlertSpeaker.kt` | `VoiceAlertSpeaker` | TTS on-device (`id-ID`, fallback `en-US`) |
| **UI / ViewModel** | `app/src/main/java/com/example/ui/ZuhriViewModel.kt` | `ZuhriViewModel` | Jembatan state flow ke UI Compose dan aksi backtest/import |
| **Submodul Aurum (Paralel)** | `app/src/main/java/com/example/aurum/domain/QuantEngines.kt` | `PositionRiskCalculator`, `MonteCarloSimulator`, `KillSwitchEvaluator` | Kalkulator risiko, simulasi Monte Carlo, dan evaluator kill-switch paralel |

---

### A.2 Algoritma Indikator, Parameter, Timeframe, Threshold & Aturan Konfluensi

#### 1. Engine Primer: `ZfCoreEngine.kt` (`ZF-Core`)
- **Konstanta Guard Global**:
  - `MAX_SPREAD_ATR_RATIO = 0.18`, `MAX_SPREAD_MEDIAN_RATIO = 2.50`
  - `MAX_STALE_TICK_SEC = 12.0`, `MAX_NTP_DRIFT_MS = 250L`, `MAX_HTTP_CLOCK_DRIFT_MS = 1200L`
  - `MIN_NET_RR = 1.35`, `MAX_CORR_EXPOSURE_PCT = 1.50`
  - `MIN_WARMUP_SESSIONS = 60`, `ACTIVE_MEMORY_TARGET = 120`
  - `STRESS_DECAY_ALPHA = 0.85`, `HYSTERESIS_BARS_REQUIRED = 3`
  - Anti-chasing: `1.45 * ATR`, SMT divergence penalty: `0.50×`, swap buffer: `0.05` (`0.15` Rabu, `0.0` jika swap-free)
- **Playbook & TTL**:
  - Playbook **A**: `ttl = 90m`, `timeStop = 8` bar
  - Playbook **B**: `ttl = 60m`, `timeStop = 8` bar
  - Playbook **C**: `ttl = 10m`, `timeStop = 6` bar
  - Playbook **D**: `ttl = 120m`, `timeStop = 8` bar
- **Regime Matrix 2×2**:

| Regime | Kondisi ADX & ER | Risk Multiplier | Playbook Diizinkan |
| --- | --- | --- | --- |
| `TRENDING` | `ADX >= 25 && ER >= 0.35` | `1.0` | A, B, D |
| `RANGING` | `ADX < 20 && ER <= 0.25` | `1.0` | B, C |
| `CHOPPY` | `ADX >= 25 && ER <= 0.25` | `0.25` | B |
| `EARLY_EXPANSION` | `ADX < 25 && ER >= 0.35` | `0.50` | D |
| `TRANSITION` | lainnya | `0.0` | Tidak ada |

- **Stress Index**:
  - `S_raw = clamp(vRatio, 0.25, 4.0) * |zDrift|`; winsorize pada `4.5 * max(P50, 0.35)`; `S_norm = tanh(S_raw / max(P90, 0.25))`
  - `NORMAL` (`< P50`, cap `1.00%`), `MODERATE` (`P50–P80`, `0.50%`), `DEFENSIVE` (`P80–P95`, `0.25%`), `FRACTURE` (`>= P95`, `0.00%` + auto-cooldown `15m`).
- **Monte Carlo Defaults (`ZfCoreEngine`)**: `1000` iterasi, `100` trades, `seed = 2026L`, release gate `PF2x > 1.20 && MaxDD_P95 <= 15.0 && RoR10 < 2.0`.
- **Resonance Mismatch**: `liveTrades >= 20 && z <= -2.0`.

#### 2. Ringkasan 10 Live Companion Engines

| Engine (File) | Window / Min Bar | Syarat Entry Utama | Bobot Pilar | Alive Guard | SL / TP1 / TP2 |
| --- | --- | --- | --- | --- | --- |
| **`APEX-Q V1`** (`ApexQuantEngine.kt`) | `120` M15 / min `25` | `MIN_AGREEING=3`, `CONV>=68`, `MIN_NET_RR=1.15`, skor `±0.25`, `opposing==0` | Supertrend(ATR-10, `2.8`) M15+H1 (`0.28`, H1≥15); HMA(16) (`0.20`, `|norm|>0.08`); LinReg(20) (`0.22`, `R²>=0.30 && |norm|>0.03`); Donchian(20) (`0.15`, `>=68%/<=32%`); CLV 5b (`0.15`, `±0.18`) | `rawAtr10>0.25 && rawAtr10/entry>=0.0004` | SL `max(atr10*1.6, clamp(|entry-stM15|, 1.0*atr10, 2.2*atr10))`; TP1 `1.80×SL`, TP2 `3.00×SL` |
| **`STRAT-X V1`** (`StratStructEngine.kt`) | `100` M15 / `40` H1 / min `35` M15 | `MIN_AGREEING=3`, `CONV>=68`, `MIN_NET_RR=1.15`, skor `±0.28`, `opposing==0` | Fractal BOS (L=2, R=2, 38b, `0.28`); Ichimoku `9/26` Kumo shift `-26` (`0.22`); MACD(12,26,9) deadband `max(atr14*0.025, 0.08)` (`0.20`); Stoch(14,3,3) zone `20..80` (`0.14`); H1 Midpoint 20b (`0.16`) | `rawAtr14>0.25 && rawAtr14/entry>=0.0004` | SL `max(atr14*1.6, 2.2)`; TP1 `1.75×`, TP2 `2.8×` |
| **`PULSE-V V1`** (`PulseVolEngine.kt`) | `60` M15 / `32` H1 / min `30` M15 | `MIN_AGREEING=3`, `CONV>=62`, `MIN_NET_RR=1.15`, skor `±0.24`, `opposing==0` | TTM Squeeze BB(20,`2.0`) vs KC(20,`1.5`) (`0.24`, deadband `max(atr20*0.12, 0.15)`); FVG 3b unmitigated 14b (`0.24`, `minGap=max(atr14*0.12, 0.20)`); ROC(10) `±0.65 ATR` (`0.18`); Body impulse 3b `±0.30` (`0.18`); H1 ATR(7)/ATR(21) `>=1.00` (`0.16`, deadband `max(longAtr*0.15, 0.30)`) | `rawAtr14>0.25 && rawAtr14/entry>=0.00035` | SL `max(atr14*1.45, 2.0)`; TP1 `1.70×`, TP2 `2.60×` |
| **`MACRO-X`** (`MacroIntermarketEngine.kt`) | Tanpa OHLCV XAU | `MIN_AGREEING=2`, `CONV>=55`, skor `±0.22`, `opposite==0`, stale `>20m` atau `<-5m` | DXY inverse 6b `±0.04%` + day `±0.10%` (`0.34`); US10Y `±0.45%` (`0.24`); Silver SI=F `±0.25%` (`0.22`); SMT XAU vs DXY (`0.20`); Liquidity guard (`0.00`, `spreadRatio<=0.18`, jika unhealthy conviction ×`0.75`) | Guard spread/stale makro | **TIDAK DITEMUKAN** (engine konfirmasi arah saja) |
| **`SPECTRA-Z V1`** (`SpectraQuantEngine.kt`) | `80` M15 / `32` H1 / `48` M5 / min `28` M15 | `MIN_AGREEING=3`, `CONV>=64`, `MIN_NET_RR=1.15`, skor `±0.24`, `opposing==0` | Aroon Osc(25) `|osc|>=36 && dom>=68` (`0.22`); CCI(20) `55..230` / `-230..-55` (`0.20`); Ehlers Fisher(10) turn `>-1.2`/`<1.2` (`0.22`); Prev-day 50% & Asian acceptance (`0.18`); M5 EMA(8/21) fresh `-5m..20m`, fallback 2b M15 (`0.18`) | `rawAtr14>0.25 && rawAtr14/entry>=0.00035` | SL `max(atr14*1.50, 2.0)`; TP1 `1.75×`, TP2 `2.85×` |
| **`VORTEX-M V1`** (`VortexMicroEngine.kt`) | `48` M15 / min `32` | `MIN_AGREEING=3`, `CONV>=62`, `MIN_NET_RR=1.15`, skor `±0.24`, `opposing==0` | Lo-MacKinlay VR(q=4) `>=1.12`/`<=0.88` (`0.20`); PSAR(`0.02`, step `0.02`, max `0.20`) (`0.22`); MFI(14) `54..80`/`20..46` + climax `<20`/`>80` ±`1.5` (`0.20`); Order Block `>=1.15×ATR` (`0.20`); Volume Profile 12-bin POC 36b (`0.18`) | `rawAtr14>0.25 && rawAtr14/entry>=0.00035` | SL: jarak SAR jika searah & `1.1..2.5×ATR`, else `max(atr14*1.55, 2.0)`; TP1 `1.80×`, TP2 `2.90×` |
| **`CHRONO-F V1`** (`ChronoFixEngine.kt`) | `48` M15 / min `24` | `MIN_AGREEING=3`, `CONV>=62`, `MIN_NET_RR=1.15`, skor `±0.26`, `opposing==0`, wajib `isPrimeWindow` | Asian Sweep & Reclaim `±0.12×ATR` / break `±0.30×ATR` (`0.28`); LBMA Fix Flow 4b `0.35 ATR` (Fix) / `0.65` (else), cap `2.4` (`0.24`); ORB proxy `[-12..-4)` buf `0.15×ATR`, body `>=0.22×ATR` (`0.26`); Session Drift vs Asian Mid `0.45..2.8 ATR` (`0.22`); Liquidity Guard (`0.00`) | `rawAtr14>0.25 && rawAtr14/entry>=0.00035` | SL `max(atr14*1.45, 2.2)`; TP1 `1.75×`, TP2 `2.6×` |
| **`RELVAL-G`** (`RelValSpreadEngine.kt`) | Closed M15 | `MIN_AGREEING=3`, `CONV>=60`, `MIN_NET_RR=1.15`, skor `±0.28`, `onlineInputs>=2 && !isMacroStale(20m)`, zero conflict | GSR `XAG%-XAU%` (`0.29`, `±0.35%` & diff `±0.15%` atau `±0.55%`); Beta DXY alpha `DXY_BETA=-1.25` (`0.31`, `±0.22%`, bucket 15m, stale `>45m`); US10Y Elasticity (`0.24`, `y>=0.35 && xau>=0.12` / `y<=-0.35 && xau<=-0.12`); Basis Spot-Futures `|basisPct|<=4.5%` (`0.16`, strong `>=-0.15%`, heavy contango `<=-1.80%`); Dispersion guard (`0.00`) | Guard stale makro | SL `max(atr14*1.60, 2.5)`; TP1 `1.75×`, TP2 `2.65×` |
| **`ENTROPY-K V1`** (`EntropyKalmanEngine.kt`) | `160` closed M15 / min `52` | `CONV>=55`, `MIN_NET_RR=1.20`, `ENTROPY_BLOCK=0.88`, `ENTROPY_ORDERED=0.72` | Kalman 2-state `[log-level, vel]` (RV `20`, `qLevel=0.08*rMeas`, `qVel=0.015*rMeas`); Page-Hinkley CUSUM (`delta=0.20*baseStd`, `threshold=2.40*baseStd`, lb `48`, eval `24`); Permutation Entropy (`m=3`, window `24`); Hurst R/S (`48` bg returns, Anis-Lloyd, scales `8,12,16,24,48`, persistent `0.56`, antipersistent `0.44`); Garman-Klass VR & Skew (`24`); `INNOVATION_REV=1.60` | `MIN_ATR_USD=0.25` | SL `max(atr14*1.35, kalmanPriceStd*1.50, 1.50)`; TP1 `1.75×`, TP2 `2.60×` |
| **`EMAX-17 V1`** (`EmaAdxRsiEngine.kt`) | `200` closed M15 / min `70` | `MAX_CONFIRM_BARS=1`, `CONV>=55`, `MIN_NET_RR=1.25` | `EMA(17/65)`, Wilder `ADX(14)>=20.0`, `RSI(14)` (`BUY<70`, `SELL>30`), DI alignment (`+DI>=−DI` / `−DI>=+DI`) | `MIN_ATR_USD=0.25`, `MIN_ATR_RATIO=0.00035` | SL `max(atr*1.5, 0.50)`; TP1 `2.5×ATR`, TP2 `3.5×ATR` |

- **Format Idempotency Key (contoh)**: `APEX-Q V1` menggunakan `APX-sha256Short(bar|dir)`, `STRAT-X V1` menggunakan `STRAT-{B/S}-{ts/900s}`.
- **Window Sesi `CHRONO-F V1`**: London `07:45–16:30 LDN`, NY `08:00–16:00 ET`, AM Fix `10:00–11:15 LDN`, PM Fix `14:30–15:45 LDN`, memblokir Sabtu, Minggu `<23:00 UTC`, Jumat pre-close, dan rollover.

#### 3. Engine V2 Orthogonal (`OrthogonalQuantEngines.kt`)
- **Parameter Bersama**: `MIN_WARMUP = 220`, `SL = 2.0×ATR`, `TP1 = 2.0R`, `TP2 = 3.2R`, `TRAIL = 2.8×ATR`, `MIN_RISK_USD = 2.0`, `MIN_ATR = 0.25 / 0.035%`, `maxBarsToHold = 96` (`120` di recap), eksekusi *next-bar-open*, spread Bid/Ask, rollover `2.5×`, swap harian `0.08`, resolusi **SL-first**, gap `3h` (`6h` H1), split `IS/OOS = 60/40`, gate OOS `trades >= 10 && netR > 0 && PF >= 1.15`.
- **Daftar 7 Engine**:
  1. `STRAT-X V2`: Donchian(30) + EMA(50/200) + `ADX > 18`
  2. `APEX-Q V2`: Aroon(25) `>=92/<=28` + EMA(200) + `ADX > 20`
  3. `ENTROPY-K V2`: KER(20) `>= 0.38` + EMA(20/50/200)
  4. `PULSE-V V2`: BB(20, 2σ) vs KC(EMA20, 1.8×ATR) *squeeze release* + EMA(200)
  5. `SPECTRA-Z V2`: OLS `R²(30)` cross `>= 0.55` + EMA(200)
  6. `CHRONO-F V2`: TSMOM(48) z-score cross `±1.25` + EMA(200)
  7. `VORTEX-M V2`: MACD(12,26,9) *zero-side cross* + `ADX > 20` + EMA(200)

#### 4. Engine V3 Akademik (`AcademicQuantEngines.kt`) & H1 Core-4 (`H1CoreEngine.kt`)
- **V3 Akademik**: `MIN_WARMUP = 140`, `SL = 2.0×ATR`, `TP1 = 2.0R`, `TP2 = 3.2R`, `TRAIL = 2.8×ATR`, `maxBars = 120`, gap `6h H1`.
  - `EWMAC-C V1`: Carver `8/32×0.35 + 16/64×0.40 + 32/128×0.25`, `|forecast| >= 0.45`
  - `VOLTGT-T V1`: TSMOM 72b, `|z| >= 0.65`, `volScale 0.65..1.35`
  - `SESSDRIFT-L V1`: 18b breakout + EMA(16/64), veto weekend/rollover
  - Validasi DSR (Bailey & López de Prado, `numTrials = 17`), verdict `TERBUKTI` bila `N>=20, netR>0, PF>=1.30, t>=1.65, DSR>=50%`.
- **H1 Core-4**: `VOLTGT-T V1`, `APEX-Q V2`, `STRAT-X V2`, `PULSE-V V2`.
  - Parameter: `slAtrMult = 4.0`, `fixedTp1Rr = 2.5`, `maxHoldBars = 240`, `macroBearEma = 480`, `slopeLb = 48`, `minAdxSell = 30.0`, `maxCost2xToSl = 0.22`, `minNetRr2x = 1.05`, `minWarmup = 530`.
  - Strict Gate: `total >= 200 && posFolds >= 3 && top3Removed > 0 && bootL95 > 0`.

#### 5. Aturan Konfluensi, Pembobotan Adaptif & Hakim Shadow Filter
- **`DualEngineConfluence`**: 11 engine dikelompokkan dalam **7 keluarga** (`STAT_MR`, `TREND_STRUCT`, `VOL_PULSE`, `MACRO_RELVAL`, `AUCTION_MICRO`, `SESSION_FIX`, `ENTROPY_INFO`).
  - *Diminishing returns* dalam keluarga: `1.0 / 0.60 / 0.40`; hanya 1 keluarga: penalti `0.75×`.
  - Penalti perbedaan pendapat (*dissent*): `1` penolak → `0.88×`; `2+` penolak → `0.80×`.
- **`AdaptiveWeightTracker`**: Multiplier dibatasi `[0.55, 1.45]`, netral hingga `totalDecisive >= 3`, `priorWeight = 16.0`, bobot solo `0.60`.
- **`HakimShadowFilter`**: Default `shadowMode = true`, 1 vote per `StrategyFamily`, `maxCostToSlRatio = 0.15` (sweep `0.10 / 0.15 / 0.20`), `shrinkageK = 50.0`, `minFamiliesAgreed = 2`, menolak regime `CHOPPY` atau bar belum tutup; aktivasi live mensyaratkan `>= 200` OOS trades & `PF 2× > 1.2`.
- **`BacktestEngine` Status Verifikasi**: `BACKTEST_VERIFIED_ENGINES` = 8 engine (`APEX-Q V1`, `STRAT-X V1`, `PULSE-V V1`, `SPECTRA-Z V1`, `VORTEX-M V1`, `CHRONO-F V1`, `ENTROPY-K V1`, `EMAX-17 V1`). **`UNBACKTESTED_ENGINES` = `ZF-Core`, `MACRO-X`, `RELVAL-G`**. `MAX_TRADE_LOG = 2_500`, default legacy `maxBarsToHold = 24`, `fullHistory = false` membatasi ke `1,400` bar M15 terakhir.
- **`QuantDiagnostics.evaluateAntiOverfitGate`**: 2× cost, top-N=3 removal, block bootstrap (`blk = 4`, `iters = 250`, `seed = 20261226L`), `P(netR > 0) >= 60%`.

---

### A.3 Sumber Data Harga (Feed XAU) & Pembaruan Data
- **Implementasi Feed**: `app/src/main/java/com/example/data/FreeMarketClient.kt`
  - Protokol **HTTPS-only** (`require(url.startsWith("https://"))`).
  - Pembatasan ukuran respons HTTP: `MAX_HTTP_RESPONSE_BYTES = 4 MB`.
  - Cooldown perpindahan sumber data (*source switch*): `60s`.
- **Interval Pembaruan (`ZuhriRepository.kt`)**:
  - Polling Quote XAU: `pollingIntervalSec` (default `3s`, rentang konfigurasi `2..30s`; akhir pekan `30s`).
  - Polling OHLCV: `60s` (akhir pekan `300s`).
  - Polling Makro (DXY, US10Y, Silver `SI=F`): `120s`.
  - Kalender Ekonomi: `15m`.
  - Retry Warmup: `10m`.
  - Cache Disk Warmup: simpan setiap `30m` (batas M15 `2500` bar, H1 `6000` bar) ke `filesDir/warmup_m15_cache.json` & `warmup_h1_cache.json` beserta file `.source`.

---

### A.4 Manajemen Risiko
| Komponen | Lokasi | Nilai / Aturan |
| --- | --- | --- |
| **Drawdown Lock (ZF-Core)** | `ZfCoreEngine.kt` | Harian `-2.0%`, Mingguan `-5.0%`, Bulanan `-10.0%` |
| **Risk Cap per Stress** | `ZfCoreEngine.kt` | `NORMAL 1.00%`, `MODERATE 0.50%`, `DEFENSIVE 0.25%`, `FRACTURE 0.00%` |
| **Auto-Cooldown** | `ZfCoreEngine.kt` / `ZuhriRepository.kt` | 3 kekalahan beruntun → `45m`; `FRACTURE` → `15m` (catatan temuan M-8: diperpanjang berulang selama bertahan) |
| **Lot Sizing Anti-Martingale** | `QuickLotCalculator.kt` | Rentang ketat `[0.25%, 0.50%]`; 1 loss → titik tengah `(base + 0.25)/2`; 2+ loss → `0.25%`; floor ke `lotStep`; menolak `slDist < 0.05` atau hasil `< minLot` |
| **SL / TP / ATR Trail** | Per-engine (tabel A.2) | V1: `1.35–1.60×ATR` SL, `1.70–2.5×` TP1, `2.60–3.5×` TP2; V2/V3: `2.0×ATR` SL, `2.0R` TP1, `3.2R` TP2, `2.8×ATR` trail; H1 Core-4: `4.0×ATR` SL, `2.5R` fixed TP1 |
| **Aurum Risk / MC / Kill Switch** | `aurum/domain/QuantEngines.kt` | `PositionRiskCalculator` (`0.1..5.0%`, aman `<=1.0%`); `MonteCarloSimulator` (`sims 40..300`, `RUIN=25%`, pass: `exp>0 && PF>=1.15 && RoR<=15% && P95DD<=25%`); `KillSwitchEvaluator` (`execHit>=1.8×`, `dailyNear 0.7×`, `ddNear 0.75×`, `execNear 1.4×`) |

---

### A.5 State Machine / Lifecycle Engine
1. **Scan / Re-evaluasi Companion**: Throttle `8s` **ATAU** pergerakan harga `>= 0.35` **ATAU** pergeseran basis `>= 0.50` **ATAU** bar M15 baru / update makro.
2. **Penguncian & Deduplikasi Sinyal**: Idempotency key unik per engine/bar/arah, cooldown konfluensi arah sama `10m`, batas maksimal shadow aktif `3`.
3. **Auto-Resolve & Kedaluwarsa**: Pemeriksaan setiap `5s` via `SignalAutoResolver.kt`. TTL playbook `A=90m`, `B=60m`, `C=10m`, `D=120m`; time-stop `6–8` bar (`ZF-Core`), `24` bar (legacy backtest), `96–120` bar (V2/V3), `240` bar (H1 Core-4).
4. **Maintenance**: Rutinitas pemeliharaan/pembersihan setiap `24h`; throttle notifikasi status `10s`.

---

## Bagian B: App Engine

### B.1 Arsitektur Utama
- **Entry Points**: `ZuhriApp.kt` (inisialisasi aplikasi, store, dan health guard) → `MainActivity.kt` (`enableEdgeToEdge()`, `configureAppCheck()`, Compose root `ZuhriTerminalRoot`).
- **State Management**: `ZuhriViewModel.kt` (533 baris) dan `AurumViewModel.kt` (388 baris, submodul panduan/lab Aurum).
- **Navigasi (`NavTab`)**: Enum memiliki **6 nilai** (`LIVE`, `SIGNALS`, `ENGINE`, `CALC`, `GUIDE`, `CONTROL`).
  - `NAV_ITEMS` bottom bar hanya menampilkan **4 tab** (`LIVE`, `SIGNALS`, `ENGINE`, `CONTROL`).
  - `GUIDE` dapat diakses melalui top-bar / kartu di Control (`UnifiedGuideContent` + `AurumViewModel`).
  - **`CALC` (`CalculatorScreen.kt`) adalah DEAD ROUTE** (tidak dapat dicapai dari UI).
- **Dependency Utama (`gradle/libs.versions.toml` & `app/build.gradle.kts`)**:
  - Compose BOM `2026.06.01`, Firebase BOM `35.1.0` (Auth, Firestore, App Check, AI Logic), Room `2.7.0`, DataStore Preferences `1.1.7`, Coroutines `1.10.2`, Lifecycle `2.8.7`, Activity Compose `1.10.1`, Core KTX `1.18.0`, Coil `2.7.0`, Vico `3.4.0`, Credentials `1.5.0`, GoogleID `1.1.1`, **OkHttp `4.10.0`**, LeakCanary `2.14` (debug), Robolectric `4.16.1`.
  - Dikomentari (tidak dipakai): Retrofit `2.12.0`, Moshi `1.15.2`, Navigation Compose `2.8.9`, CameraX `1.5.0`, Accompanist `0.37.3`, Play Services Location `21.3.0`.
- **AI Companion**: `GeminiAiCompanionRepository.kt` via Firebase AI Logic (`Firebase.ai`), model primer `gemini-4-hydrogen` (timeout `25s`, `ThinkingLevel.LOW`, `4096` tokens), fallback `gemini-3.5-flash-lite` (timeout `35s`, `ThinkingLevel.MINIMAL`).

### B.2 Service 24/5, Penjadwalan & Permission
- **Foreground Service**: `ZuhriSignalService.kt` (`foregroundServiceType="specialUse"`, `stopWithTask="false"`, `START_STICKY`).
- **WakeLock & Konektivitas**: `PARTIAL_WAKE_LOCK` berbatas waktu `30_000L` (30 detik) dan `ConnectivityManager.NetworkCallback`.
- **WorkManager**: **TIDAK DITEMUKAN**. Penjadwalan ulang memakai **`AlarmManager.setAndAllowWhileIdle` (`ELAPSED_REALTIME_WAKEUP`)** setiap `15m`, `5s` saat `onTaskRemoved`, dan `10s` saat `onDestroy`.
- **Broadcast Receiver**: `BootRestartReceiver.kt` (`exported="false"`), mendengarkan `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, dan `com.example.action.WATCHDOG_RESTART`.
- **Permissions (`AndroidManifest.xml`)**: `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.

### B.3 Integrasi Firebase
- **App Check**:
  - `debug`: `app/src/debug/java/com/example/firebase/AppCheckInit.kt` — `DebugAppCheckProviderFactory` dengan dukungan extra intent `FIREBASE_APPCHECK_DEBUG_TOKEN`.
  - `release`: `app/src/release/java/com/example/firebase/AppCheckInit.kt` — App Check release provider.
- **Konfigurasi**: `app/src/main/res/values/firebase_applet_config.xml` memuat `firestore_database_id` (`ai-studio-android-14-e35f2b26-0800-4ce8-b1f5-732aa8ccc3fc`) dan `recaptcha_site_key` (`6Ldl****MOq`, redacted).
- **`app/google-services.json`**: **TIDAK DITEMUKAN** di repositori (`MissingGoogleServicesStrategy.WARN`).
- **Auth**: `AuthManager.kt` & `FirestoreErrorHandler.kt`.
- **Cloud Sync**: `CloudSyncRepository.kt` & `CloudSyncModels.kt`.
- **Firestore Rules**: `/firestore.rules` (180 baris) — catch-all deny default, semua path di bawah `/users/{userId}` dibatasi `isOwner(userId)` dengan `allow list: if false` pada root `/users/{userId}`, whitelist field `hasAll`/`hasOnly` dan `affectedKeys()`.
- **Cloud Functions (`functions/` / `httpsCallable`)**: **TIDAK DITEMUKAN**.

### B.4 Penyimpanan Lokal & Backup/Restore
| Mekanisme | Nama / Lokasi | Isi / Batas | Masuk `BackupSerializer`? |
| --- | --- | --- | --- |
| **Room (`VaultDatabase`)** | `zuhri_vault_v3.db` (v1, WAL, tanpa `Migration`) | `signal_history` (cap `2000` closed), `session_snapshots` (cap `1200`), `audit_logs` (cap `400`) | Sebagian (sinyal/config) |
| **Room (`AurumDatabase`)** | `aurum_lab.db` (v1, WAL, tanpa `Migration`) | `checklist_states`, `workflow_states`, `kill_switch_config`, `experiment_logs` | **Tidak** |
| **DataStore Preferences** | `zuhri_engine_prefs_v3` (`ReplaceFileCorruptionHandler`) | Konfigurasi plaintext (`equityUsd`, PnL, offsets, runtime JSON) | **Tidak lengkap** (kehilangan `soloEngineStatsJson`, `hypothesisRegistryJson`, PnL/DD harian-mingguan-bulanan, `serviceEnabled`, `muteM15V1Alerts`) |
| **SharedPreferences** | `signal_journal_notes_v1` (`SignalJournalNotesStore.kt`) | Catatan jurnal sinyal (max `240` char) | **Tidak** |
| **SharedPreferences** | `goldnote_live_readiness_prefs` (`LiveReadinessChecklistCard.kt`) | Checklist kesiapan live | **Tidak** |
| **SharedPreferences (Debug)** | `com.google.firebase.appcheck.debug.store.<persistenceKey>` | Debug secret App Check (hanya build `debug`) | N/A |
| **File Cache/Log (`filesDir`)** | `warmup_m15_cache.json`(+`.source`), `warmup_h1_cache.json`(+`.source`), `last_crash.log` (max `4096 B`), `health_monitor_state.txt` | Warmup candle, crash log, status health monitor | N/A |

- **Backup JSON (`BackupSerializer.kt`)**: Format v1, batas `MAX_BACKUP_BYTES = 5 MB`, `MAX_SIGNALS = 10_000`, verifikasi integritas SHA-256 constant-time (`MessageDigest.isEqual`).
- **Export CSV & File Sharing**: `CsvSanitizer.escape` menetralkan karakter formula (`=`, `+`, `-`, `@`, `\t`). Berbagi file memakai `FileProvider` (`${applicationId}.fileprovider`, `exported="false"`, `<cache-path path="exports/"/>`), retensi 1 jam saat penulisan dan pruning 24 jam via `AppHealthMonitor`.

### B.5 Startup Flow, Crash Handling & Emergency View
- **Startup**: `ZuhriApp` → inisialisasi store & `RuntimeStabilityGuard` / `AppHealthMonitor` → `MainActivity` (`enableEdgeToEdge`, `configureAppCheck`, Compose UI).
- **Crash Handling**: `AppHealthMonitor.kt` menyimpan `last_crash.log` (cap `4096 B`) dan `health_monitor_state.txt`; `RuntimeStabilityGuard.kt` memantau stabilitas runtime & watchdog.
- **Emergency / Keamanan Jaringan**: `network_security_config.xml` memblokir cleartext HTTP (`cleartextTrafficPermitted="false"`); `allowBackup="false"` di manifest mencegah ekstraksi cadangan cloud otomatis.
- **WebView / JS Bridge**: **TIDAK DITEMUKAN**.

### B.6 Notifikasi & Voice Alert
- **`SignalNotifier.kt`**: 3 channel notifikasi:
  - `zuhri_status_24_5` (LOW) — ID tetap `3001`
  - `zuhri_signal_alerts` (HIGH) — ID siklis `3100..3124`
  - `zuhri_dual_confluence` (HIGH) — ID siklis `3100..3124`
- **`VoiceAlertSpeaker.kt`**: TTS on-device (`id-ID`, fallback `en-US`), `speechRate = 0.95f`, `pitch = 1.02f`, `USAGE_ALARM`, retry backoff `5s..300s`, batas antrean `3`.

---

## Bagian C: Temuan Keamanan & Kualitas

| ID | Severity | Kategori | Lokasi File & Baris | Temuan & Dampak |
| --- | --- | --- | --- | --- |
| **C-1** | **Critical** | Konfigurasi / Availability | `app/google-services.json` (**TIDAK DITEMUKAN**), `app/build.gradle.kts` (`MissingGoogleServicesStrategy.WARN`) | File konfigurasi proyek Firebase tidak tersedia di repositori. Peringatan disembunyikan saat build sehingga Auth, Firestore Sync, App Check, dan Gemini AI Logic gagal inisialisasi pada runtime. |
| **H-1** | **High** | DoS / OOM / Validasi Input | `app/src/main/java/com/example/ui/screens/CalculatorScreen.kt:95`, `app/src/main/java/com/example/core/CsvOhlcImporter.kt` | Impor CSV membaca seluruh file dengan `bufferedReader()?.use { it.readText() }` tanpa batas ukuran byte maupun jumlah baris, berisiko memicu `OutOfMemoryError` atau freeze UI. (Kontras dengan `ControlScreen.kt:124` yang membatasi `5 MB`.) |
| **H-2** | **High** | Firestore Rules / Konsistensi Validasi | `firestore.rules:57-61, 88-101`, `CloudSyncModels.kt`, `SettingsStore.kt` | Drift rentang: `commissionRtPerLot` (rules/Cloud `0..200`, Settings `0..500`), `baseRiskPct` (`0.05..10.0` vs `0.05..5.0` vs `0.1..5.0`), `brokerSpreadOffsetUsd` (`0..20` vs `0..2.0`), `brokerPriceOffsetUsd` (`-50..50` vs `-5.0..5.0`), `minStopFloorPct` (`0..5.0` vs `0..2.0`), `dailySwapUsdPerOz` (`0..20.0` vs `0..5.0`), `pollingIntervalSec` (`1..60` vs `2..30`). Status `'CANCELLED'` di rules tidak ada di enum `SignalStatus`. Server juga tidak memeriksa urutan logis harga SL/Entry/TP1/TP2. |
| **H-3** | **High** | Race Condition | `app/src/main/java/com/example/data/ZuhriRepository.kt:392` | `slowSyncJob` membaca `sRawHistory.size` di luar `recomputeMutex` pada `MutableList` yang dimutasi di bawah mutex — rawan `ConcurrentModificationException` atau pembacaan state tak konsisten. |
| **H-4** | **High** | Kualitas / Fitur Tak Terjangkau | `app/src/main/java/com/example/MainActivity.kt:185-188, 540` | Rute `NavTab.CALC` (`CalculatorScreen` berisi Backtest Lab, impor CSV, kalkulator lot, Monte Carlo, Forensic Diagnostics) tidak masuk `NAV_ITEMS` dan tidak pernah dipicu dari UI. |
| **M-1** | **Medium** | Firestore Rules | `firestore.rules:23-25` | `isValidTimestamp(ts)` hanya mengecek `ts <= request.time`, mengizinkan klien memalsukan/memundurkan timestamp (`backdating`) alih-alih mewajibkan `ts == request.time`. |
| **M-2** | **Medium** | Firestore Rules / Integritas Data | `firestore.rules:128` | `allow delete: if isOwner(userId)` pada `/users/{userId}` mengizinkan penghapusan dokumen profil tanpa menghapus subkoleksi `signals`, `settings`, dan `ai_insights` (*orphan data*). |
| **M-3** | **Medium** | Coroutine Leak / Stabilitas | `app/src/main/java/com/example/service/BootRestartReceiver.kt:36, 56` | `CoroutineScope(Dispatchers.IO).launch` tidak terkelola (tanpa `SupervisorJob`/tracking), dan blok `catch (e: Exception)` tidak menangkap `Error`/`Throwable` (meski `finally { pendingResult.finish() }` tetap dieksekusi). |
| **M-4** | **Medium** | Duplikasi Notifikasi | `app/src/main/java/com/example/data/ZuhriRepository.kt:1415-1424` | Notifikasi dan voice alert sinyal V2 dipanggil di luar cek `if (insertedV2 != -1L)` dan hanya mengandalkan `lastNotifiedResearchKey` di memori — berisiko spam ulang bila proses restart. |
| **M-5** | **Medium** | Dependency Usang | `gradle/libs.versions.toml:33` | `okhttp = "4.10.0"` (rilis Juni 2022) cukup usang; perlu pembaruan ke `4.12.x`+ untuk patch keamanan, TLS, dan stabilitas HTTP/2. (`logging-interceptor` juga ter-pin `4.10.0` meski dikomentari.) |
| **M-6** | **Medium** | Backup Tidak Lengkap | `app/src/main/java/com/example/core/BackupSerializer.kt` | Tidak mencakup `soloEngineStatsJson`, `hypothesisRegistryJson`, PnL/DD harian-mingguan-bulanan, `serviceEnabled`, `muteM15V1Alerts`, `signal_journal_notes_v1`, dan seluruh database `aurum_lab.db`. |
| **M-7** | **Medium** | Keamanan Debug Build | `app/src/debug/java/com/example/firebase/AppCheckInit.kt:25-35` | Build `debug` menerima `FIREBASE_APPCHECK_DEBUG_TOKEN` dari `Intent` `MainActivity` (`exported="true"`) dan menulisnya secara sinkron (`.commit()`) ke `SharedPreferences`. Tidak berlaku di build `release`, tetapi berisiko jika APK debug terpasang di perangkat bersama. |
| **M-8** | **Medium** | Logika Cooldown | `app/src/main/java/com/example/data/ZuhriRepository.kt:1040` | Memanggil `triggerCooldown(15, ...)` berulang setiap 60 detik selama kondisi `FRACTURE` aktif tanpa memeriksa sisa durasi cooldown, sehingga akhir cooldown terus bergeser maju. |
| **L-1** | **Low** | Stabilitas Runtime | `app/src/main/java/com/example/core/RuntimeStabilityGuard.kt:59, 72, 118` | `isForeground` default `true` sebelum Activity pertama tampil (watchdog bisa aktif saat boot headless via `BootRestartReceiver`); referensi singleton `appRef` tidak digunakan setelah `install()`. |
| **L-2** | **Low** | Akurasi Audit Backtest | `app/src/main/java/com/example/ui/ZuhriViewModel.kt:501` | `BacktestHypothesisRecord.sourceTag` selalu menulis `snap.ohlcvSource.shortLabel` walau dataset berasal dari impor CSV. |
| **L-3** | **Low** | Bug Minor Harga Guard | `app/src/main/java/com/example/core/MarketGuards.kt:186` | Cabang SELL `buildPullbackZone` menggunakan `stopLoss` mentah, bukan `safeSl`. |
| **L-4** | **Low** | Kode Redundan | `app/src/main/java/com/example/core/CsvOhlcImporter.kt:160` | Ekspresi ternary redundan `if (isH1OrHigher) sorted else sorted`. |
| **L-5** | **Low** | Lifecycle / Migrasi DB | `app/src/main/java/com/example/aurum/ui/AurumViewModel.kt:62`, `VaultDatabase.kt`, `AurumDatabase.kt` | `flushScope` di `AurumViewModel` tidak di-cancel; kedua database Room (v1) belum memiliki `Migration` untuk pembaruan skema mendatang. |
| **L-6** | **Low** | Penyimpanan Plaintext | `SettingsStore.kt`, `SignalJournalNotesStore.kt`, `LiveReadinessChecklistCard.kt` | Preferensi non-rahasia disimpan plaintext; risiko ekstraksi cloud dimitigasi oleh `allowBackup="false"`. |
| **L-7** | **Low** | Kepatuhan Google Play | `app/src/main/AndroidManifest.xml:7, 11` | `FOREGROUND_SERVICE_SPECIAL_USE` dan `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` sensitif untuk review Google Play (dapat diterima untuk sideload personal). |
| **L-8** | **Low** | Key Publik di Resource | `app/src/main/res/values/firebase_applet_config.xml:4` | `recaptcha_site_key` (`6Ldl****MOq`, redacted) adalah client site key publik, bukan private secret. Zero private API key hardcoded ditemukan. |
| **L-9** | **Low** | Kontrol Positif (Catatan) | `ControlScreen.kt:391-405`, `network_security_config.xml` | `writeTempExportFile` aman dari path traversal (`File(fileName).name` + atomic `.tmp` rename); cleartext HTTP diblokir penuh. |
| **L-10** | **Low** | Kebersihan Resource | `app/src/main/java/com/example/data/FreeMarketClient.kt` | `ThreadLocal<SimpleDateFormat>` tidak memanggil `.remove()` (dampak minimal di pool terbatas); validasi HTTPS & cap respons `4 MB` sudah baik. |
| **L-11** | **Low** | Cakupan Validasi Kuantitatif | `app/src/main/java/com/example/core/BacktestEngine.kt:183-187` | `ZF-Core`, `MACRO-X`, dan `RELVAL-G` belum disimulasikan dalam loop backtest M15 (`UNBACKTESTED_ENGINES`). |

---

## Bagian D: Rekomendasi Perbaikan Prioritas

1. **[P0 — Critical]** Tambahkan `app/google-services.json` resmi pada environment build/CI dan ganti `MissingGoogleServicesStrategy.WARN` menjadi pemeriksaan eksplisit untuk build rilis yang mengandalkan Firebase.
2. **[P1 — High]** Batasi ukuran input impor CSV di `CalculatorScreen.kt:95` (gunakan helper bounded reader seperti `readBoundedUtf8(..., 5 MB)` yang sudah ada di `ControlScreen.kt:124`) serta tambahkan batas maksimum jumlah baris di `CsvOhlcImporter.kt`.
3. **[P1 — High]** Samakan rentang validasi numerik dan enum `SignalStatus` (hapus `'CANCELLED'` atau tambahkan ke model) antara `firestore.rules`, `CloudSyncModels.kt`, dan `SettingsStore.kt`. Tambahkan validasi urutan harga (`BUY: sl < entry < tp1 <= tp2`, `SELL: tp2 <= tp1 < entry < sl`) di `firestore.rules`.
4. **[P1 — High]** Lindungi pembacaan `sRawHistory.size` di `ZuhriRepository.kt:392` dengan `recomputeMutex.withLock` atau gunakan salinan immutable/atomic counter.
5. **[P1 — High]** Hubungkan kembali `NavTab.CALC` (`CalculatorScreen`) ke navigasi UI (mis. dari kartu/topbar di `ControlScreen` atau `EngineScreen`) atau hapus kode mati jika memang dipensiunkan.
6. **[P2 — Medium]** Perketat `firestore.rules`: wajibkan `ts == request.time` pada `createdAt`/`updatedAt` dengan `FieldValue.serverTimestamp()`, dan hapus `allow delete` langsung di `/users/{userId}` (alihkan penghapusan akun ke alur rekursif yang juga membersihkan subkoleksi).
7. **[P2 — Medium]** Naikkan `okhttp` di `gradle/libs.versions.toml:33` dari `4.10.0` ke `4.12.0`+ dan perbarui `logging-interceptor` agar sejajar.
8. **[P2 — Medium]** Pindahkan notifikasi sinyal V2 di `ZuhriRepository.kt:1415-1424` ke dalam blok `if (insertedV2 != -1L)` dan periksa sisa durasi cooldown sebelum memanggil `triggerCooldown(15, ...)` di `ZuhriRepository.kt:1040`.
9. **[P2 — Medium]** Lengkapi `BackupSerializer` agar menyertakan `soloEngineStatsJson`, `hypothesisRegistryJson`, PnL/DD harian-mingguan-bulanan, `serviceEnabled`, `muteM15V1Alerts`, `signal_journal_notes_v1`, dan opsi backup `aurum_lab.db`.
10. **[P3 — Low]** Perbaiki `BootRestartReceiver.kt` (gunakan `SupervisorJob` + `catch (t: Throwable)`), inisialisasi `isForeground = false` di `RuntimeStabilityGuard.kt`, perbaiki `safeSl` pada `MarketGuards.kt:186`, perbaiki `sourceTag` CSV di `ZuhriViewModel.kt:501`, hapus ternary redundan di `CsvOhlcImporter.kt:160`, dan siapkan `Migration` eksplisit sebelum menaikkan versi `VaultDatabase` atau `AurumDatabase`.

---

## Lampiran

### L.1 Daftar File Kotlin yang Diaudit (115 File)

**Debug & Release (2 file)**
- `app/src/debug/java/com/example/firebase/AppCheckInit.kt`
- `app/src/release/java/com/example/firebase/AppCheckInit.kt`

**Root (2 file)**
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/ZuhriApp.kt`

**`com.example.core` (37 file)**
- `app/src/main/java/com/example/core/AcademicQuantEngines.kt` *(dibaca s/d baris 1131/1266)*
- `app/src/main/java/com/example/core/AdaptiveWeightTracker.kt`
- `app/src/main/java/com/example/core/ApexQuantEngine.kt`
- `app/src/main/java/com/example/core/AppHealthMonitor.kt`
- `app/src/main/java/com/example/core/BacktestEngine.kt` *(dibaca s/d baris 920/1459)*
- `app/src/main/java/com/example/core/BackupSerializer.kt`
- `app/src/main/java/com/example/core/BasisCalibrator.kt`
- `app/src/main/java/com/example/core/BlueprintReference.kt`
- `app/src/main/java/com/example/core/ChronoFixEngine.kt`
- `app/src/main/java/com/example/core/CsvOhlcImporter.kt`
- `app/src/main/java/com/example/core/DualEngineConfluence.kt`
- `app/src/main/java/com/example/core/EmaAdxRsiEngine.kt`
- `app/src/main/java/com/example/core/EngineAccounting.kt`
- `app/src/main/java/com/example/core/EntropyKalmanEngine.kt`
- `app/src/main/java/com/example/core/H1CoreEngine.kt`
- `app/src/main/java/com/example/core/HakimShadowFilter.kt`
- `app/src/main/java/com/example/core/Indicators.kt`
- `app/src/main/java/com/example/core/LiveEngineRecap.kt`
- `app/src/main/java/com/example/core/MacroIntermarketEngine.kt`
- `app/src/main/java/com/example/core/MarketGuards.kt`
- `app/src/main/java/com/example/core/MarketSessionClock.kt`
- `app/src/main/java/com/example/core/Models.kt`
- `app/src/main/java/com/example/core/OrthogonalQuantEngines.kt`
- `app/src/main/java/com/example/core/PulseVolEngine.kt`
- `app/src/main/java/com/example/core/QuantDiagnostics.kt`
- `app/src/main/java/com/example/core/QuickLotCalculator.kt`
- `app/src/main/java/com/example/core/RelValSpreadEngine.kt`
- `app/src/main/java/com/example/core/RuntimeStabilityGuard.kt`
- `app/src/main/java/com/example/core/SignalAutoResolver.kt`
- `app/src/main/java/com/example/core/SignalCopyFormatter.kt`
- `app/src/main/java/com/example/core/SignalFilterHelper.kt`
- `app/src/main/java/com/example/core/SignalRecapCalculator.kt`
- `app/src/main/java/com/example/core/SpectraQuantEngine.kt`
- `app/src/main/java/com/example/core/StratStructEngine.kt`
- `app/src/main/java/com/example/core/VortexMicroEngine.kt`
- `app/src/main/java/com/example/core/XauCommittee.kt`
- `app/src/main/java/com/example/core/ZfCoreEngine.kt`

**`com.example.data` & `com.example.firebase` & `com.example.service` (20 file)**
- `app/src/main/java/com/example/data/FreeMarketClient.kt`
- `app/src/main/java/com/example/data/ZuhriIndicatorPipeline.kt`
- `app/src/main/java/com/example/data/ZuhriRepository.kt`
- `app/src/main/java/com/example/data/ZuhriRepositoryHelpers.kt`
- `app/src/main/java/com/example/data/ZuhriShadowCoordinator.kt`
- `app/src/main/java/com/example/data/ZuhriSignalCoordinator.kt`
- `app/src/main/java/com/example/data/ai/AiCompanionRepository.kt`
- `app/src/main/java/com/example/data/ai/GeminiAiCompanionRepository.kt`
- `app/src/main/java/com/example/data/cloud/CloudSyncModels.kt`
- `app/src/main/java/com/example/data/cloud/CloudSyncRepository.kt`
- `app/src/main/java/com/example/data/local/SettingsStore.kt`
- `app/src/main/java/com/example/data/local/SignalJournalNotesStore.kt`
- `app/src/main/java/com/example/data/local/VaultDatabase.kt`
- `app/src/main/java/com/example/data/local/VaultEntities.kt`
- `app/src/main/java/com/example/firebase/AuthManager.kt`
- `app/src/main/java/com/example/firebase/FirestoreErrorHandler.kt`
- `app/src/main/java/com/example/service/BootRestartReceiver.kt`
- `app/src/main/java/com/example/service/SignalNotifier.kt`
- `app/src/main/java/com/example/service/VoiceAlertSpeaker.kt`
- `app/src/main/java/com/example/service/ZuhriSignalService.kt`

**`com.example.ui` (35 file)**
- `app/src/main/java/com/example/ui/ZuhriViewModel.kt`
- `app/src/main/java/com/example/ui/components/Charts.kt`
- `app/src/main/java/com/example/ui/components/H1CoreComponents.kt`
- `app/src/main/java/com/example/ui/components/TerminalComponents.kt`
- `app/src/main/java/com/example/ui/screens/BlueprintSheet.kt`
- `app/src/main/java/com/example/ui/screens/CalculatorScreen.kt`
- `app/src/main/java/com/example/ui/screens/ControlScreen.kt`
- `app/src/main/java/com/example/ui/screens/EngineScreen.kt`
- `app/src/main/java/com/example/ui/screens/ForensicDiagnosticsCard.kt`
- `app/src/main/java/com/example/ui/screens/LiveEngineLeaderboardCard.kt`
- `app/src/main/java/com/example/ui/screens/LiveScreen.kt`
- `app/src/main/java/com/example/ui/screens/SignalRecapCard.kt`
- `app/src/main/java/com/example/ui/screens/SignalsScreen.kt`
- `app/src/main/java/com/example/ui/screens/calculator/BacktestLabCard.kt`
- `app/src/main/java/com/example/ui/screens/calculator/LotAndResonanceCards.kt`
- `app/src/main/java/com/example/ui/screens/calculator/MonteCarloLabCard.kt`
- `app/src/main/java/com/example/ui/screens/control/ControlCommonComponents.kt`
- `app/src/main/java/com/example/ui/screens/control/ControlHealthAndBackupCards.kt`
- `app/src/main/java/com/example/ui/screens/control/ControlOperationsCard.kt`
- `app/src/main/java/com/example/ui/screens/control/ControlRiskAndCalendarCards.kt`
- `app/src/main/java/com/example/ui/screens/control/LiveReadinessChecklistCard.kt`
- `app/src/main/java/com/example/ui/screens/engine/EngineCoreCards.kt`
- `app/src/main/java/com/example/ui/screens/engine/HakimShadowPanel.kt`
- `app/src/main/java/com/example/ui/screens/engine/ResearchAndShadowCards.kt`
- `app/src/main/java/com/example/ui/screens/live/LiveConfluenceCard.kt`
- `app/src/main/java/com/example/ui/screens/live/LiveHeroCard.kt`
- `app/src/main/java/com/example/ui/screens/live/LiveMacroAndNewsCard.kt`
- `app/src/main/java/com/example/ui/screens/live/LiveVerdictAndSignalCards.kt`
- `app/src/main/java/com/example/ui/screens/live/RegimeHistoryCard.kt`
- `app/src/main/java/com/example/ui/screens/signals/RegimePerformanceCard.kt`
- `app/src/main/java/com/example/ui/screens/signals/SignalHistoryCard.kt`
- `app/src/main/java/com/example/ui/screens/signals/SignalPlaybookAndChips.kt`
- `app/src/main/java/com/example/ui/theme/Color.kt`
- `app/src/main/java/com/example/ui/theme/Theme.kt`
- `app/src/main/java/com/example/ui/theme/Type.kt`

**`com.example.aurum` (19 file)**
- `app/src/main/java/com/example/aurum/data/Models.kt`
- `app/src/main/java/com/example/aurum/data/XauGuideRepository.kt`
- `app/src/main/java/com/example/aurum/data/local/AurumDao.kt`
- `app/src/main/java/com/example/aurum/data/local/AurumDatabase.kt`
- `app/src/main/java/com/example/aurum/data/local/AurumEntities.kt`
- `app/src/main/java/com/example/aurum/data/local/LocalWorkspaceRepository.kt`
- `app/src/main/java/com/example/aurum/domain/ContextualLearningEngine.kt`
- `app/src/main/java/com/example/aurum/domain/GrowthLoopEngine.kt`
- `app/src/main/java/com/example/aurum/domain/QuantEngines.kt`
- `app/src/main/java/com/example/aurum/ui/AurumViewModel.kt`
- `app/src/main/java/com/example/aurum/ui/components/AurumComponents.kt`
- `app/src/main/java/com/example/aurum/ui/screens/EnginesScreen.kt`
- `app/src/main/java/com/example/aurum/ui/screens/HomeScreen.kt`
- `app/src/main/java/com/example/aurum/ui/screens/LabScreen.kt`
- `app/src/main/java/com/example/aurum/ui/screens/ModelsScreen.kt`
- `app/src/main/java/com/example/aurum/ui/screens/lab/AuditKillSwitchTab.kt`
- `app/src/main/java/com/example/aurum/ui/screens/lab/MonteCarloTab.kt`
- `app/src/main/java/com/example/aurum/ui/screens/lab/RiskCalculatorTab.kt`
- `app/src/main/java/com/example/aurum/ui/theme/AurumTokens.kt`

**File Konfigurasi & Keamanan Tambahan yang Diaudit**
- `app/build.gradle.kts`, `gradle/libs.versions.toml`, `settings.gradle.kts`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`, `app/proguard-rules.pro`, `metadata.json`
- `firestore.rules`, `firebase.json`
- `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/firebase_applet_config.xml`, `network_security_config.xml`, `backup_rules.xml`, `data_extraction_rules.xml`, `file_paths.xml`

---

### L.2 Potongan Kode Kunci (Verbatim)

#### 1. `firestore.rules` (baris 23–29, 55–64, 87–103, 128)
```javascript
    function isValidTimestamp(ts) {
      return ts is timestamp && ts <= request.time;
    }

    function isFiniteNumber(v) {
      return (v is int || v is float);
    }
```
```javascript
        && data.playbookCode is string && data.playbookCode in ['A', 'B', 'C', 'D']
        && data.direction is string && data.direction in ['BUY', 'SELL']
        && data.status is string && data.status in ['ACTIVE', 'EXECUTED', 'WIN', 'LOSS', 'BREAKEVEN', 'TIME_STOP', 'EXPIRED', 'CANCELLED']
        && isFiniteNumber(data.entryPrice) && data.entryPrice > 0 && data.entryPrice < 100000
        && isFiniteNumber(data.stopLoss) && data.stopLoss > 0 && data.stopLoss < 100000
        && isFiniteNumber(data.tp1Price) && data.tp1Price > 0 && data.tp1Price < 100000
        && isFiniteNumber(data.tp2Price) && data.tp2Price > 0 && data.tp2Price < 100000
        && isFiniteNumber(data.netRr) && data.netRr >= -10 && data.netRr <= 100
        && isFiniteNumber(data.suggestedLots) && data.suggestedLots >= 0 && data.suggestedLots <= 1000
        && (!('realizedR' in data) || (isFiniteNumber(data.realizedR) && data.realizedR >= -50 && data.realizedR <= 50))
```
```javascript
        && data.userId is string && data.userId == userId
        && isFiniteNumber(data.equityUsd) && data.equityUsd >= 0 && data.equityUsd <= 100000000
        && isFiniteNumber(data.baseRiskPct) && data.baseRiskPct >= 0.05 && data.baseRiskPct <= 10.0
        && data.brokerPreset is string && data.brokerPreset.size() >= 1 && data.brokerPreset.size() <= 40
        && isFiniteNumber(data.commissionRtPerLot) && data.commissionRtPerLot >= 0 && data.commissionRtPerLot <= 200
        && isFiniteNumber(data.slippageBufferUsd) && data.slippageBufferUsd >= 0 && data.slippageBufferUsd <= 20
        && isFiniteNumber(data.brokerSpreadOffsetUsd) && data.brokerSpreadOffsetUsd >= 0 && data.brokerSpreadOffsetUsd <= 20
        && isFiniteNumber(data.brokerPriceOffsetUsd) && data.brokerPriceOffsetUsd >= -50 && data.brokerPriceOffsetUsd <= 50
        && data.minConfluenceAlerts is int && data.minConfluenceAlerts >= 2 && data.minConfluenceAlerts <= 11
        && isFiniteNumber(data.minStopFloorPct) && data.minStopFloorPct >= 0 && data.minStopFloorPct <= 5.0
        && data.swapFree is bool
        && isFiniteNumber(data.dailySwapUsdPerOz) && data.dailySwapUsdPerOz >= 0 && data.dailySwapUsdPerOz <= 20.0
        && data.blockNyOpenWhipsaw is bool
        && data.onlyPrimeSessionsAlert is bool
        && data.pollingIntervalSec is int && data.pollingIntervalSec >= 1 && data.pollingIntervalSec <= 60
        && isValidTimestamp(data.createdAt)
        && isValidTimestamp(data.updatedAt);
```
```javascript
      allow delete: if isOwner(userId);
```

#### 2. `app/src/main/java/com/example/ui/screens/CalculatorScreen.kt` (baris 90–99 — unbounded CSV read)
```kotlin
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: "ohlc_import.csv"
                    val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: throw IllegalStateException("Tidak dapat membaca isi file CSV.")
                    name to content
                }
            }
```

#### 3. `app/src/main/java/com/example/service/BootRestartReceiver.kt` (baris 34–61)
```kotlin
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val completed = withTimeoutOrNull(8_000L) {
                    val store = (appContext as? ZuhriApp)?.settingsStore ?: SettingsStore(appContext)
                    val enabled = store.configFlow.first().serviceEnabled
                    AppHealthMonitor.setServiceEnabledMirror(enabled)
                    if (enabled) {
                        if (action == ACTION_WATCHDOG_RESTART) {
                            AppHealthMonitor.recordAutoRestart()
                        } else {
                            AppHealthMonitor.recordHeartbeat()
                        }
                        ZuhriSignalService.start(appContext)
                    } else {
                        ZuhriSignalService.cancelWatchdogAlarm(appContext)
                    }
                }
                if (completed == null) {
                    Log.w(TAG, "Timed out waiting for SettingsStore during action=$action; skipped to avoid ANR.")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Skipped FGS restart for action=$action due to OS restriction or error", e)
            } finally {
                pendingResult.finish()
            }
        }
```

#### 4. `app/src/debug/java/com/example/firebase/AppCheckInit.kt` (baris 25–39)
```kotlin
        val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
        if (!debugToken.isNullOrEmpty()) {
            val persistenceKey = firebaseApp.persistenceKey
            val prefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )
            // Synchronous commit ensures secret is visible before DebugAppCheckProviderFactory reads it.
            prefs.edit()
                .putString(DEBUG_SECRET_KEY, debugToken)
                .commit()
            Log.d(TAG, "App Check debug secret configured successfully.")
        } else {
            Log.w(TAG, "No debug token found in Intent extra.")
        }
```

#### 5. `app/src/main/res/values/firebase_applet_config.xml` (site key di-redact)
```xml
<?xml version="1.0" encoding="utf-8" standalone="no"?>
<resources>
    <string name="firestore_database_id" translatable="false">ai-studio-android-14-e35f2b26-0800-4ce8-b1f5-732aa8ccc3fc</string>
    <string name="recaptcha_site_key" translatable="false">6Ldl****MOq</string>
</resources>
```

#### 6. `app/src/main/java/com/example/core/QuickLotCalculator.kt` (baris 22–45)
```kotlin
object QuickLotCalculator {
    const val MIN_ANTI_MARTINGALE_PCT = 0.25
    const val MAX_ANTI_MARTINGALE_PCT = 0.50

    /**
     * Computes a conservative anti-Martingale risk % strictly inside [0.25%, 0.50%]
     * stepping down toward 0.25% after consecutive losses.
     */
    fun effectiveAntiMartingaleRiskPct(
        configuredRiskPct: Double,
        consecutiveLosses: Int
    ): Double {
        val base = if (configuredRiskPct.isFinite()) {
            configuredRiskPct.coerceIn(MIN_ANTI_MARTINGALE_PCT, MAX_ANTI_MARTINGALE_PCT)
        } else {
            MIN_ANTI_MARTINGALE_PCT
        }
        return when {
            consecutiveLosses >= 2 -> MIN_ANTI_MARTINGALE_PCT
            consecutiveLosses == 1 -> ((base + MIN_ANTI_MARTINGALE_PCT) * 0.5)
                .coerceIn(MIN_ANTI_MARTINGALE_PCT, MAX_ANTI_MARTINGALE_PCT)
            else -> base
        }
    }
```

#### 7. `app/src/main/java/com/example/core/BacktestEngine.kt` (baris 183–187)
```kotlin
    val BACKTEST_VERIFIED_ENGINES: Set<String> = setOf(
        "APEX-Q V1", "STRAT-X V1", "PULSE-V V1", "SPECTRA-Z V1",
        "VORTEX-M V1", "CHRONO-F V1", "ENTROPY-K V1", "EMAX-17 V1"
    )
    val UNBACKTESTED_ENGINES: Set<String> = setOf("ZF-Core", "MACRO-X", "RELVAL-G")
```

---
*Akhir Laporan Audit GoldNote XAU v4.7*
