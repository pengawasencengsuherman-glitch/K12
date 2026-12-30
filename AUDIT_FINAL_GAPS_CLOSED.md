# Laporan Penutupan Celah Audit Final — GoldNote XAU (`percobaan-9`)

> **Sifat Audit:** *Strictly read-only* — tidak ada kode aplikasi, konfigurasi Gradle, maupun `firestore.rules` yang diubah.  
> **Dokumen Terkait:** `GOLDNOTE_XAU_AUDIT_REPORT.md` (laporan induk) · `AUDIT_COVERAGE_VERIFICATION.md` (verifikasi cakupan, CVE, & XML).  
> **Identitas Proyek:** GoldNote XAU v4.7 (`namespace = "com.example"`, `applicationId = "com.aistudio.zuhrixau.vkmqtz"`, `versionCode = 17`).

---

## Ringkasan Eksekutif

| # | Celah yang Ditutup | Status | Ringkasan Hasil Kunci |
|---|--------------------|--------|------------------------|
| 1 | 6 file `core/` helper sinyal | **SELESAI (DIBACA PENUH)** | Ditemukan *doc-code drift* di `BlueprintReference.kt`, inkonsistensi denominator Win Rate (`SignalRecapCalculator` vs `SignalFilterHelper`), filter makro basi berbasis *string matching* di `XauCommittee.kt`, dan anchor zona waktu `TODAY` berbeda (`Asia/Jakarta` vs `17:00 ET`). |
| 2 | 34 file UI `com.example.ui` + 14 file `com.example.aurum` | **SELESAI (DIBACA PENUH)** | Ditemukan **celah OOM baru** pada import CSV tanpa batas ukuran (`CalculatorScreen.kt:95`), duplikasi logika voting HAKIM di 2 komponen UI tanpa filter `"data makro usang"`, 3 ambang *stale-tick* berbeda (`5s`/`12s`/`20s`), dan duplikasi/divergensi aturan risiko & R-multiple di UI. |
| 3 | Inventaris 52 unit test (`307 @Test`) + 1 `androidTest` | **INVENTARIS SELESAI · EKSEKUSI DIBLOKIR OFFLINE** | Total aktual adalah **53 file `.kt` test** (52 di `src/test/` dengan 307 `@Test`, + 1 di `src/androidTest/`). `SignalFilterHelperTest.kt` tidak menangkap bug denominator WR. Gradle offline gagal karena dependensi test tidak ter-cache. |
| 4 | Resolusi transitif `okhttp`/`okio` vs CVE-2023-3635 | **SELESAI (DIJALANKAN)** | Deklarasi `okhttp = "4.10.0"`, tetapi **resolusi runtime aktual adalah `okhttp:4.12.0` dan `okio:3.12.0`** (debug & release) via `firebase-ai:18.1.0` → `ktor-client-okhttp:3.2.4`. CVE-2023-3635 **TERMITIGASI SAAT RUNTIME**. |
| 5 | Verifikasi `firestore.test.js` vs `firestore.rules` | **AUDIT STATIS SELESAI · EKSEKUSI DIBLOKIR** | Test `sig_2` secara empiris membuktikan **H-2** (SELL dengan bracket BUY lolos `assertSucceeds`). Test memakai `regime: 'TREND_CLEAN'` (tidak cocok enum `TRENDING`) dan `Date.now()` alih-alih `serverTimestamp()`. Eksekusi lokal terblokir (`@firebase/rules-unit-testing` belum terinstal, port emulator `8085` tidak aktif). |

### Temuan Baru Paling Penting
1. **[HIGH / DoS-OOM]** `app/src/main/java/com/example/ui/screens/CalculatorScreen.kt:95` — Import CSV OHLC memanggil `openInputStream(uri)?.bufferedReader()?.use { it.readText() }` **tanpa batas byte** (berbeda dengan `ControlScreen.kt:124` yang memakai `readBoundedUtf8(..., BackupSerializer.MAX_BACKUP_BYTES)`).
2. **[MEDIUM / Logic Drift]** `HakimShadowPanel.kt:64–87, 296–340` dan `LiveConfluenceCard.kt:156–183, 275–334` menduplikasi perakitan vote 11 mesin dan **tidak menerapkan filter `"data makro usang"`** milik `XauCommittee.kt:100, 103`, serta memakai heuristik palsu `isClosedBarRegime = snapshot.candlesM15.size >= 20`.
3. **[MEDIUM / Consistency]** 3 ambang *stale-tick* berbeda di lintas layer: `BlueprintReference.kt:18` (`>5 dtk`), `ZfCoreEngine.MAX_STALE_TICK_SEC` (`12.0 dtk`), dan UI (`LiveScreen.kt:658`, `LiveHeroCard.kt:98`, `ControlHealthAndBackupCards.kt:127`: **`20.0 dtk`**).
4. **[MEDIUM / Verification]** `firestore.test.js:157–163` (`sig_2`) meloloskan `direction: 'SELL'` dengan bracket BUY (`stopLoss: 2642.0 < entryPrice: 2650.5 < tp1Price: 2665.0`) via `assertSucceeds(...)` — konfirmasi langsung celah **H-2** di `firestore.rules`.
5. **[INFO / Koreksi M-5]** CVE-2023-3635 (`okio`) **termitigasi saat runtime** karena Gradle me-resolve `okhttp:4.12.0` dan `okio`/`okio-jvm:3.12.0` di kedua varian (debug & release). Risiko tersisa murni *declaration hygiene*.

---

## Bagian 1 — Audit Penuh 6 File `core/` Helper Sinyal

Seluruh 6 file telah dibaca penuh baris demi baris:

