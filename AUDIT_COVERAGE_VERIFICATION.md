# Verifikasi Cakupan Audit, Pembacaan Sisa File, CVE Dependency & Audit XML — GoldNote XAU

| Atribut | Nilai |
| --- | --- |
| **Proyek** | GoldNote XAU (`versionName = "4.7"`, `versionCode = 17`, `applicationId = "com.aistudio.zuhrixau.vkmqtz"`, `namespace = "com.example"`) |
| **Dokumen Pendamping** | `GOLDNOTE_XAU_AUDIT_REPORT.md` (laporan audit awal) |
| **Mode** | Read-only (tidak ada perubahan source code aplikasi) |
| **Cakupan Verifikasi Tambahan** | (1) Pembacaan penuh sisa `AcademicQuantEngines.kt` (baris 1132–1266) & `BacktestEngine.kt` (baris 921–1459); (2) Verifikasi ulang seluruh temuan `C-1`, `H-1..H-4`, `M-1..M-8`, `L-1..L-11` terhadap baris kode aktual; (3) Audit CVE semua entri di `gradle/libs.versions.toml`; (4) Audit baris-per-baris seluruh file XML; (5) Tabel Cakupan Audit menyeluruh. |

---

## 1. Pembacaan Penuh Sisa File yang Sebelumnya Terpotong

### 1.1 `app/src/main/java/com/example/core/AcademicQuantEngines.kt` (Baris 1132–1266 dari 1266 — **DIBACA PENUH**)

| Fungsi / Blok | Baris | Temuan & Evaluasi Teknis |
| --- | --- | --- |
| `computeTStat(returns)` | 1134–1141 | Aman secara numerik: menolak `n < 2`, `varR <= 1e-12`, dan `!varR.isFinite()`. |
| `simulateFromEntry(...)` | 1143–1264 | **Positif**: memodelkan half-spread Bid/Ask dinamis pada entry (`1170`) dan exit (`1207, 1220, 1262`), *NY rollover blackout* `baseSpread * 2.5` (`1166–1168, 1204–1206, 1214–1216, 1259–1261`), swap *triple Wednesday* (`1211`), `GAP_EXIT` (`1202–1209`) / `GAP_OPEN_EXIT` (`1219–1222`), prioritas **SL-first** (`1227–1228` BUY, `1244–1245` SELL sebelum cek TP), BE-at-1R (`1231–1234, 1248–1251`), dan trailing ATR stop (`1235–1239, 1252–1256`). |
| Guard `isFinite()` pada trailing ATR | 1237, 1254 | `val newSl = peak - atr[j] * trailAtrMult` tidak memeriksa `atr[j].isFinite()` secara eksplisit. Jika `atr[j]` bernilai `NaN`, perbandingan `newSl > sl` / `newSl < sl` bernilai `false` (aman berdasarkan semantik IEEE-754 sehingga `sl` tidak rusak). **Catatan minor (`NEW-L1`)**: sebaiknya tetap ditambahkan guard `atr[j].isFinite()`. |
| Guard `safeRisk` / `baseSpread` | 1160–1165 | Memvalidasi `isFinite()` dan menetapkan batas bawah `baseSpread >= 0.05`, `safeRisk > 0.0`, serta fallback `entryMid`. Tidak ditemukan bug fatal atau risiko keamanan. |

### 1.2 `app/src/main/java/com/example/core/BacktestEngine.kt` (Baris 921–1459 dari 1459 — **DIBACA PENUH**)

| Fungsi / Blok | Baris | Temuan & Evaluasi Teknis |
| --- | --- | --- |
| Serialisasi JSON Laporan | 921–1006 | Bersih dan deterministik menggunakan `JSONObject` / `JSONArray` tanpa konkatenasi string mentah. Menyertakan `costStress` (`1.0x`, `1.5x`, `2.0x`), `leaderboard`, `corePairRow`, `inSampleRow`, `outOfSampleRow`. |
| `runRollingWalkForward(...)` | 1013–1193 | **Positif**: menerapkan embargo `maxBarsToHold` bar (`1101`) agar tidak terjadi *leakage* posisi terbuka antar fold, `safeFolds = foldCount.coerceIn(1, 8)`, `trainFraction.coerceIn(0.30, 0.75)`. |
| **Temuan Baru `NEW-M1` (Medium — Batas Historis Hardcoded)** | **1075** | `val startIdx = max(warmup, sortedM15.size - 1400)` — meskipun pengguna mengimpor CSV historis panjang (mis. 2023–2025), *rolling walk-forward* **selalu dipangkas hanya ke 1.400 bar M15 terakhir** (~14,6 hari trading), tanpa opsi `fullHistory`. |
| **Temuan Baru `NEW-L2` (Low — Paritas Spread `simulateTrade`)** | **1224, 1269–1279** | Parameter `barSpreadUsd` di-anotasi `@Suppress("UNUSED_PARAMETER")` (diasumsikan sudah dibundel di `totalCostUsd`), dan pengecekan TP/SL menggunakan harga *mid* `b.high`/`b.low` langsung — berbeda dari `AcademicQuantEngines.simulateFromEntry` yang menggunakan Bid/Ask half-spread dinamis. |
| Prioritas SL-first di `simulateTrade` | 1271–1295 | `gappedPastSl` (`1271`) dan `hitSl` (`1278`) diperiksa sebelum `gappedPastTp` (`1285`) dan `hitTp` (`1292`). Bila satu bar besar open melewati TP sekaligus menyapu SL, sistem konservatif mencatat SL. |
| `computeTailStats` | 1197–1217 | Aman terhadap list kosong (`1198`) dan `n == 1` (`1202`); `CVaR5` memakai `max(1, (n * 0.05).toInt())`. |
| `TradeAccumulator.record` | 1351–1395 | Baris `1354`: `if (dirInt >= 0)` memperlakukan nilai `0` sebagai `BUY` (defensive default, meski pemanggil normalnya mengirim `+1`/`-1`). |

