# E2E Test Suite Ready

## Test Runner
- Command (host-only opaque-box infra verification — Python): `python -m e2e.run_e2e --mode infra --tier all`
- Command (host-only opaque-box infra verification — PowerShell): `pwsh -File e2e/run_e2e.ps1 -Mode infra -Tier all`
- Command (unit & integration suite for E2E harness): `python -m unittest discover -s e2e/tests -t . -v`
- Command (M6 live Android emulator/device verification): `python -m e2e.run_e2e --mode device --tier all` (or `--tier 1|2|3|4`; requires a ready `adb` device/emulator and `e2e/androidTest_specs/LuminaE2eComposeSpecs.kt` integration in M6)
- Expected: all tests pass with exit code `0` (`[E2E infra | tier=all] total=188 passed=188 failed=0 features=35/35 edges=12/12`)

## Coverage Summary
| Tier | Count | Description |
|------|------:|-------------|
| 1. Feature Coverage | 80 | 5 isolated happy-path tests per feature area (`FA-01`–`FA-16`, covering `F1`–`F35`) |
| 2. Boundary & Corner | 80 | 5 boundary, edge, and negative error-handling tests per feature area (`FA-01`–`FA-16`, covering `E1`–`E12`) |
| 3. Cross-Feature | 20 | Pairwise combinatorial tests (`T3-PW-01`–`T3-PW-20`, covering `35/35` features and `12/12` edges) |
| 4. Real-World Application | 8 | Multi-feature Indian daily viewing & fault-recovery scenarios (`T4-S1`–`T4-S8`, exercising `29/35` features & `11/12` edges) |
| **Total** | **188** | **100% pass (`188/188` infra, `35/35` features, `12/12` edges, `16/16` feature areas)** |

## Feature Checklist
All `F1`–`F35` features from `PROJECT.md § Feature Inventory` are mapped across `FA-01`–`FA-16` (`5` Tier 1 + `5` Tier 2 cases per feature area, `35/35` features in Tier 3, and `29/35` features exercised in Tier 4 `S1`–`S8` per `run_e2e --mode infra --tier 4`):