| File | Baris | Status | Peran Inti |
|------|-------|--------|------------|
| `app/src/main/java/com/example/core/XauCommittee.kt` | 304 | DIBACA PENUH | Agregasi vote komite multi-mesin & pencegahan double-vote varian V1/V2 |
| `app/src/main/java/com/example/core/SignalFilterHelper.kt` | 122 | DIBACA PENUH | Filter sinyal, agregasi statistik per regime (`computeRegimeStats`), metadata tab |
| `app/src/main/java/com/example/core/SignalRecapCalculator.kt` | 276 | DIBACA PENUH | Kalkulasi rekap harian/periode (`TODAY`), win rate, dan baris playbook |
| `app/src/main/java/com/example/core/LiveEngineRecap.kt` | 158 | DIBACA PENUH | Ranking Empirical-Bayes per mesin, validasi bracket, dan tier performa |
| `app/src/main/java/com/example/core/SignalCopyFormatter.kt` | 68 | DIBACA PENUH | Pemformatan teks salin sinyal dengan offset harga broker |
| `app/src/main/java/com/example/core/BlueprintReference.kt` | 33 | DIBACA PENUH | Teks referensi arsitektur & parameter *in-app blueprint* |

### 1.1 `BlueprintReference.kt` vs Kode Aktual (*Doc-Code Drift*)

| Bagian Blueprint | Klaim di `BlueprintReference.kt` | Nilai Aktual di Kode | Dampak |
|------------------|----------------------------------|----------------------|--------|
| Bab 2 (`:13`) | `Spread ≤ 0.15×ATR_M5` | `ZfCoreEngine.MAX_SPREAD_ATR_RATIO = 0.18` | Pengguna/auditor membaca ambang lebih ketat (15%) daripada eksekusi engine (18%). UI `LiveHeroCard.kt:167, 174` masih mewarnai hijau di `<= 15.0%`. |
| Bab 3 (`:14`) | `S_raw = V_ratio × |z_drift| tanpa clip()` | `ZfCoreEngine` melakukan clamp `vRatio` ke `[0.25, 4.0]` dan winsorize `S_raw` di `4.5 * max(P50, 0.35)` | Dokumentasi in-app bertentangan dengan perlindungan outlier aktual engine. |
| Bab 7 (`:18`) | `Cooldown 30–60 mnt` & `Stale-tick >5 dtk` | `ZfCoreEngine.MAX_STALE_TICK_SEC = 12.0` (fracture `15m`, 3-loss `45m`); UI memakai **`20.0 dtk`** | 3 sumber kebenaran berbeda untuk batas data usang (`5s` / `12s` / `20s`). |
| Bab 8 (`:19`) | `State Machine 6 status` | `SystemState` memiliki 6 nilai, tetapi `SignalStatus` memiliki **7 nilai** (`ACTIVE`, `EXECUTED`, `WIN`, `LOSS`, `BREAKEVEN`, `TIME_STOP`, `EXPIRED`) | Ambigu apakah yang dimaksud `SystemState` atau lifecycle sinyal. |

### 1.2 Temuan Teknis Penting pada 5 File Helper Lainnya

1. **Inkonsistensi Denominator Win Rate (`SignalRecapCalculator.kt:183–184` vs `SignalFilterHelper.kt:100`)**
   - `SignalRecapCalculator.kt:183–184`: menggunakan `wins / (wins + losses)` (*decisive only*, mengecualikan `BREAKEVEN` dan `TIME_STOP`).
   - `SignalFilterHelper.kt:100` (`computeRegimeStats`): menggunakan `wins / closed.size` (ikut menghitung `BREAKEVEN` dan `TIME_STOP`).
   - **Dampak:** Untuk dataset identik, persentase *Win Rate* di `RegimePerformanceCard` tampak lebih rendah dibandingkan `SignalRecapCard`.
2. **Coupling String Matching Rapuh (`XauCommittee.kt:100, 103`)**
   - Sinyal makro/relval basi difilter menggunakan `!it.summary.contains("data makro usang", ignoreCase = true)`, bukan properti boolean bertipe (mis. `isMacroStale`).
   - Perubahan redaksi atau lokalisasi teks summary akan diam-diam mematahkan filter perlindungan makro basi.
3. **Safeguard Positif Anti Double-Vote (`XauCommittee.kt:180–189` — `mergeVariantVotes`)**
   - Mencegah mesin V1 dan varian V2-nya memberikan suara ganda saat searah. Dua vote hanya ditampilkan apabila keduanya berkonflik agar ketidaksepakatan tetap terlihat jelas.
4. **Clamp Offset Harga Broker (`SignalCopyFormatter.kt:12, 45`)**
   - Memaksa `brokerPriceOffsetUsd` ke rentang `[-5.0, 5.0]` — konsisten dengan `SettingsStore`, tetapi berkonflik dengan batas `[-50, 50]` di `CloudSyncModels` / `firestore.rules`.
5. **Rumus Ranking & Validasi Bracket (`LiveEngineRecap.kt:94–156`)**
   - Skor ranking Empirical-Bayes: `netR / (totalAll + 10.0)`.
   - `expectancyR = netR / totalAll`, `winRatePct = wins / totalDecisive`.
   - `isValidBracket`: memverifikasi harga `> 100.0`, jarak SL/TP `>= 0.5`, serta urutan harga valid untuk `BUY` maupun `SELL`.
   - Klasifikasi tier:
     - `MENUNGGU`: `totalAll <= 0`
     - `KALIBRASI`: `totalDecisive < 3`
     - `UNGGUL`: `netR > 0 && wr >= 48%`
     - `SEHAT`: `netR >= 0`
     - `WASPADA`: `netR < 0`