---

## 2. Verifikasi Ulang Semua Temuan C / H / M / L terhadap Baris Kode Aktual

> Semua temuan di bawah telah **diverifikasi langsung** pada file & baris kode sumber aktual pada sesi ini (bukan dari ringkasan).

| ID | Status Verifikasi | Severity Awal → Terverifikasi | File & Baris Aktual | Bukti / Catatan Koreksi |
| --- | --- | --- | --- | --- |
| **C-1** | **TERKONFIRMASI** | Critical → Critical | `app/google-services.json`, `app/build.gradle.kts:82` | `ls -la app/google-services.json` mengembalikan `No such file or directory`. Baris `82`: `googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }`. |
| **H-1** | **TERKONFIRMASI** | High → High | `CalculatorScreen.kt:95`, `CsvOhlcImporter.kt:70–75, 111`, `ControlScreen.kt:124` | `CalculatorScreen.kt:95` memanggil `.bufferedReader()?.use { it.readText() }` tanpa batas ukuran byte. `CsvOhlcImporter.kt:71–74` memanggil `.toList()` pada seluruh baris CSV tanpa batas jumlah baris/byte. Kontras: `ControlScreen.kt:124` membatasi backup via `readBoundedUtf8(..., BackupSerializer.MAX_BACKUP_BYTES)` (`5 MB`). |
| **H-2** | **TERKONFIRMASI (+ temuan bonus `equityUsd`)** | High → High | `firestore.rules:57–61, 88–101`, `CloudSyncModels.kt:162–175, 181–194, 200–213`, `SettingsStore.kt:92–127, 142–176`, `core/Models.kt:123–131`, `BackupSerializer.kt:178–181` | **Drift terkonfirmasi**: (1) **`equityUsd` (bonus)**: rules `0..100000000` (`:88`), Cloud `0..100_000_000` (`:162`), Settings `10.0..100_000_000.0` (`:92, :142`); (2) `commissionRtPerLot`: rules/Cloud `0..200`, Settings `0..500`; (3) `baseRiskPct`: rules `0.05..10.0`, Cloud `0.05..5.0`, Settings `0.1..5.0`; (4) `brokerSpreadOffsetUsd`: rules/Cloud `0..20`, Settings `0..2.0`; (5) `brokerPriceOffsetUsd`: rules/Cloud `-50..50`, Settings `-5.0..5.0`; (6) `minStopFloorPct`: rules/Cloud `0..5.0`, Settings `0..2.0`; (7) `dailySwapUsdPerOz`: rules/Cloud `0..20.0`, Settings `0..5.0`; (8) `pollingIntervalSec`: rules/Cloud `1..60`, Settings `2..30`; (9) `status`: rules `:57` mengizinkan `'CANCELLED'`, sedangkan `SignalStatus` (`core/Models.kt:123–131`) tidak memilikinya; (10) `firestore.rules:58–61` tidak memvalidasi urutan logis harga `SL/Entry/TP1/TP2` — padahal `BackupSerializer.kt:178–181` sudah menegakkannya di sisi lokal. |
| **H-3** | **TERKONFIRMASI** | High → High | `ZuhriRepository.kt:135, 392, 458, 561, 886–887, 930–932` | Deklarasi `:135` adalah `private var sRawHistory: MutableList<Double> = mutableListOf()` (tanpa `@Volatile` / thread-safe wrapper). Dibaca di `slowSyncJob` (`:392`) tanpa `recomputeMutex`, dimutasi via `clear()`/`addAll()`/`add()`/`subList().clear()` (`:886–887, :930–932`), dan di-reassign (`:458, :561`). |
| **H-4** | **TERKONFIRMASI** | High → High | `MainActivity.kt:184–189, 540` | Hasil `grep 'NavTab\.CALC' app/src/main/java/` hanya menampilkan satu baris: `MainActivity.kt:540: NavTab.CALC -> {`. `NAV_ITEMS` (`:184–189`) hanya memuat `LIVE`, `SIGNALS`, `ENGINE`, `CONTROL`. |
| **M-1** | **TERKONFIRMASI** | Medium → Medium | `firestore.rules:23–25` | Verbatim: `function isValidTimestamp(ts) { return ts is timestamp && ts <= request.time; }` — memungkinkan klien memundurkan (*backdate*) timestamp. |
| **M-2** | **TERKONFIRMASI** | Medium → Medium | `firestore.rules:128` | Verbatim: `allow delete: if isOwner(userId);` pada `/users/{userId}` tanpa penghapusan rekursif subkoleksi `signals`, `settings`, `ai_insights`. |
| **M-3** | **TERKONFIRMASI** | Medium → Medium | `BootRestartReceiver.kt:36, 56–60` | `CoroutineScope(Dispatchers.IO).launch` (`:36`) tidak memiliki `SupervisorJob` / tracking; `catch (e: Exception)` (`:56`) tidak menangkap `Error`/`Throwable` (meski `finally { pendingResult.finish() }` di `:59` tetap jalan). |
| **M-4** | **TERKONFIRMASI** | Medium → Medium | `ZuhriRepository.kt:1364–1366, 1376, 1396–1425` | Blok `if (insertedV2 != -1L)` berakhir di `:1413`, sedangkan panggilan `notifier.notifyV2LiveConfluence(...)` (`:1420`) dan `notifier.speakV2LiveSignal(...)` (`:1423`) berada di **luar** blok tersebut (hanya dijaga flag in-memory `lastNotifiedResearchKey` di `:1366, :1376`). |
| **M-5** | **TERKONFIRMASI & DIPERKUAT (CVE-2023-3635)** | Medium → Medium–High | `gradle/libs.versions.toml:32–33`, `app/build.gradle.kts:128` | `okhttp = "4.10.0"` aktif dan secara transitif membawa `okio-jvm:3.0.0` yang terdampak **CVE-2023-3635** (DoS parsing GZIP malformed). Lihat Bagian 3. |
| **M-6** | **TERKONFIRMASI** | Medium → Medium | `BackupSerializer.kt:8–21, 34–82` | `BackupPayload` hanya menyimpan `version`, `exportedAtMs`, `signals`, `adaptiveWeightsJson`, `shadowWins`, `shadowLosses`, `shadowNetR`, `equityUsd`, `baseRiskPct`, `brokerSpreadOffsetUsd`, `brokerPriceOffsetUsd`, `minConfluenceAlerts`. Tidak menyertakan `soloEngineStatsJson`, `hypothesisRegistryJson`, PnL/DD harian-mingguan-bulanan, `serviceEnabled`, `muteM15V1Alerts`, `signal_journal_notes_v1`, `goldnote_live_readiness_prefs`, maupun `aurum_lab.db`. |
| **M-7** | **TERKONFIRMASI** | Medium → Medium | `app/src/debug/java/com/example/firebase/AppCheckInit.kt:25–35`, `AndroidManifest.xml:27` | Build `debug` menerima `FIREBASE_APPCHECK_DEBUG_TOKEN` dari `Intent` `MainActivity` (`exported="true"`) dan memanggil `.commit()` sinkron ke `SharedPreferences`. Tidak memengaruhi build `release`. |
| **M-8** | **DIKOREKSI SEBAGIAN** | Medium → **Low / Informational** | `ZuhriRepository.kt:1034–1045` | Baris `:1037` (`inCooldown -> SystemState.COOLDOWN`) dievaluasi **sebelum** baris `:1039` (`stress.tier == StressTier.FRACTURE && !isWarmup`). Jadi cooldown **tidak** diperpanjang setiap 60 detik selama cooldown masih aktif. Namun, begitu cooldown 15 menit berakhir dan `FRACTURE` masih bertahan, kondisi `nowMs - lastAutoCooldownTriggerMs >= 60_000L` langsung terpenuhi sehingga memicu cooldown 15 menit baru secara beruntun (*back-to-back*). |
| **L-1** | **TERKONFIRMASI** | Low → Low | `RuntimeStabilityGuard.kt:59, 72, 90, 118` | `isForeground = AtomicBoolean(true)` (`:59`) menyebabkan `startWatchdog()` (`:118`) berjalan bahkan saat proses dimulai headless via `BootRestartReceiver`. `appRef` (`:72, :90`) di-set tetapi tidak pernah dibaca pada baris 50–135 (cek lebih lanjut: tidak digunakan di `install`). |
| **L-2** | **TERKONFIRMASI** | Low → Low | `ZuhriViewModel.kt:501` | Verbatim: `sourceTag = snap.ohlcvSource.shortLabel` — tidak memeriksa apakah backtest memakai dataset impor CSV. |
| **L-3** | **TERKONFIRMASI** | Low → Low | `MarketGuards.kt:170, 177, 186` | Cabang BUY (`:177`) memakai `invalidationPrice = safeSl`, sedangkan cabang SELL (`:186`) memakai `invalidationPrice = stopLoss` (mentah, tanpa guard `isFinite()`). |
| **L-4** | **TERKONFIRMASI** | Low → Low | `CsvOhlcImporter.kt:160` | Verbatim: `val m15Candles = if (isH1OrHigher) sorted else sorted`. |
| **L-5** | **TERKONFIRMASI** | Low → Low | `AurumViewModel.kt:62, 381`, `VaultDatabase.kt:71, 91`, `AurumDatabase.kt:15, 31` | `flushScope` (`:62`) sengaja dibuat agar bertahan melampaui `onCleared()` namun tidak ada mekanisme cancel eksplisit. Baik `VaultDatabase` maupun `AurumDatabase` masih `version = 1` tanpa `addMigrations(...)`. |
| **L-6** | **TERKONFIRMASI** | Low → Low | `SettingsStore.kt:24–27`, `backup_rules.xml`, `data_extraction_rules.xml` | Preferensi non-rahasia disimpan plaintext di DataStore / SharedPreferences; dimitigasi oleh `allowBackup="false"` dan exclude penuh di kedua XML backup/extraction. |
| **L-7** | **TERKONFIRMASI** | Low → Low | `AndroidManifest.xml:7, 11, 42–46` | `FOREGROUND_SERVICE_SPECIAL_USE` dan `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` terdeklarasi; sensitif saat review Google Play, wajar untuk APK personal sideload. |
| **L-8** | **TERKONFIRMASI** | Low → Low | `firebase_applet_config.xml:4` | Regex scan `AIza...`, `sk-...`, `ghp_...`, `AKIA...` di `app/src/` menghasilkan **0 temuan**. Hanya terdapat `recaptcha_site_key` publik (`6Ldl****MOq`, redacted). |
| **L-9** | **TERKONFIRMASI (Positif)** | Informational | `ControlScreen.kt:391–406`, `network_security_config.xml:3` | `writeTempExportFile` menyanitasi nama file via `File(fileName).name` (`:397`) dan menulis secara atomic via `.tmp` rename (`:399–404`); `cleartextTrafficPermitted="false"`. |
| **L-10** | **TERKONFIRMASI** | Low → Low | `FreeMarketClient.kt:57, 63–65, 70, 145, 169, 204` | `require(url.startsWith("https://"))` (`:169`) dan `MAX_HTTP_RESPONSE_BYTES = 4 * 1024 * 1024` (`:204`, via `readBodyBounded` `:145`) terverifikasi. Terdapat 5 instance `ThreadLocal.withInitial` (`:57, 63, 64, 65, 70`) tanpa `.remove()`. |
| **L-11** | **TERKONFIRMASI** | Low → Low | `BacktestEngine.kt:183–187` | `UNBACKTESTED_ENGINES` secara eksplisit berisi `ZF-Core`, `MACRO-X`, dan `RELVAL-G`. |

