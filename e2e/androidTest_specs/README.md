# LuminaTV Android Instrumented (`androidTest`) E2E Specifications

## Separation Contract
During `E2E-M1`–`E2E-M3`, all E2E specifications reside strictly inside `e2e/androidTest_specs/` so the E2E Testing Track stays decoupled from `app/src/` and does not introduce compile errors before M4 (`feature/*`) and M5 (`player/*`, `feature/guide`, `LuminaMediaSessionService`) are implemented.

In **M6 (Final Integration & Verification)**, copy `LuminaE2eComposeSpecs.kt` into `app/src/androidTest/java/com/luminatv/app/LuminaE2eComposeSpecs.kt`, align any optional `testTag` annotations with the finished M4/M5 screens, and execute against a live device/emulator connected to `MockIptvServer`.

## Verified App Contracts (`com.luminatv.app`)
- **Application ID / Package**: `com.luminatv.app` (`app/build.gradle.kts`, `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`)
- **Application Class**: `LuminaTvApp` (`@HiltAndroidApp`, `Configuration.Provider` with `HiltWorkerFactory`)
- **Entry Activity**: `com.luminatv.app.MainActivity` (`@AndroidEntryPoint`, `launchMode="singleTask"`, `supportsPictureInPicture="true"`, `configChanges="screenSize|smallestScreenSize|screenLayout|orientation"`)
- **Cleartext Local HTTP**: `app/src/main/res/xml/network_security_config.xml` sets `<base-config cleartextTrafficPermitted="true" />` and `AndroidManifest.xml` sets `android:usesCleartextTraffic="true"` so `http://127.0.0.1:18080` works directly over `adb reverse`.
- **Verified Model Enums (`com.luminatv.app.core.model`)**:
  - `ThemeMode` (`DARK` default, `LIGHT`, `SYSTEM`)
  - `SourceMode` (`REST_JSON`, `M3U_XMLTV`, `XTREAM_CODES`)
  - `AuthPlacement` (`HEADER_X_API_KEY`, `BEARER_TOKEN`, `QUERY_PARAM`)
  - `ChannelViewMode` (`LIST`, `GRID`, `COMPACT_EPG`)
- **Declared `androidTest` Dependencies (`app/build.gradle.kts`)**:
  - `androidx.test.ext:junit`
  - `androidx.test.espresso:espresso-core`
  - `com.google.dagger:hilt-android-testing`
  - `androidx.compose.ui:ui-test-junit4` / `ui-test-manifest`
  - *Note*: `androidx.test.uiautomator` is NOT in `gradle/libs.versions.toml`; therefore, system-level PiP window verification (`dumpsys activity activities`), MediaSession notification inspection (`dumpsys media_session`), and `logcat` crash scanning are driven from the host via `e2e/adb/adb_driver.py` (`python -m e2e.run_e2e --mode device`).

## Mock Server & `adb reverse` Setup
1. Start the deterministic mock server in one terminal:
   ```powershell
   python -m e2e.run_e2e --mode serve --port 18080
   ```
2. Forward device localhost port `18080` to the host:
   ```powershell
   adb reverse tcp:18080 tcp:18080
   ```
   Key endpoints reachable from the app at `http://127.0.0.1:18080`:
   - REST JSON: `/api/v1/channels` (`X-API-Key: lumina-test-key`), `/api/v2/wrapped-channels` (`Bearer`), `/api/v3/custom-schema-channels` (`?api_key=`), `/api/v1/epg`
   - M3U / XMLTV: `/m3u/india_standard.m3u`, `/m3u/no_epg.m3u`, `/m3u/scale_10k.m3u?count=10500`, `/epg/india_ist.xml`, `/epg/empty.xml`
   - Xtream: `/player_api.php` (`lumina_user` / `lumina_pass`), `/xmltv.php`, `/live/lumina_user/lumina_pass/<stream_id>.m3u8`
   - HLS & Faults: `/hls/master/<id>.m3u8`, `/hls/flaky/<id>.m3u8`, `/hls/header_gated/<id>.m3u8?require_token=1`

## Recommended Semantic `testTag` Identifiers for M4/M5
`LuminaE2eComposeSpecs.kt` pairs visible-text/content-description matchers from `ORIGINAL_REQUEST.md` with recommended `Modifier.testTag(...)` fallbacks:
- Setup: `setup_url_input`, `setup_api_key_input`, `setup_test_preview_btn`, `setup_save_btn`
- Navigation: `nav_home`, `nav_channels`, `nav_guide`, `nav_library`, `nav_settings`
- Channels Explorer: `channels_search_input`, `channels_filter_btn`, `channels_reset_btn`, `channels_view_mode_btn`
- TV Guide: `guide_now_needle`, `guide_jump_now_btn`
- Settings: `settings_theme_dark`, `settings_theme_light`, `settings_bulk_health_btn`
- Player & Mini-Player: `player_hud_overlay`, `player_switcher_drawer`, `player_stats_overlay`, `player_audio_only_btn`, `mini_player_bar`

## Running Full Device E2E in M6
```powershell
python -m e2e.run_e2e --mode device --tier all --port 18080 --report e2e_device_report
# or via PowerShell wrapper:
pwsh -File e2e/run_e2e.ps1 -Mode device -Tier all -Port 18080 -Report e2e_device_report
```