6. **Anchor Waktu & Konstanta Legacy (`SignalRecapCalculator.kt:72, 87, 154, 193`)**
   - `LEGACY_BE_FIX_EPOCH_MS = 1_798_526_400_000L` (`2026-12-29T06:40:00Z`).
   - Baris `:193`: mengecualikan `V2H1|` dari `playbookRows`.
   - Baris `:87`: filter `TODAY` menggunakan anchor zona waktu **`Asia/Jakarta` (WIB)**, sedangkan rollover harian `SettingsStore` memakai **`America/New_York` (17:00 ET)**. Ini dapat menyebabkan inkonsistensi batas "hari ini" antara rekap sinyal dan batas drawdown harian.

---

## Bagian 2 — Audit Penuh UI Layer (`com.example.ui` & `com.example.aurum`)

Inventaris aktual repositori (terverifikasi scan):
- **`com.example.ui`**: **35 file `.kt`** (1 ViewModel `ZuhriViewModel.kt` + **34 file presentasi/theme** — seluruh 34 file dibaca penuh).
- **`com.example.aurum`**: **19 file `.kt`** (**14 file UI/data/domain** dibaca penuh pada tahap ini; 5 file non-presentasi di luar cakupan tahap ini dicatat eksplisit pada tabel di bawah).

### 2.1 Temuan Logika Sinyal, Risiko & Validasi Tersembunyi di UI Layer

| Severity | File & Baris | Temuan | Dampak / Risiko |
|----------|--------------|--------|-----------------|
| **HIGH** | `ui/screens/CalculatorScreen.kt:95` | `context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }` **tanpa batas ukuran byte** pada import CSV OHLC (berbeda dengan `ControlScreen.kt:124` yang memakai `readBoundedUtf8(exportContext, uri, BackupSerializer.MAX_BACKUP_BYTES)`). | Risiko **OutOfMemoryError (OOM)** / crash aplikasi saat pengguna memilih file CSV besar. |
| **MEDIUM** | `ui/screens/engine/HakimShadowPanel.kt:64–87, 296–340` (`buildHakimVotes`) & `ui/screens/live/LiveConfluenceCard.kt:156–183, 275–334` | Keduanya **menduplikasi perakitan vote 11 mesin** untuk `HakimShadowFilter.evaluate(...)` langsung di Compose UI, **tanpa** filter `"data makro usang"` dari `XauCommittee.kt:100, 103`, dan memakai heuristik palsu `isClosedBarRegime = snapshot.candlesM15.size >= 20` (tidak memeriksa penutupan bar M15 aktual). `HakimShadowPanel` menghitung `effectiveCost = baseCost * 2.0` & fallback `slDistance = atrM15 * 1.5`; `LiveConfluenceCard` tidak memakai toggle 2× serta menghitung ulang `buyVotes/sellVotes/neutralVotes` di UI. | Potensi divergensi angka voting dan hasil filter HAKIM antara panel UI (`LiveConfluenceCard` / `HakimShadowPanel`) dan `snapshot.confluence` dari engine. |
| **MEDIUM** | `ui/screens/LiveScreen.kt:658`, `ui/screens/live/LiveHeroCard.kt:98`, `ui/screens/control/ControlHealthAndBackupCards.kt:127` | Hardcoded ambang *stale-tick* **`20.0 dtk`** di UI layer. | Tidak sinkron dengan `ZfCoreEngine.MAX_STALE_TICK_SEC` (`12.0 dtk`) maupun `BlueprintReference.kt:18` (`> 5 dtk`). |
| **MEDIUM** | `ui/screens/CalculatorScreen.kt:114–117, 134–148, 184` | Fallback harga `2900.0`; default `liveSlDist = maxOf(atrM15 * 1.2, 4.0)` (`:116`), tetapi tombol reset memakai floor berbeda **`3.5`** (`:184`); UI memotong risiko langsung (`cappedRisk = min(rawRisk, snapshot.stress.tier.riskCapPct)`, `:140`); fallback kontrak mini `10.0` vs `100.0` (`:144`), scaling komisi (`:145`), offset spread (`:147–148`), fallback MC `mcRrText="1.65"`, `mcCostText="0.08"` (`:135–136`). | Aturan bisnis kalkulasi lot & risiko tersebar di Composable dan tidak konsisten antara default vs tombol reset. |
| **MEDIUM** | `ui/screens/calculator/MonteCarloLabCard.kt:82–88` | Fallback hardcoded `wr=44.0`, `avgR=1.65`, `cost=0.08`, `iters=1000`, dan **`risk = cappedRisk.coerceAtLeast(0.1)`**. | Memaksa risiko simulasi minimum `0.1%` meskipun `stress.tier` berada di status **`FRACTURE` (`0.00%`)**. |
| **LOW** | `ui/screens/live/LiveHeroCard.kt:167, 174` | Indikator warna spread hijau bila `spreadPctAtr <= 15.0`. | Mengikuti Blueprint Bab 2 (15%), berbeda dari toleransi engine `MAX_SPREAD_ATR_RATIO = 0.18` (18%). |
| **LOW** | `ui/screens/live/LiveVerdictAndSignalCards.kt:174, 184–196, 451, 734` | Clamp `brokerPriceOffsetUsd` ke `[-5, 5]`; menghitung `bePrice`, `floatingR`, `entryDriftUsd`, `adverseSlippageAtr`, dan `showDriftWarn` (`>= 0.35`) di UI; baris `:451` & `:734` menampilkan label tombol memakai `brokerPriceOffsetUsd` **mentah** (belum di-clamp `off`). | Nilai yang tertera di label tombol bisa tidak cocok dengan harga offset yang benar-benar disalin/dieksekusi bila nilai tersimpan di luar `[-5, 5]`. |
| **LOW** | `ui/screens/signals/SignalHistoryCard.kt:89, 234–245` | Clamp `brokerPriceOffsetUsd` `[-5, 5]`; hardcode R-multiple manual: `WIN -> signal.netRr`, `BE -> 0.0`, `LOSS -> -1.0`, `TIME_STOP -> -0.15`. | Menduplikasi asumsi R-multiple hasil trade di UI (pola sama dengan `ContextualLearningEngine.kt:184–193`). |
| **LOW** | `ui/screens/ControlScreen.kt:147–155`, `ControlOperationsCard.kt:282–287, 359`, `ControlCommonComponents.kt:168–172`, `ControlRiskAndCalendarCards.kt:92, 101` | Menghitung `dailyDdPct`/`weeklyDdPct`/`monthlyDdPct` & `usedRatio` (`0.5`/`0.9`) di UI; preset broker hardcoded (`ECN_RAW: $7, slip $0.20`, `STANDARD: $0, slip $0.35`); clamp `brokerPriceOffsetUsd` `[-5, 5]`; tombol cooldown `30`/`60` mnt. | Logika kalkulasi drawdown dan preset biaya broker berada di komponen presentasi. |
| **LOW** | `ui/components/H1CoreComponents.kt:190, 217–219, 242–244` | `H1CoreVerdictCard` memanggil `QuickLotCalculator.compute(...)` langsung di UI; ambang warna ADX `>= 30.0` (vs `EmaxShadowCard` `>= 20.0`, beda mesin). | Logika sizing dipicu di layer render; perbedaan ambang ADX perlu label yang jelas agar tidak membingungkan. |
| **LOW** | `ui/components/Charts.kt:83–88, 599–605` vs `aurum/ui/components/AurumComponents.kt:463` | `Charts.kt` menghitung ulang VWAP/EMA20 pada `candles` ter-align dan menggambar garis *ruin* MC di **`90.0` (`-10%`)**. Sementara `AurumComponents.kt:463` (`MonteCarloFanChart`) menggambar garis *ruin* di **`75f` (`-25%`)**. | Inkonsistensi visual definisi *ruin threshold* antara tab utama (`-10%`) dan modul Aurum (`-25%`). |
| **LOW** | `aurum/ui/screens/lab/RiskCalculatorTab.kt:247, 280–327` | Slider `riskPct 0.25..2.5%` (lebih sempit dari `PositionRiskCalculator 0.1..5.0%`), `SL 1..30`, `RR 1.0..5.0`, `cost 0.1..2.0`, validasi ekuitas `< 10.0`. | Batas input risiko UI Aurum berbeda dari kalkulator domain/utama. |
| **LOW** | `aurum/ui/screens/lab/MonteCarloTab.kt:123, 272–340` | Aturan bisnis di UI: menonaktifkan chip `Data Asli Vault` saat `vaultClosedCount < 10` (`:123`); slider WR `25..70%`, avgWinR `1..4R`, risk `0.25..2.0%`, slippage `1..3×`, topN `{0,5,10}`. | Pembatasan fitur berbasis jumlah sampel ter-embed langsung di Composable. |
| **LOW** | `aurum/ui/screens/HomeScreen.kt:223–235, 597` | Merakit status 4-gerbang pra-eksekusi (`TUNDA ENTRY` / `SIAP EKSEKUSI` / `SELEKTIF • WASPADA`) di UI dari snapshot; melabeli risiko `<= 1.0` "Zona bertahan" vs "Agresif (>1%)". | Klasifikasi kesiapan eksekusi tidak sepenuhnya berasal dari model domain tunggal. |
| **LOW** | `aurum/domain/GrowthLoopEngine.kt:132, 209, 310` | Rollover hari di **`Asia/Jakarta` (WIB)** (berbeda dengan `SettingsStore` `17:00 ET`); `slippageRatio >= 1.8` memicu **`HALT`**. | Potensi ketidakcocokan tanggal hari perdagangan antara Aurum dan modul utama GoldNote. |
| **LOW** | `aurum/domain/ContextualLearningEngine.kt:55–56, 156–164, 184–193` | Bayesian prior `8.0`, min trades `5`, weight clamp `[0.40, 1.50]`, fallback R-multiple `WIN->netRr, LOSS->-1.0, TIME_STOP->-0.15, else->0.0`. | Menggunakan hardcoded R-multiple fallback identik dengan `SignalHistoryCard`. |
| **INFO** | `ui/screens/control/LiveReadinessChecklistCard.kt:49` | `SharedPreferences` biasa (`goldnote_live_readiness_prefs`). | Wajar untuk boolean checklist UI non-sensitif. |