---

## 3. Audit CVE Semua Dependency (`gradle/libs.versions.toml` & `app/build.gradle.kts`)

> **Catatan Metodologi**: Pemeriksaan dilakukan berdasarkan versi yang terdeklarasi di `gradle/libs.versions.toml` terhadap advisory keamanan publik (NVD / GitHub Security Advisories / Maven). Pemeriksaan resolusi graf transitif aktual via `./gradlew :app:dependencyInsight` **tidak dijalankan** dalam audit statis ini sehingga versi transitif di bawah `BOM` / `plugin` disarankan diverifikasi ulang di CI (mis. Dependabot / Trivy / OWASP Dependency-Check).

| Library / Plugin (`libs.versions.toml`) | Versi | Scope di `app/build.gradle.kts` | Status CVE Langsung / Transitif | Catatan & Tindakan |
| --- | --- | --- | --- | --- |
| `com.android.application` (AGP) | `9.1.1` | Plugin | Tidak ada CVE langsung terpublikasi | Build-time plugin. |
| `org.jetbrains.kotlin.plugin.compose` (Kotlin) | `2.4.21` | Plugin | Tidak ada CVE langsung terpublikasi | Build-time compiler plugin. |
| `com.google.devtools.ksp` | `2.3.14` | Plugin | Tidak ada CVE langsung terpublikasi | Build-time annotation processor. |
| `com.google.android.libraries.mapsplatform.secrets-gradle-plugin` | `2.0.1` | Plugin | Tidak ada CVE langsung terpublikasi | Build-time secrets injector. |
| `com.google.gms.google-services` | `4.5.0` | Plugin | Tidak ada CVE langsung terpublikasi | Build-time config processor (catatan: `google-services.json` absen). |
| `androidx.compose:compose-bom` | `2026.06.01` | `implementation(platform(...))` | Tidak ada CVE langsung terpublikasi | Mencakup `ui`, `ui-graphics`, `ui-tooling*`, `ui-test-*`, `material3`, `material-icons-core`, `material-icons-extended`. |
| `com.google.firebase:firebase-bom` | `35.1.0` | `implementation(platform(...))` | Tidak ada CVE langsung pada SDK Android inti | Mencakup `firebase-ai`, `firebase-firestore`, `firebase-auth`, `firebase-appcheck-recaptcha`, `firebase-appcheck-debug` (debug). Pantau update BOM untuk transitif Play Services/Guava. (CVE-2026-85268 & CVE-2024-11023 berlaku pada SDK web/JS, bukan Android native.) |
| `androidx.core:core-ktx` | `1.18.0` | `implementation` | Tidak ada CVE langsung terpublikasi | — |
| `androidx.activity:activity-compose` | `1.10.1` | `implementation` | Tidak ada CVE langsung terpublikasi | — |
| `androidx.lifecycle:lifecycle-runtime-ktx` | `2.8.7` | `implementation` | Tidak ada CVE langsung terpublikasi | — |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | `2.8.7` | `implementation` | Tidak ada CVE langsung terpublikasi | — |
| `androidx.lifecycle:lifecycle-runtime-compose` | `2.8.7` | `implementation` | Tidak ada CVE langsung terpublikasi | — |
| `androidx.room:room-runtime` / `room-ktx` / `room-compiler` | `2.7.0` | `implementation` / `ksp` | Tidak ada CVE langsung terpublikasi | — |
| `androidx.datastore:datastore-preferences` | `1.1.7` | `implementation` | Tidak ada CVE langsung terpublikasi | **Catatan kualitas**: baris `106` di `app/build.gradle.kts` memiliki komentar duplikat di atas baris `107`. |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` / `-core` | `1.10.2` | `implementation` | Tidak ada CVE langsung terpublikasi | — |
| `io.coil-kt:coil-compose` | `2.7.0` | `implementation` | Tidak ada CVE langsung terpublikasi | Transitif menggunakan OkHttp — terpengaruh tidak langsung jika OkHttp belum dinaikkan. |
| **`com.squareup.okhttp3:okhttp`** | **`4.10.0`** | **`implementation`** | **TERDAMPAK TRANSITIF: CVE-2023-3635 (Medium/High DoS)** | `okhttp:4.10.0` membawa `com.squareup.okio:okio-jvm:3.0.0` (`< 3.4.0`), rentan DoS melalui *signed-to-unsigned conversion* pada `GzipSource` saat memproses header `xlen` GZIP malformed. **Fix**: naikkan ke `okhttp >= 4.12.0` (membundel `okio >= 3.6.0`) atau paksa `okio >= 3.4.0`. |
| `com.squareup.okhttp3:logging-interceptor` | `4.10.0` | Dikomentari (tidak aktif) | Versi sepadan OkHttp `4.10.0` (transitif Okio) | Naikkan bersama `okhttp` jika nanti diaktifkan. |
| `androidx.credentials:credentials` | `1.5.0` | `implementation` | Tidak ada CVE langsung terpublikasi | — |
| `androidx.credentials:credentials-play-services-auth` | `1.5.0` | `implementation` | Tidak ada CVE langsung terpublikasi | — |
| `com.google.android.libraries.identity.googleid:googleid` | `1.1.1` | `implementation` | Tidak ada CVE langsung terpublikasi | — |
| `com.patrykandpatrick.vico:compose` / `compose-m3` | `3.4.0` | `implementation` | Tidak ada CVE langsung terpublikasi | Library rendering chart UI. |
| `com.squareup.leakcanary:leakcanary-android` | `2.14` | `debugImplementation` | Tidak ada CVE langsung terpublikasi | Hanya build `debug`; berpotensi menarik transitif lama (mis. kotlin-stdlib/okio) di scan SCA debug. |
| `junit:junit` | `4.13.2` | `testImplementation` | CVE-2020-15250 **SUDAH DIPERBAIKI** (fixed di `4.13.1`) | Aman di `4.13.2`. |
| `androidx.test.ext:junit` | `1.3.0` | `testImplementation` / `androidTestImplementation` | Tidak ada CVE langsung terpublikasi | Hanya test. |
| `androidx.test.espresso:espresso-core` | `3.7.0` | `androidTestImplementation` | Tidak ada CVE langsung terpublikasi | Hanya test. |
| `androidx.test:core` | `1.6.1` | `testImplementation` | Tidak ada CVE langsung terpublikasi | Hanya test. |
| `androidx.test:runner` | `1.6.2` | `androidTestImplementation` | Tidak ada CVE langsung terpublikasi | Hanya test. |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` | `1.10.2` | `testImplementation` | Tidak ada CVE langsung terpublikasi | Hanya test. |
| `org.robolectric:robolectric` | `4.16.1` | `testImplementation` | Tidak ada CVE langsung terpublikasi | Hanya test. |
| `androidx.navigation:navigation-compose` | `2.8.9` | Dikomentari (tidak aktif) | Tidak ada CVE langsung terpublikasi | Catatan historis deep link implicit telah diperbaiki pasca `2.8.1`. |
| `com.squareup.retrofit2:retrofit` / `converter-moshi` | `2.12.0` | Dikomentari (tidak aktif) | CVE-2018-1000850 **SUDAH DIPERBAIKI** (`< 2.5.0`) | Bergantung transitif pada OkHttp bila diaktifkan. |
| `com.squareup.moshi:moshi-kotlin` / `moshi-kotlin-codegen` | `1.15.2` | Dikomentari (tidak aktif) | Tidak ada CVE langsung terpublikasi | Cek transitif Guava bila codegen diaktifkan. |
| `com.google.accompanist:accompanist-permissions` | `0.37.3` | Dikomentari (tidak aktif) | Tidak ada CVE langsung terpublikasi | Tidak digunakan saat ini. |
| `com.google.android.gms:play-services-location` | `21.3.0` | Dikomentari (tidak aktif) | Tidak ada CVE langsung terpublikasi | Tidak digunakan saat ini. |
| `androidx.camera:camera-{camera2,core,lifecycle,view}` | `1.5.0` | Dikomentari (tidak aktif) | Tidak ada CVE langsung terpublikasi | Tidak digunakan saat ini. |