| Feature | Feature Area | Tier 1 (FA) | Tier 2 (FA) | Tier 3 | Tier 4 (`S1`–`S8`) |
|---------|--------------|:-----------:|:-----------:|:------:|:------------------:|
| F1 — Gradle / SDK / Dependency Resolution | FA-01 | 5 | 5 | ✓ | Covered in M6 `--mode device` |
| F2 — Encrypted API Key & Credential Vault | FA-02 | 5 | 5 | ✓ | S1, S4, S7, S8 |
| F3 — Parental Control & Adult/Locked Groups | FA-02 | 5 | 5 | ✓ | S2 |
| F4 — `IptvSourceAdapter` Unified Contract | FA-03/04/05 | 5 | 5 | ✓ | S1–S8 |
| F5 — Mode 1: REST JSON + API Key | FA-03 | 5 | 5 | ✓ | S1, S7, S8 |
| F6 — Mode 2: Tokenized M3U / M3U8 + XMLTV | FA-04 | 5 | 5 | ✓ | S2, S3, S5, S7 |
| F7 — Mode 3: Xtream Codes Adapter | FA-05 | 5 | 5 | ✓ | S4 |
| F8 — XMLTV / JSON EPG Parser & IST Normalization | FA-06 | 5 | 5 | ✓ | S3, S5 |
| F9 — Multi-Profile & WorkManager Sync | FA-05 | 5 | 5 | ✓ | S5, S7 |
| F10 — 4-Stage `LanguageResolver` | FA-07 | 5 | 5 | ✓ | S1, S2, S5 |
| F11 — Stage 1: Explicit Metadata Normalization | FA-07 | 5 | 5 | ✓ | S1 |
| F12 — Stage 2: Group-Title / Category Extraction | FA-07 | 5 | 5 | ✓ | S2 |
| F13 — Stage 3: Channel Name Qualifier Extraction | FA-07 | 5 | 5 | ✓ | S2 |
| F14 — Stage 4: Broadcaster Heuristic & Manual Override | FA-07 | 5 | 5 | ✓ | S2, S5 |
| F15 — Country, Category & Quality/Codec Normalizer | FA-08 | 5 | 5 | ✓ | S1, S7 |
| F16 — Room DB Schema, FTS Search & Join Tables | FA-08 | 5 | 5 | ✓ | S7 |
| F17 — `FilterQueryBuilder` & Live Facet Counts | FA-09 | 5 | 5 | ✓ | S5, S7 |
| F18 — Saved Filter Presets ("Smart Views") | FA-09 | 5 | 5 | ✓ | S5 |
| F19 — "Obsidian Broadcast" Theme (Dark & Light) | FA-10 | 5 | 5 | ✓ | S6 |
| F20 — Adaptive Navigation Shell & Startup Gate | FA-10 | 5 | 5 | ✓ | S5, S6 |
| F21 — `SetupScreen` (Onboarding + Your Languages) | FA-11 | 5 | 5 | ✓ | S1, S5 |
| F22 — `HomeScreen` (India-First Dashboard) | FA-11 | 5 | 5 | ✓ | S1, S2 |
| F23 — `ChannelsScreen` (Explorer + Multi-Facet Filters) | FA-12 | 5 | 5 | ✓ | S5, S7 |
| F24 — `GuideScreen` (2D IST/Local EPG Timeline) | FA-12 | 5 | 5 | ✓ | S3, S5 |
| F25 — `LibraryScreen` (Favorites, History, Presets, Lists) | FA-13 | 5 | 5 | ✓ | S2 |
| F26 — `SettingsScreen` (Preferences & Bulk Health Check) | FA-13 | 5 | 5 | ✓ | S6 |
| F27 — `PlayerEngine` (Media3 + OkHttp Header Injection) | FA-14 | 5 | 5 | ✓ | S1, S8 |
| F28 — Buffer Profiles, Data Saver & Audio Fallback | FA-14 | 5 | 5 | ✓ | S1 |
| F29 — Auto-Reconnect & Backup URL Fallback | FA-14 | 5 | 5 | ✓ | S6 |
| F30 — Fullscreen Pro Player & HUD | FA-15 | 5 | 5 | ✓ | S4, S8 |
| F31 — Gestures, Channel Zapping & OSD Banner | FA-15 | 5 | 5 | ✓ | S3 |
| F32 — In-Player Slide-In Channel Switcher Drawer | FA-15 | 5 | 5 | ✓ | S1 |
| F33 — Stream Telemetry ("Stats for Nerds") & Track Pickers | FA-15 | 5 | 5 | ✓ | S1, S8 |
| F34 — Mini-Player, PiP, Audio-Only `MediaSession` & Sleep Timer | FA-16 | 5 | 5 | ✓ | S3, S4 |
| F35 — End-to-End Integration, Tests & `adb` Verification | FA-01/16 | 5 | 5 | ✓ | M6 (`adb` + `LuminaE2eComposeSpecs.kt`) |

## Artifacts
- `e2e/fixtures/hls_synth.py`, `e2e/fixtures/catalog_data.py` — Pure-Python 188-byte MPEG-TS/H.264/AAC/WebVTT HLS synthesis, Indian + Global catalog, 10,500-channel scale M3U, and dynamic IST XMLTV
- `e2e/server/mock_iptv_server.py` — Local deterministic REST JSON, M3U/XMLTV, Xtream Codes, HLS, and fault-injection mock server (`127.0.0.1:18080` or ephemeral port `0`)
- `e2e/suites/` — `catalog_models.py`, `tier1_features.py` (80), `tier2_boundaries.py` (80), `tier3_pairwise.py` (20), `tier4_scenarios.py` (8)
- `e2e/adb/adb_driver.py` — `adb.exe` resolver, `adb reverse`, UIAutomator XML parser, PiP `dumpsys` parser, and crash/ANR `logcat` scanner
- `e2e/androidTest_specs/` — `README.md` and `LuminaE2eComposeSpecs.kt` for M6 `app/src/androidTest/` integration
- `e2e/run_e2e.py`, `e2e/run_e2e.ps1` — Unified host-infra and device/emulator E2E runners
- `e2e/tests/` — `test_m1_server_and_fixtures.py`, `test_m2_tier1_tier2.py`, `test_m3_tier3_tier4_runner.py` (`28/28` unittest pass)