### 2.2 Tabel Klasifikasi Per File — `com.example.ui` (34 File Presentasi/Theme + 1 ViewModel)

| File | Baris | Status Baca | Klasifikasi |
|------|-------|-------------|-------------|
| `ui/LiveScreen.kt` | 795 | DIBACA PENUH | Ada logika UI (`stale-tick 20.0s`) |
| `ui/SignalsScreen.kt` | 491 | DIBACA PENUH | Murni presentasi (delegasi ke `SignalRecapCalculator`/`SignalFilterHelper`) |
| `ui/EngineScreen.kt` | 404 | DIBACA PENUH | Murni presentasi (wrapper tab + `BestEngineHighlightCard`) |
| `ui/BlueprintSheet.kt` | 442 | DIBACA PENUH | Murni presentasi |
| `ui/ForensicDiagnosticsCard.kt` | 428 | DIBACA PENUH | Murni presentasi |
| `ui/LiveEngineLeaderboardCard.kt` | 322 | DIBACA PENUH | Murni presentasi |
| `ui/SignalRecapCard.kt` | 498 | DIBACA PENUH | Murni presentasi |
| `ui/CalculatorScreen.kt` | 339 | DIBACA PENUH | Ada logika risiko/lot & **import CSV tanpa batas byte** |
| `ui/ControlScreen.kt` | 428 | DIBACA PENUH | Ada kalkulasi DD% & `usedRatio` (`readBoundedUtf8` sudah benar di `:124`) |
| `ui/live/LiveConfluenceCard.kt` | 782 | DIBACA PENUH | Ada duplikasi voting HAKIM & hitung ulang vote strip tanpa filter makro basi |
| `ui/live/LiveHeroCard.kt` | 308 | DIBACA PENUH | Ada ambang `stale-tick 20.0s` & warna spread `<= 15.0%` |
| `ui/live/LiveMacroAndNewsCard.kt` | 116 | DIBACA PENUH | Murni presentasi |
| `ui/live/LiveVerdictAndSignalCards.kt` | 840 | DIBACA PENUH | Ada clamp offset `[-5,5]`, `bePrice`/`floatingR`/`drift`, bug label mentah |
| `ui/live/RegimeHistoryCard.kt` | 123 | DIBACA PENUH | Murni presentasi |
| `ui/signals/RegimePerformanceCard.kt` | 147 | DIBACA PENUH | Murni presentasi (menampilkan hasil `computeRegimeStats`) |
| `ui/signals/SignalPlaybookAndChips.kt` | 138 | DIBACA PENUH | Murni presentasi |
| `ui/signals/SignalHistoryCard.kt` | 493 | DIBACA PENUH | Ada clamp offset `[-5,5]` & hardcode R-multiple manual |
| `ui/engine/EngineCoreCards.kt` | 512 | DIBACA PENUH | Murni presentasi |
| `ui/engine/HakimShadowPanel.kt` | 341 | DIBACA PENUH | Ada duplikasi `buildHakimVotes` tanpa filter makro basi & toggle `2×` cost |
| `ui/engine/ResearchAndShadowCards.kt` | 550 | DIBACA PENUH | Murni presentasi |
| `ui/calculator/BacktestLabCard.kt` | 657 | DIBACA PENUH | Murni presentasi / kontrol parameter delegasi |
| `ui/calculator/LotAndResonanceCards.kt` | 275 | DIBACA PENUH | Murni presentasi / wrapper input |
| `ui/calculator/MonteCarloLabCard.kt` | 164 | DIBACA PENUH | Ada fallback MC & `risk.coerceAtLeast(0.1)` |
| `ui/control/ControlCommonComponents.kt` | 360 | DIBACA PENUH | Ada clamp offset `[-5,5]` & helper DD/usedRatio |
| `ui/control/ControlHealthAndBackupCards.kt` | 441 | DIBACA PENUH | Ada ambang `stale-tick 20.0s` |
| `ui/control/ControlOperationsCard.kt` | 370 | DIBACA PENUH | Ada preset broker hardcoded & tombol cooldown `30`/`60` mnt |
| `ui/control/ControlRiskAndCalendarCards.kt` | 200 | DIBACA PENUH | Ada helper/threshold risiko & rollover tampilan |
| `ui/control/LiveReadinessChecklistCard.kt` | 212 | DIBACA PENUH | Murni presentasi + `SharedPreferences` checklist UI |
| `ui/components/Charts.kt` | 638 | DIBACA PENUH | Hitung ulang VWAP/EMA20 + garis ruin MC `-10%` (`90.0`) |
| `ui/components/H1CoreComponents.kt` | 532 | DIBACA PENUH | Panggil `QuickLotCalculator.compute(...)` & warna ADX `>= 30.0` |
| `ui/components/TerminalComponents.kt` | 208 | DIBACA PENUH | Murni presentasi |
| `ui/theme/Color.kt` | 35 | DIBACA PENUH | Murni theme |
| `ui/theme/Theme.kt` | 59 | DIBACA PENUH | Murni theme |
| `ui/theme/Type.kt` | 110 | DIBACA PENUH | Murni theme |
| `ui/ZuhriViewModel.kt` | — | Diaudit di laporan induk | ViewModel (bukan file presentasi) |