---

## 4. Audit Baris per Baris Seluruh File XML

### 4.1 `app/src/main/AndroidManifest.xml` (72 baris)
- **Baris 4–11 (`<uses-permission>`)**:
  - `INTERNET` (`:4`), `ACCESS_NETWORK_STATE` (`:5`), `FOREGROUND_SERVICE` (`:6`), `POST_NOTIFICATIONS` (`:8`), `WAKE_LOCK` (`:9`), `RECEIVE_BOOT_COMPLETED` (`:10`) — sesuai kebutuhan monitor 24/5.
  - `FOREGROUND_SERVICE_SPECIAL_USE` (`:7`) & `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (`:11`) — permission sensitif untuk kebijakan Google Play (**L-7**).
  - Tidak ada permission berbahaya berlebih (`CAMERA`, `LOCATION`, `READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`).
- **Baris 13–23 (`<application>`)**:
  - `android:allowBackup="false"` (`:15`) — aman.
  - `android:dataExtractionRules="@xml/data_extraction_rules"` (`:16`) & `android:fullBackupContent="@xml/backup_rules"` (`:17`) — defense-in-depth baik.
  - `android:networkSecurityConfig="@xml/network_security_config"` (`:20`) — aman (memblokir cleartext HTTP).
  - `android:theme="@style/Theme.MyApplication"` (`:23, :30`) — masih menggunakan nama template bawaan (`Low` / kerapihan).
- **Baris 25–36 (`MainActivity`)**:
  - `android:exported="true"` (`:27`) — wajib untuk `MAIN`/`LAUNCHER`, namun pada build **debug** dikombinasikan dengan pembacaan intent extra `FIREBASE_APPCHECK_DEBUG_TOKEN` (**M-7**).
  - `android:launchMode="singleTop"` (`:28`), `windowSoftInputMode="adjustResize"` (`:31`) — aman.
- **Baris 38–47 (`ZuhriSignalService`)**:
  - `android:exported="false"` (`:41`), `foregroundServiceType="specialUse"` (`:42`), `stopWithTask="false"` (`:43`), menyertakan `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` (`:44–46`) sebagaimana diwajibkan Android 14+.
- **Baris 49–58 (`BootRestartReceiver`)**:
  - `android:exported="false"` (`:52`) — aman dari spoofing aplikasi lain untuk custom action `com.example.action.WATCHDOG_RESTART` (`:56`).
- **Baris 60–68 (`FileProvider`)**:
  - `android:authorities="${applicationId}.fileprovider"` (`:62`), `android:exported="false"` (`:63`), `grantUriPermissions="true"` (`:64`), mengarah ke `@xml/file_paths` (`:67`) — konfigurasi sesuai praktik aman.

### 4.2 `app/src/main/res/xml/network_security_config.xml` (9 baris)
- **Baris 3**: `<base-config cleartextTrafficPermitted="false">` — **aman**, seluruh HTTP non-HTTPS diblokir.
- **Baris 4–6**: `<trust-anchors><certificates src="system" /></trust-anchors>` — **aman**, tidak mempercayai user CA pada rilis. Tidak ada `domain-config` pengecualian.

### 4.3 `app/src/main/res/xml/backup_rules.xml` (9 baris)
- **Baris 3–7**: Mengecualikan seluruh 5 domain (`database`, `sharedpref`, `file`, `root`, `external`) dengan `path="."` — **aman**, selaras dengan `allowBackup="false"`.

### 4.4 `app/src/main/res/xml/data_extraction_rules.xml` (18 baris)
- **Baris 3–9 (`<cloud-backup>`)** & **10–16 (`<device-transfer>`)**: Mengecualikan seluruh 5 domain (`database`, `sharedpref`, `file`, `root`, `external`) — **aman**, mencegah transfer data lokal saat ganti perangkat maupun backup cloud.

### 4.5 `app/src/main/res/xml/file_paths.xml` (7 baris)
- **Baris 3–5**: Hanya mengekspos `<cache-path name="exports" path="exports/" />` — **aman**, prinsip *least exposure* (tidak mengekspos root `files-path`, `cache-path` keseluruhan, atau `external-path`).

### 4.6 File XML Pendukung (`res/values/*` dan `res/raw/*`)
| File | Baris | Catatan Audit |
| --- | --- | --- |
| `app/src/main/res/values/firebase_applet_config.xml` | 1–5 | `:3` menyimpan `firestore_database_id` (`ai-studio-android-14-e35f2b26-0800-4ce8-b1f5-732aa8ccc3fc`). `:4` menyimpan `recaptcha_site_key` publik (`6Ldl****MOq`, redacted). Bukan private secret. |
| `app/src/main/res/raw/keep.xml` | 1–4 | **Temuan Baru `NEW-L3` (Low)**: `:3` menyertakan `tools:keep="@string/recaptcha_site_key,@string/firestore_database_id,@string/default_web_client_id"`, padahal `@string/default_web_client_id` belum terdefinisi selama `app/google-services.json` absen (dampak rendah, akan otomatis terpenuhi setelah `google-services.json` tersedia). |
| `app/src/main/res/values/strings.xml` | 1–25 | `:2` `app_name = "GoldNote XAU"` (12 char, patuh Play Store `<= 30 char`). `:12` `nav_calc = "Hitung"` & `:13` `nav_guide = "Panduan"` ada, sejalan dengan enum `NavTab` (tetapi `nav_calc` tidak dipakai di `NAV_ITEMS` — **H-4**). |
| `app/src/main/res/values/themes.xml` | 1–10 | **Temuan Baru `NEW-L4` (Low)**: `:4` nama style `Theme.MyApplication` (template). `:6–7` `android:statusBarColor` & `android:navigationBarColor` sudah deprecated pada Android 15+/API 37 edge-to-edge. |
| `app/src/main/res/values/colors.xml` | 1–11 | Berisi warna template default Compose (`purple_200`, `teal_200`, dll.); tidak ada risiko keamanan. |

---

## 5. Tabel Cakupan Audit

Keterangan status:
- **`DIBACA PENUH (Sesi Lanjutan)`**: Dibaca utuh / sisa barisnya dilengkapi & diverifikasi langsung dalam sesi verifikasi ini.
- **`DIBACA PENUH (Sesi Awal)`**: Dibaca penuh pada sesi audit pertama (sebelum ringkasan konteks); tidak diulang penuh kecuali bagian temuan yang diverifikasi ulang langsung pada sesi ini.
- **`DIBACA SEBAGIAN`**: Hanya potongan baris tertentu yang diverifikasi langsung dalam sesi lanjutan (setelah diringkas dari pembacaan awal, atau memang hanya rentang tertentu yang dibaca).
- **`TIDAK DIBACA`**: Belum dibuka/diaudit (alasan tercantum di kolom Keterangan & Bagian 6).

| File / Path | Status | Keterangan |
| --- | --- | --- |
| `app/src/main/java/com/example/core/AcademicQuantEngines.kt` | **DIBACA PENUH** | Baris 1–1131 dibaca pada sesi awal; baris 1132–1266 dibaca penuh pada sesi ini. |
| `app/src/main/java/com/example/core/BacktestEngine.kt` | **DIBACA PENUH** | Baris 1–920 dibaca pada sesi awal (termasuk baris 175–200 diverifikasi ulang); baris 921–1459 dibaca penuh pada sesi ini. |
| `firestore.rules` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–180 dibaca utuh. |
| `gradle/libs.versions.toml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–110 dibaca utuh + audit CVE. |
| `app/build.gradle.kts` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–150 dibaca utuh. |
| `app/src/main/AndroidManifest.xml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–72 dibaca utuh. |
| `app/src/main/res/xml/network_security_config.xml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–9 dibaca utuh. |
| `app/src/main/res/xml/backup_rules.xml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–9 dibaca utuh. |
| `app/src/main/res/xml/data_extraction_rules.xml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–18 dibaca utuh. |
| `app/src/main/res/xml/file_paths.xml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–7 dibaca utuh. |
| `app/src/main/res/values/firebase_applet_config.xml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–5 dibaca utuh (site key di-redact). |
| `app/src/main/res/values/strings.xml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–25 dibaca utuh. |
| `app/src/main/res/values/themes.xml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–10 dibaca utuh. |
| `app/src/main/res/values/colors.xml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–11 dibaca utuh. |
| `app/src/main/res/raw/keep.xml` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–4 dibaca utuh. |
| `app/src/debug/java/com/example/firebase/AppCheckInit.kt` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–50 dibaca utuh. |
| `app/src/main/java/com/example/service/BootRestartReceiver.kt` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–63 dibaca utuh. |
| `app/src/main/java/com/example/core/QuickLotCalculator.kt` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–92 dibaca utuh. |
| `app/src/main/java/com/example/core/BackupSerializer.kt` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–274 dibaca utuh. |
| `app/src/main/java/com/example/data/cloud/CloudSyncModels.kt` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–232 dibaca utuh. |
| `app/src/main/java/com/example/data/local/SettingsStore.kt` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–312 dibaca utuh. |
| `app/src/main/java/com/example/data/local/VaultDatabase.kt` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–98 dibaca utuh. |
| `app/src/main/java/com/example/aurum/data/local/AurumDatabase.kt` | **DIBACA PENUH (Sesi Lanjutan)** | Baris 1–38 dibaca utuh. |
| `app/src/main/java/com/example/core/CsvOhlcImporter.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; baris 1–200 diverifikasi ulang langsung di sesi ini. |
| `app/src/main/java/com/example/core/Models.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; baris 1–160 diverifikasi ulang langsung di sesi ini. |
| `app/src/main/java/com/example/core/MarketGuards.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; baris 170–205 diverifikasi ulang langsung di sesi ini. |
| `app/src/main/java/com/example/core/RuntimeStabilityGuard.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; baris 50–135 diverifikasi ulang langsung di sesi ini. |
| `app/src/main/java/com/example/data/ZuhriRepository.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; baris 375–410, 1025–1058, 1355–1438 + grep `sRawHistory` diverifikasi ulang langsung. |
| `app/src/main/java/com/example/ui/screens/CalculatorScreen.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; baris 80–115 diverifikasi ulang langsung. |
| `app/src/main/java/com/example/ui/screens/ControlScreen.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; baris 115–145 & 385–420 diverifikasi ulang langsung. |
| `app/src/main/java/com/example/MainActivity.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; baris 175–215 & 520–565 + grep `NavTab.CALC` diverifikasi ulang langsung. |
| `app/src/main/java/com/example/ui/ZuhriViewModel.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; baris 485–520 diverifikasi ulang langsung. |
| `app/src/main/java/com/example/aurum/ui/AurumViewModel.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; baris 50–80 + grep `flushScope` diverifikasi ulang langsung. |
| `app/src/main/java/com/example/data/FreeMarketClient.kt` | **DIBACA SEBAGIAN** | Dibaca penuh pada sesi awal; pola `ThreadLocal`, `https://`, dan `MAX_HTTP_RESPONSE_BYTES` diverifikasi ulang via grep di sesi ini. |
| `app/src/release/java/com/example/firebase/AppCheckInit.kt`, `ZuhriApp.kt`, `ZuhriSignalService.kt`, `SignalNotifier.kt`, `VoiceAlertSpeaker.kt`, `AppHealthMonitor.kt`, `AuthManager.kt`, `FirestoreErrorHandler.kt`, `GeminiAiCompanionRepository.kt`, `CloudSyncRepository.kt`, `SignalJournalNotesStore.kt`, `VaultEntities.kt`, `ZuhriRepositoryHelpers.kt`, `ZuhriSignalCoordinator.kt`, `ZuhriShadowCoordinator.kt`, `ZuhriIndicatorPipeline.kt` | **DIBACA PENUH (Sesi Awal)** | Dibaca penuh pada sesi pertama; diringkas pada konteks antar-sesi, tidak dibaca ulang penuh di sesi lanjutan. |
| `Indicators.kt`, `MarketSessionClock.kt`, `ZfCoreEngine.kt`, `DualEngineConfluence.kt`, `AdaptiveWeightTracker.kt`, `BasisCalibrator.kt`, `H1CoreEngine.kt`, `SignalAutoResolver.kt`, `ApexQuantEngine.kt`, `StratStructEngine.kt`, `PulseVolEngine.kt`, `MacroIntermarketEngine.kt`, `SpectraQuantEngine.kt`, `VortexMicroEngine.kt`, `ChronoFixEngine.kt`, `RelValSpreadEngine.kt`, `EntropyKalmanEngine.kt`, `EmaAdxRsiEngine.kt`, `OrthogonalQuantEngines.kt`, `EngineAccounting.kt`, `HakimShadowFilter.kt`, `QuantDiagnostics.kt` | **DIBACA PENUH (Sesi Awal)** | 22 file inti engine & filter dibaca penuh pada sesi pertama. |
| `AurumEntities.kt`, `LocalWorkspaceRepository.kt`, `aurum/domain/QuantEngines.kt`, `ControlHealthAndBackupCards.kt`, `BacktestLabCard.kt`, `LiveReadinessChecklistCard.kt` | **DIBACA PENUH (Sesi Awal)** | Dibaca penuh pada sesi pertama. |
| `firebase.json`, `app/proguard-rules.pro`, `settings.gradle.kts`, `metadata.json`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties` | **DIBACA PENUH (Sesi Awal)** | Dibaca penuh pada sesi pertama. |
| File UI/presentasi murni & helper non-kritis di `com.example.ui.*` (27 file), `com.example.aurum.*` (13 file), dan `core/` (`BlueprintReference.kt`, `LiveEngineRecap.kt`, `SignalCopyFormatter.kt`, `SignalFilterHelper.kt`, `SignalRecapCalculator.kt`, `XauCommittee.kt`) | **TIDAK DIBACA** | Di luar jalur kritis keamanan/sinyal inti atau tidak diinspeksi penuh secara baris-per-baris dalam audit ini (hanya diinventarisasi dalam daftar 115 file). |
| `app/src/test/**` (**53 file test** + `robolectric.properties`) | **TIDAK DIBACA** | Audit berfokus pada kode produksi, bukan unit test. |
| `app/src/androidTest/java/com/example/ExampleInstrumentedTest.kt` | **TIDAK DIBACA** | Instrumented test tidak dieksekusi di lingkungan tanpa emulator/ADB dan tidak menjadi fokus audit kode produksi. |
| `firestore.test.js`, `firebase-blueprint.json`, `.env.example`, `app/CHANGELOG.md` | **TIDAK DIBACA** | File pendukung/dokumentasi/test rules; di luar pembacaan langsung pada sesi verifikasi ini. |
| `app/schemas/com.example.aurum.data.local.AurumDatabase/1.json`, `app/schemas/com.example.data.local.VaultDatabase/1.json` | **TIDAK DIBACA** | Skema hasil generate Room v1; entitas/DAO Kotlin sumber sudah diperiksa. |
| `app/src/main/res/drawable/*.xml`, `app/src/main/res/mipmap-anydpi-v26/*.xml` | **TIDAK DIBACA** | Asset vektor ikon launcher & status bar (tidak memuat logika runtime atau konfigurasi keamanan). |
| `app/google-services.json` | **TIDAK BISA DIBACA (TIDAK ADA)** | File tidak ditemukan di repositori (`No such file or directory`). |
| File biner & data statis (`*.jpg`, `*.png`, `*.ttf`, `*.apk`, `debug.keystore`, `debug.keystore.base64`, `gradle-wrapper.jar`, `public/assets/aistudio/*.csv`, `public/assets/aistudio/*.html`) | **TIDAK DIBACA** | File biner/media/aset referensi/export build — tidak relevan untuk audit logika/keamanan source code atau tidak dapat dibaca sebagai source text. |

---

## 6. File yang Tidak Bisa Dibaca / Tidak Dibaca & Alasannya

1. **`app/google-services.json`** — **Tidak ada di repositori** (`ls: cannot access 'app/google-services.json': No such file or directory`). Ini merupakan temuan **C-1**.
2. **Graf resolusi dependency transitif Gradle (`:app:dependencyInsight`)** — Tidak dieksekusi dalam audit statis ini; status CVE transitif didasarkan pada metadata advisory publik untuk versi yang dideklarasikan di `gradle/libs.versions.toml` (khususnya `okhttp:4.10.0` → `okio-jvm:3.0.0` / **CVE-2023-3635**).
3. **53 file unit/Robolectric test (`app/src/test/**`) & 1 file `androidTest`** — Sengaja tidak dibaca karena cakupan audit difokuskan pada source code produksi dan konfigurasi keamanan.
4. **File UI/helper presentasi murni (`com.example.ui.*` & `com.example.aurum.*` sisanya + `BlueprintReference.kt`, `LiveEngineRecap.kt`, `SignalCopyFormatter.kt`, `SignalFilterHelper.kt`, `SignalRecapCalculator.kt`, `XauCommittee.kt`)** — Tidak dibaca penuh baris-per-baris untuk menjaga fokus pada logika inti penghasil sinyal, penyimpanan, jaringan, dan keamanan.
5. **File biner/media/keystore/APK/CSV di `public/assets/aistudio/` & `res/`** — Tidak relevan untuk audit keamanan kode statis (bukan source code aplikasi).
6. **`firestore.test.js`, `firebase-blueprint.json`, `app/CHANGELOG.md`, `app/schemas/**`** — Tidak dibaca dalam sesi audit ini; jika diperlukan audit menyeluruh terhadap skrip uji rules dan kesesuaian skema JSON Room v1, dapat ditambahkan pada putaran berikutnya.

---
*Akhir Laporan Verifikasi Cakupan Audit — GoldNote XAU v4.7*
