# Quran Teacher (معلم القرآن)

**A 100% private, offline, open-source Quran reading & memorization app for Android** — built with gratitude upon the open-source **[Quran for Android (Quran.com)](https://github.com/quran/quran_android)** codebase (`GPL-3.0`).

> **First of its kind in an open-source Quran app:** an interactive **Listen & Repeat Memorization Classroom** that mirrors a real Sheikh–student Hifz session — the teacher recites natural *waqf* phrases (**Sheikh Mahmoud Khalil Al-Husary Al-Mu'allim** or **Sheikh Al-Minshawi Teacher & Kids**), the learner repeats from hidden Mushaf words, and free, open on-device Quran FastConformer ONNX speech models ([`yousifgamalo/quran-asr-onnx`](https://huggingface.co/yousifgamalo/quran-asr-onnx)) verify every word locally on your phone — replaying from the **first mistake at `0.75×` slow-mo** when needed, or celebrating mastery across an interactive **Progress Islands** world.

---

## Screenshots

| Normal Mode Home (Unchanged + Kids Entry) | Kids Mode — Progress Islands | Island Launch Sheet |
| :---: | :---: | :---: |
| <img src="docs/screenshots/01_normal_mode_home.png" width="240" /> | <img src="docs/screenshots/02_kids_progress_islands.png" width="240" /> | <img src="docs/screenshots/03_island_launch_sheet.png" width="240" /> |

| Kids Rewards Vault (Badges & Rank) | Kids My Space (Teacher & Hifz Settings) | Normal Mode Options | Live Recitation (Tasmee' Ready) |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/06_kids_rewards_vault.png" width="200" /> | <img src="docs/screenshots/07_kids_my_space.png" width="200" /> | <img src="docs/screenshots/08_normal_mode_options.png" width="200" /> | <img src="docs/screenshots/09_live_recitation_ready.png" width="200" /> |

---

## Key Features

1. **Interactive Listen & Repeat Memorization Classroom (All 114 Surahs / 6,236 Ayat)**
   - **Canonical Teacher Stops:** **Sheikh Mahmoud Khalil Al-Husary (*Al-Mu'allim*)** as default canonical *waqf* stop reference, plus **Sheikh Al-Minshawi (*Teacher & Kids*)** aligned to the same natural pauses (zero invalid mid-sentence cuts).
   - **Dual On-Device ASR Verification:** Cache-aware streaming feedback (`fastconformer_quran_streaming_int8.onnx`) + full-turn two-tier grading (`fastconformer_quran_int8.onnx`) distinguishing *Rasm/Makharij*, missing words, and *Tashkeel* errors, with a `220 ms` speaker-drain guard to prevent echo bleed.
   - **Repeat From First Mistake & Tricky-Word Analysis:** Replays only the Sheikh from the first missed word and tracks tricky words per Surah with `0.75×` slow-mo word replay.
   - **Hifz Controls:** Pass thresholds (`70% / 80% / 90%`), per-Ayah repeat (`1×–10×`), per-Surah repeat (`1×–10×`), and Auto-Next.

2. **Full Kids Mode (`KidsModeActivity`) & Interactive Progress Islands**
   - Clean separation from Normal Mode — accessed from the **Crescent Island** icon in the home toolbar (or the Kids Mode gateway card in Options).
   - **Progress Islands:** Interactive 3D stepping-stone islands across Juz 'Amma, Juz 29 (Tabarak), and all 30 Juz Seas with milestone gates, a bobbing explorer boat, and an Island Launch Sheet (*Listen & Repeat* / *Recite Now*).
   - **Interactive Return on Back:** Pressing Back from a Kids lesson cleanly stops audio/mic and sails straight back to the practiced island with a non-blocking Welcome-Back Sea Ribbon.
   - **Rewards Vault & My Space:** Full-Surah accuracy medallions (**Silver 80%+**, **Gold 90%+**, **Diamond 97%+**), stars, daily streak, learner ranks, editable child profile, and parent/teacher controls.

3. **Normal Mode Live Recitation (*Tasmee'*) & In-Place Mushaf Masking**
   - In-place Mushaf word hiding preserving ornate borders and `﴿١﴾` medallions across 5 reveal modes (*Word by Word*, *Single Word*, *Word Window*, *Full Ayah*, *Single Word Tajweed*).
   - Press-to-start Live Recitation dock where **the microphone symbol itself glows** when listening, revealing words monotonically offline as you recite.
   - Spaced-repetition Memory Flashcards & Memorization Range Repetition.

---

## Privacy First — 100% On-Device & Child-Safe by Design

Because Quran Teacher listens directly to reciters — **including children and families** — privacy is a strict architectural guarantee:
- **Zero Cloud Audio Upload:** Microphone audio stays exclusively in volatile device RAM during the active turn and is discarded immediately. **No audio recording, voiceprint, or transcript ever leaves the device.**
- **100% Offline Execution:** After one-time on-demand INT8 ONNX model downloads, both the Memorization Classroom and Live Recitation (*Tasmee'*) run locally on CPU via ONNX Runtime — working in airplane mode, classrooms, and mosques.
- **Zero Telemetry / Zero Firebase / Zero Accounts:** Firebase/Crashlytics is disabled by default (`analytics-noop`), no login or API key is required, and no user analytics are collected.
- **Local-Only Progress Storage:** Child profile name, stars, streaks, Surah medallions, and tricky-word revision history are stored purely in local `SharedPreferences`.
- **Verified Model Integrity:** All downloaded ONNX models, vocabularies, mel filterbanks, and teacher timestamp files are verified against published `SHA256SUMS`.

---

## Open, Free Quran ASR Models (`yousifgamalo/quran-asr-onnx`)

All speech recognition models powering Quran Teacher were trained, curated, quantized, and published openly and for free on Hugging Face:
- **Repository:** https://huggingface.co/yousifgamalo/quran-asr-onnx
- **License:** **CC-BY-NC-4.0** (free for non-profit, educational, and research use; commercial use prohibited).
- **Curated Training Corpus:** **99,782 dual-decoder consensus-curated 16 kHz clips** (`97,646` train + `2,136` validation) from `yousifgamalo/mp3quran` (232 reciter configurations) and `yousifgamalo/quran-cleaned-nonprofessional-recordings` (411 splits — ensuring reliability on everyday learners and children), with `0 <unk>` tokens across all 6,236 Quran verses.

### Published Validation Benchmarks (2,136 Curated Clips)

**Version 1 — Offline Full-Context Batch Model (`fastconformer_quran_int8.onnx`, 125.2 MB):**

| Decoder / Subset | Clips | Exact WER (with Tashkeel) | No-Diacritic WER | CER |
| --- | :---: | :---: | :---: | :---: |
| **CTC — Full Validation** | 2,136 | **4.72%** (4.75% macro) | **4.28%** | **2.59%** |
| ↳ CTC — Professional (`mp3quran`) | 962 | **2.59%** | 2.34% | 1.67% |
| ↳ CTC — Non-Professional | 1,174 | **6.38%** | 5.74% | 3.18% |
| **RNNT — Full Validation** | 2,136 | **2.99%** (3.02% macro) | **2.83%** | **2.27%** |

**Version 2 — Strictly-Causal Stateful Streaming Model (`streaming/fastconformer_quran_streaming_int8.onnx`, 125.4 MB — 0 ms future lookahead, 32.6× real-time on CPU at 560 ms chunks):**

| Streaming Mode / Subset | Lookahead | CTC Exact WER | CTC No-Diacritic WER | CTC CER | RNNT Exact WER |
| --- | :---: | :---: | :---: | :---: | :---: |
| **1,120 ms High-Accuracy (Overall)** | `[70, 13]` | **12.00%** | 10.27% | 5.74% | **10.29%** |
| ↳ 1,120 ms Professional (962 clips) | `[70, 13]` | 7.44% | 6.23% | 3.49% | 5.93% |
| ↳ 1,120 ms Non-Professional (1,174 clips) | `[70, 13]` | 15.60% | 13.47% | 7.27% | 13.68% |
| **560 ms Balanced Real-Time (Overall)** | `[70, 6]` | **14.07%** | 11.89% | 6.36% | **12.03%** |
| ↳ 560 ms Professional (962 clips) | `[70, 6]` | 8.55% | 7.02% | 3.71% | 6.51% |
| 160 ms Low-Latency (Overall) | `[70, 1]` | 18.28% | 15.36% | 7.94% | 15.85% |
| 80 ms Ultra-Low Latency (Overall) | `[70, 0]` | 21.44% | 18.02% | 8.99% | 19.34% |

---

## Building & Publishing with Android Studio

- **Application ID:** `io.github.quran.teacher` (debug installs side-by-side as `io.github.quran.teacher.debug`)
- **JDK:** Java 21
- **Android SDK:** `compileSdk = 36`

### Open in Android Studio
1. Open this folder (`quran-teacher`) directly in **Android Studio**.
2. Wait for Gradle Sync to finish (uses `debug` variant automatically with zero Firebase/keystore setup required).
3. Run on a device/emulator or generate a signed Play Store App Bundle via **Build → Generate Signed App Bundle / APK → Android App Bundle (`.aab`) → `release`**.

### Command Line Build & Tests
```bash
# Build debug APK
./gradlew :app:assembleDebug

# Build release Android App Bundle (sign via Android Studio or -PSTORE_FILE=... properties)
./gradlew :app:bundleRelease

# Run core Memorization, Kids Mode & Tasmee' unit tests
./gradlew :app:testDebugUnitTest \
  --tests "com.quran.labs.androidquran.kidsclassroom.KidsClassroomTest" \
  --tests "com.quran.labs.androidquran.memorization.TajweedLipSyncAndStreamingAsrTest" \
  --tests "com.quran.labs.androidquran.memorization.tasmee.TasmeeMonotonicMatcherTest"
```

---

## Contact, Support & Contributing

Quran Teacher is maintained independently at **https://github.com/Yousif-GO/quran-teacher**. Please do **not** contact Quran.com for issues specific to Quran Teacher.

- **Bug Reports & Feature Requests:** https://github.com/Yousif-GO/quran-teacher/issues
- **Community Discussions:** https://github.com/Yousif-GO/quran-teacher/discussions
- **Contributors:** [CONTRIBUTORS.md](CONTRIBUTORS.md)

---

## Credits & Non-Profit License

- **Upstream Foundation:** Built with deep gratitude upon **[Quran for Android (Quran.com)](https://github.com/quran/quran_android)** under the **GNU General Public License v3.0 ([LICENSE](LICENSE))**. Please explore and support [Quran.com's official apps](https://quran.com).
- **Data Sources:** Madani images from [quran/quran.com-images](https://github.com/quran/quran.com-images), recitations from [QuranicAudio](https://quranicaudio.com), tafsir & translations from [QuranEnc](https://quranenc.com), [King Saud University Electronic Moshaf Project](https://quran.ksu.edu.sa), [tafsir.app](https://tafsir.app), and [Tanzil](http://tanzil.net).
- **Non-Profit Commitment:** Consistent with both **Quran for Android** (`GPL-3.0`) and **Tilawi Quran ASR** (`CC-BY-NC-4.0`), this project is strictly **free and non-profit** — no ads, no paid tiers, no commercial exploitation.