### 2.3 Tabel Klasifikasi Per File — `com.example.aurum` (19 File Total)

| File | Baris | Status Baca | Klasifikasi |
|------|-------|-------------|-------------|
| `aurum/data/Models.kt` | 93 | DIBACA PENUH | Model data murni |
| `aurum/data/XauGuideRepository.kt` | 471 | DIBACA PENUH | Konten edukasi statis |
| `aurum/data/local/AurumDao.kt` | 44 | DIBACA PENUH | Interface Room DAO murni |
| `aurum/domain/ContextualLearningEngine.kt` | 214 | DIBACA PENUH | Domain: Bayesian prior `8.0`, fallback R-multiple manual |
| `aurum/domain/GrowthLoopEngine.kt` | 326 | DIBACA PENUH | Domain: rollover `Asia/Jakarta`, `slippageRatio >= 1.8 -> HALT` |
| `aurum/ui/components/AurumComponents.kt` | 586 | DIBACA PENUH | Murni presentasi + garis ruin MC `-25%` (`75f`) |
| `aurum/ui/screens/EnginesScreen.kt` | 475 | DIBACA PENUH | Murni presentasi |
| `aurum/ui/screens/HomeScreen.kt` | 931 | DIBACA PENUH | Ada perakitan status 4-gerbang pra-eksekusi & label zona risiko |
| `aurum/ui/screens/LabScreen.kt` | 120 | DIBACA PENUH | Murni presentasi (container tab) |
| `aurum/ui/screens/ModelsScreen.kt` | 555 | DIBACA PENUH | Murni presentasi |
| `aurum/ui/screens/lab/RiskCalculatorTab.kt` | 385 | DIBACA PENUH | Ada batas slider risiko berbeda (`0.25..2.5%`) & validasi ekuitas `< 10.0` |
| `aurum/ui/screens/lab/MonteCarloTab.kt` | 526 | DIBACA PENUH | Ada gate UI `vaultClosedCount < 10` & batas slider MC |
| `aurum/ui/screens/lab/AuditKillSwitchTab.kt` | 397 | DIBACA PENUH | Murni delegasi ke `KillSwitchEvaluator` |
| `aurum/ui/theme/AurumTokens.kt` | 54 | DIBACA PENUH | Murni theme |
| `aurum/data/local/AurumDatabase.kt` | — | Di luar batch presentasi | Database Room (bukan UI presentasi) |
| `aurum/data/local/AurumEntities.kt` | — | Di luar batch presentasi | Entity Room (bukan UI presentasi) |
| `aurum/data/local/LocalWorkspaceRepository.kt` | — | Di luar batch presentasi | Repository lokal (bukan UI presentasi) |
| `aurum/domain/QuantEngines.kt` | — | Di luar batch presentasi | Engine domain (bukan UI presentasi) |
| `aurum/ui/AurumViewModel.kt` | — | Di luar batch presentasi | ViewModel (bukan UI presentasi) |

---

## Bagian 3 — Ringkasan 52 Unit/Robolectric Test (`307 @Test`) + 1 `androidTest`

### 3.1 Klarifikasi Hitungan
- `app/src/test/**/*.kt`: **52 file** dengan total **307 fungsi `@Test`** (terverifikasi scan Python).
- `app/src/androidTest/**/*.kt`: **1 file** (`ExampleInstrumentedTest.kt`).
- **Total file `.kt` pengujian di repositori: 53 file** (sesuai angka yang disebut pengguna).

### 3.2 Daftar Lengkap 52 File Unit/Robolectric Test

**Kelompok A (25 file — 167 `@Test`):**

| File (`app/src/test/java/com/example/...`) | `@Test` | Fokus Utama |
|---------------------------------------------|---------|-------------|
| `AdversarialAuditRegressionTest.kt` | 11 | Regresi audit adversarial |
| `ApexAndConfluenceTest.kt` | 2 | Engine Apex & konfluensi |
| `AuditFixesAndVortexTest.kt` | 9 | Perbaikan audit & VortexMicroEngine |
| `BasisCalibratorTest.kt` | 4 | Kalibrasi basis harga |
| `CalibrationV42Test.kt` | 5 | Kalibrasi versi v4.2 |
| `CloudAiAndPerfTest.kt` | 4 | Integrasi Cloud AI & performa |
| `EmaAdxRsiEngineTest.kt` | 7 | Engine EMA/ADX/RSI |
| `EndToEndHardeningTest.kt` | 5 | Pengujian hardening end-to-end |
| `ExampleRobolectricTest.kt` | 1 | Smoke test Robolectric |
| `ExampleUnitTest.kt` | 1 | Unit test template |
| `Fase1AuditRegressionTest.kt` | 20 | Regresi audit Fase 1 |
| `Fase2DataQualityGapTest.kt` | 7 | Kualitas & gap data Fase 2 |
| `Fase2DataQualityRegressionTest.kt` | 10 | Regresi kualitas data Fase 2 |
| `Fase3SignalLogicAuditTest.kt` | 8 | Audit logika sinyal Fase 3 |
| `Fase4RiskAuditTest.kt` | 7 | Audit manajemen risiko Fase 4 |
| `Fase5BacktestAuditTest.kt` | 7 | Audit BacktestEngine Fase 5 |
| `Fase6SecurityAndCloudAuditTest.kt` | 3 | Audit keamanan & cloud Fase 6 |
| `Fase7AurumAndUiAuditTest.kt` | 5 | Audit modul Aurum & UI Fase 7 |
| `FinalAuditParityTest.kt` | 15 | Paritas audit final |
| `FreeMarketParserAndBacktestTest.kt` | 5 | Parser FreeMarketClient & backtest |
| `HakimShadowFilterTest.kt` | 7 | Filter shadow HAKIM |
| `HybridAuditPatchTest.kt` | 9 | Patch audit hybrid |
| `LiveEngineRecapTest.kt` | 6 | Rekap performa live per mesin |
| `LiveReadinessSweepTest.kt` | 5 | Sweep kesiapan live |
| `LongevityAndAccuracyTest.kt` | 4 | Stabilitas jangka panjang & akurasi |

**Kelompok B (27 file — 140 `@Test`):**

| File (`app/src/test/java/com/example/...`) | `@Test` | Fokus Utama |
|---------------------------------------------|---------|-------------|
| `NineEngineCalibrationTest.kt` | 4 | Kalibrasi 9 engine |
| `P0FixesAndDecaConfluenceTest.kt` | 3 | Perbaikan P0 & DecaConfluence |
| `SecurityAndQuantAuditTest.kt` | 14 | Audit keamanan & quant |
| `SignalEngineUpgradeV45Test.kt` | 5 | Upgrade signal engine v4.5 |
| `SpectraQuantEngineTest.kt` | 4 | Engine SpectraQuant |
| `StratStructEngineTest.kt` | 3 | Engine StratStruct |
| `V36UpgradesTest.kt` | 6 | Upgrade v3.6 |
| `V38UpgradesTest.kt` | 3 | Upgrade v3.8 |
| `V39RecapTest.kt` | 3 | Rekap v3.9 |
| `V40UpgradeTest.kt` | 5 | Upgrade v4.0 |
| `V41UpgradeTest.kt` | 3 | Upgrade v4.1 |
| `XauCommitteeTest.kt` | 6 | Komite voting XAU |
| `ZfCoreEngineTest.kt` | 13 | Engine inti ZF Core |
| `core/AcademicQuantEnginesTest.kt` | 3 | Engine quant akademik |
| `core/All17EnginesForensicScriptTest.kt` | 3 | Skrip forensik 17 engine |
| `core/AuditGapExitAndParityRegressionTest.kt` | 3 | Regresi exit & paritas gap audit |
| `core/CorrelationAndBeAuditTest.kt` | 1 | Audit korelasi & breakeven |
| `core/EntropyKalmanEngineTest.kt` | 4 | Engine Entropy/Kalman |
| `core/H1CoreAndWalkForwardTest.kt` | 9 | H1Core & walk-forward test |
| `core/OrthogonalQuantEnginesTest.kt` | 5 | Engine quant ortogonal |
| `core/ParityAndImporterTest.kt` | 5 | Paritas & importer CSV OHLC |
| `core/QuantAuditRegressionTest.kt` | 8 | Regresi audit quant |
| `core/QuantForensicsAndGateTest.kt` | 5 | Forensik quant & gate |
| `core/QuickLotAndSessionRecapTest.kt` | 4 | QuickLotCalculator & rekap sesi |
| `core/SignalFilterHelperTest.kt` | 5 | Filter sinyal, tab, & regime stats |
| `core/TenEngineDeepAuditTest.kt` | 9 | Audit mendalam 10 engine |
| `data/ZuhriHelpersAndNotesTest.kt` | 4 | Helper repositori & journal notes |

**Total Terverifikasi:** `167 + 140 = 307` fungsi `@Test` pada 52 file unit/Robolectric test (+ 1 file `app/src/androidTest/java/com/example/ExampleInstrumentedTest.kt`).

### 3.3 Temuan Baca Penuh `SignalFilterHelperTest.kt` (193 baris)
- `navTabs_includeMainPanduanTabWithShortLabels` (`:155–162`): memverifikasi `NavTab.entries.size == 6`, label `Panduan`, dan label `Hitung` untuk `NavTab.CALC`, **tetapi tidak memverifikasi** bahwa route/tab `CALC` benar-benar terhubung ke `CalculatorScreen` di `MainActivity`.
- `regimeFilterAndStats_filterAndAggregatePerMarketRegime` (`:165–191`): hanya menguji outcome `WIN` dan `LOSS` (0 kasus `BREAKEVEN` maupun `TIME_STOP`), sehingga **tidak menangkap** bug inkonsistensi denominator Win Rate (`wins / closed.size` di `SignalFilterHelper.kt:100` vs `wins / (wins + losses)` di `SignalRecapCalculator.kt:183–184`).

### 3.4 Status Eksekusi Unit Test (Blocker Container Offline)
Eksekusi langsung dicoba dua kali di lingkungan offline container dan **TIDAK DAPAT DISELESAIKAN**:
1. `./gradlew :app:testDebugUnitTest --offline`: gagal akibat error serialisasi *configuration cache* (`KspAATask`) dan artefak offline tidak tersedia (`Could not resolve androidx.compose.ui:ui-test-junit4:1.11.4`).
2. `./gradlew :app:testDebugUnitTest --no-configuration-cache --offline`: gagal akibat `No cached version of org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0 available for offline mode` beserta 9 error resolusi dependensi test serupa.

> **Status Kejujuran Pengujian:** Tidak ada unit test yang diklaim lulus/gagal secara runtime pada sesi ini. Untuk menjalankan penuh di lingkungan dengan akses jaringan:
> ```bash
> ./gradlew :app:testDebugUnitTest
> ```

---

## Bagian 4 — Resolusi Transitif `okhttp` / `okio` vs CVE-2023-3635 (Koreksi Resmi **M-5**)

Hasil aktual eksekusi `./gradlew :app:dependencyInsight` pada `debugRuntimeClasspath` dan `releaseRuntimeClasspath`:

| Artefak | Deklarasi (`gradle/libs.versions.toml`) | Versi Resolusi Aktual (Debug & Release) | Jalur Upgrade / Resolusi Konflik |
|---------|------------------------------------------|-----------------------------------------|----------------------------------|
| `com.squareup.okhttp3:okhttp` | `4.10.0` (baris `:33`) | **`4.12.0`** | Di-upgrade lewat `okhttp-sse:4.12.0` ← `ktor-client-okhttp-jvm:3.2.4` ← `ktor-client-okhttp:3.2.4` ← `firebase-ai:18.1.0` |
| `com.squareup.okio:okio` & `okio-jvm` | *(transitif)* | **`3.12.0`** | Resolusi konflik dari `3.12.0`, `3.9.0`, `3.6.0` (`okhttp:4.12.0`), `3.4.0` (`datastore`/`grpc-okhttp`), serta *debug-only* `2.2.2` (`leakcanary:shark:2.14`) |

### Versi Kunci Lain dari Pohon Resolusi Aktual
- `firebase-ai`: `18.1.0`
- `firebase-firestore`: `27.1.0`
- `firebase-auth`: `25.0.0`
- `firebase-common`: `23.0.0`
- `firebase-appcheck` / `firebase-appcheck-debug` / `firebase-appcheck-recaptcha`: `20.0.0`
- `io.grpc:grpc-okhttp`: `1.84.0`
- `io.ktor:ktor-client-okhttp-jvm`: `3.2.4`

### Verdict **CVE-2023-3635** (*Okio GzipSource DoS*)
- **Status:** **TERMITIGASI SAAT RUNTIME** (`okio:3.12.0` jauh di atas versi perbaikan `3.4.0`).
- **Risiko Tersisa:** Hanya *declaration hygiene*. Jika di masa depan `firebase-ai` dihapus atau di-downgrade, Gradle dapat jatuh kembali ke deklarasi eksplisit `okhttp:4.10.0` (`okio:3.0.0`).
- **Rekomendasi:** Naikkan `okhttp = "4.12.0"` di `gradle/libs.versions.toml:33` agar batas minimum eksplisit selaras dengan runtime.

---

## Bagian 5 — Verifikasi Statis `firestore.test.js` (234 Baris) vs `firestore.rules`

### 5.1 Status Eksekusi Emulator
- Tooling tersedia: `node v22.24.0`, `npm`, `firebase`, `java`.
- **Blocker eksekusi:** paket `node_modules/@firebase/rules-unit-testing` belum terinstal dan port emulator Firestore `8085` tidak aktif (port yang aktif hanya `8080`, `30300`, `8000`).
- **Perintah yang dapat dijalankan pengguna secara lokal:**
  ```bash
  npm install -D @firebase/rules-unit-testing && firebase emulators:exec --only firestore "node --test firestore.test.js"
  ```

### 5.2 Audit 6 Test Case (`it(...)`) terhadap `firestore.rules`

| # | Test Case di `firestore.test.js` | Baris | Kesesuaian dengan `firestore.rules` | Temuan |
|---|----------------------------------|-------|--------------------------------------|--------|
| 1 | `denies unauthenticated access` | `:112–119` | Cocok | — |
| 2 | `denies cross-user reads and writes` | `:121–132` | Cocok | — |
| 3 | `allows owner profile create, partial update, rejects immutable mutation/listing` | `:134–152` | Cocok | — |
| 4 | `allows owner signal CRUD...` | `:154–200` | **Mengungkap cacat validasi rules** | **(a)** `sig_2` (`:157–163`) memakai `direction: 'SELL'` dengan bracket **BUY** (`stopLoss: 2642.0 < entryPrice: 2650.5 < tp1Price: 2665.0`) dan memanggil **`assertSucceeds(...)`** → konfirmasi empiris temuan **H-2** (tidak ada validasi urutan logis harga SL/entry/TP).<br>**(b)** `validSignal` (`:44`) memakai `regime: 'TREND_CLEAN'`, padahal enum Kotlin `MarketRegime` memakai `TRENDING`.<br>**(c)** Baris `:18, :29, :53, :77, :140, :167, :205` mengirim `Date.now() - 5000`/`- 1000` alih-alih `serverTimestamp()`, dan lolos karena `isValidTimestamp` hanya memeriksa `ts <= request.time` (**M-1**). |
| 5 | `validates settings and AI insight documents` | `:202–225` | Cocok | — |
| 6 | `verifies configured single database id matches app config` | `:227–232` | Cocok | Database ID selaras dengan `firebase.json` (`ai-studio-android-14-e35f2b26-0800-4ce8-b1f5-732aa8ccc3fc`). |

### 5.3 Celah Skenario yang Belum Diuji di `firestore.test.js`
1. Penghapusan dokumen `users/{uid}` yang menyisakan subcollection yatim (**M-2**).
2. Status `'CANCELLED'` pada sinyal (**H-2**).
3. Penolakan eksplisit bracket BUY/SELL yang terbalik (**H-2**).
4. Validasi batas nilai drift terhadap `CloudSyncModels` (`commissionRtPerLot = 250`, `baseRiskPct = 7.0`, `pollingIntervalSec = 1`).
5. Pengujian batas panjang ID pada `isValidId` (`128` karakter).

---

## Bagian 6 — Rekomendasi Prioritas dari Celah yang Baru Ditutup

| Prioritas | Tindakan Spesifik | Lokasi |
|-----------|-------------------|--------|
| **P0** | Terapkan `readBoundedUtf8(...)` (sama seperti `ControlScreen.kt:124`) pada import CSV OHLC untuk mencegah OOM. | `ui/screens/CalculatorScreen.kt:95` |
| **P1** | Tambahkan validasi urutan harga BUY/SELL, samakan enum `regime`, dan gunakan `request.time` ketat di `firestore.rules`; perbaiki `sig_2` di `firestore.test.js` menjadi `assertFails`. | `firestore.rules`, `firestore.test.js:44, 157–163` |
| **P1** | Satukan sumber kebenaran voting komite & HAKIM di `core/`/`ViewModel` (termasuk status boolean `isMacroStale` alih-alih string matching dan status penutupan bar M15 riil). | `XauCommittee.kt:100, 103`, `HakimShadowPanel.kt`, `LiveConfluenceCard.kt` |
| **P1** | Satukan konstanta ambang *stale-tick* (`5s` / `12s` / `20s`), spread hijau (`15%` vs `18%`), zona waktu rollover (`Asia/Jakarta` vs `America/New_York`), serta garis ruin MC (`-10%` vs `-25%`). | `BlueprintReference.kt`, `LiveScreen.kt`, `LiveHeroCard.kt`, `ControlHealthAndBackupCards.kt`, `SignalRecapCalculator.kt`, `GrowthLoopEngine.kt`, `Charts.kt`, `AurumComponents.kt` |
| **P2** | Samakan denominator Win Rate (`wins / (wins + losses)` vs `wins / closed.size`) dan tambahkan kasus `BREAKEVEN`/`TIME_STOP` di `SignalFilterHelperTest.kt`. | `SignalFilterHelper.kt:100`, `SignalFilterHelperTest.kt:165–191` |
| **P2** | Perbaiki fallback `MonteCarloLabCard.kt` (`coerceAtLeast(0.1)`) agar menghormati `FRACTURE` `0.00%`, samakan floor SL reset di `CalculatorScreen.kt` (`4.0` vs `3.5`), dan gunakan nilai clamped `off` untuk label tombol `LiveVerdictAndSignalCards.kt:451, 734`. | `MonteCarloLabCard.kt:82–88`, `CalculatorScreen.kt:116, 184`, `LiveVerdictAndSignalCards.kt:451, 734` |
| **P2** | Naikkan deklarasi `okhttp = "4.12.0"` untuk menjaga *declaration hygiene* CVE-2023-3635. | `gradle/libs.versions.toml:33` |
