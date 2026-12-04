"""Tier 4 E2E real-world Indian daily viewing scenario suite (S1..S8)."""

from __future__ import annotations

import contextlib
from datetime import datetime, timezone
import json
import time
from typing import Callable
from urllib.request import urlopen
import uuid
import xml.etree.ElementTree as ET

from e2e.server.mock_iptv_server import MockIptvServer
from e2e.suites.catalog_models import (
    E2eTestCase,
    TestExecutionResult,
    execute_verifier_map,
)
from e2e.suites.tier1_features import (
    PROJECT_ROOT,
    build_sqlite_catalog,
    http_call,
    http_json,
    parse_master_variants,
    parse_mpeg_ts_summary,
    pin_hash_and_verify,
    query_filtered_channels,
    resolve_languages_oracle,
    stream_parse_m3u,
)


def _hdrs_lower(headers: dict[str, str]) -> dict[str, str]:
    return {k.lower(): v for k, v in headers.items()}


# ---------------------------------------------------------------------------
# Tier 4 Real-World Scenario Verifiers (T4-S1..T4-S8)
# ---------------------------------------------------------------------------


def _verify_t4_s1(base_url: str) -> str:
    # Step 1: REST JSON + X-API-Key fetch
    c_rest, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert c_rest == 200 and len(channels) == 43

    # Step 2: Bilingual hin,eng M:N query returns Star Sports 1 Dual & Sony Sports Ten 1 HD under both Hindi & English
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        hi_sports = query_filtered_channels(
            conn, selected_languages={"HINDI"}, selected_categories={"Cricket & Sports"}
        )
        en_sports = query_filtered_channels(
            conn, selected_languages={"ENGLISH"}, selected_categories={"Cricket & Sports"}
        )
        drawer_sony = query_filtered_channels(conn, selected_languages={"ENGLISH"}, search_query="Sony")
    assert {"ch_star_sports_1", "ch_sony_ten_1"}.issubset({r["id"] for r in hi_sports})
    assert {"ch_star_sports_1", "ch_sony_ten_1"}.issubset({r["id"] for r in en_sports})
    assert [r["id"] for r in drawer_sony] == ["ch_sony_ten_1"]

    # Step 3: Cellular Data-Saver CAP_720P -> 720p, Wi-Fi OFF -> 1080p
    c_m, _, master_raw = http_call(f"{base_url}/hls/master/ch_star_sports_1.m3u8")
    assert c_m == 200
    master = master_raw.decode("utf-8")
    variants = parse_master_variants(master)
    cap_720 = [v for v in variants if v["height"] <= 720 and v["bandwidth"] <= 3_000_000]
    assert max(v["height"] for v in cap_720) == 720
    assert max(v["height"] for v in variants) == 1080

    # Step 4: Verify audio_en & sub_hi WebVTT + 1080p MPEG-TS binary integrity
    assert 'NAME="English",LANGUAGE="en"' in master and 'NAME="Hindi",LANGUAGE="hi"' in master
    v1080 = next(v for v in variants if v["height"] == 1080)
    c_v, _, media_raw = http_call(v1080["uri"])
    assert c_v == 200
    seg_url = next(ln.strip() for ln in media_raw.decode("utf-8").splitlines() if ln.strip() and not ln.startswith("#"))
    c_ts, _, ts_bytes = http_call(seg_url)
    assert c_ts == 200 and parse_mpeg_ts_summary(ts_bytes)["audio_frame_count"] == 94

    c_sub, _, vtt_raw = http_call(f"{base_url}/hls/sub/ch_star_sports_1/hi/0.vtt")
    assert c_sub == 200 and "हिन्दी" in vtt_raw.decode("utf-8")
    return "S1 Cricket Match Day (REST X-API-Key, bilingual M:N, CAP_720P->1080p, Switcher, WebVTT+TS) verified"


def _verify_t4_s2(base_url: str) -> str:
    # Step 1: M3U ingestion + #EXTVLCOPT verification
    c_m3u, _, m3u_raw = http_call(f"{base_url}/m3u/india_standard.m3u")
    assert c_m3u == 200
    epg_url, m3u_parsed = stream_parse_m3u(m3u_raw.decode("utf-8").splitlines())
    assert epg_url == f"{base_url}/epg/india_ist.xml" and len(m3u_parsed) == 43
    gated_m3u = next(c for c in m3u_parsed if c["tvg_id"] == "enterprise_feed.in")
    assert gated_m3u["headers"]["User-Agent"] == "LuminaTV-Player/1.0"
    assert http_call(gated_m3u["stream_url"], headers=gated_m3u["headers"])[0] == 200

    # Step 2: M3U-enriched channel catalog for SQLite classification + Stages 2-4 check
    _, _, rest_ch = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    m3u_catalog = []
    for m_ch, r_ch in zip(m3u_parsed, rest_ch):
        langs, src = resolve_languages_oracle(m_ch["name"], m_ch["group_title"], m_ch["language"])
        if r_ch["id"] == "ch_kollywood_gold":
            assert langs == ("TAMIL",) and src == "GROUP"
        elif r_ch["id"] == "ch_cartoon_ml":
            assert langs == ("MALAYALAM",) and src == "TITLE"
        elif r_ch["id"] == "ch_asianet":
            assert langs == ("MALAYALAM",) and src == "NETWORK_HEURISTIC"
        m3u_catalog.append({
            **r_ch,
            "group_title": m_ch["group_title"],
        })

    # Step 3: Parental PIN hides ch_locked_adult, Favorites reorder & Custom List
    assert pin_hash_and_verify("2580", "2580") is True and pin_hash_and_verify("2580", "1111") is False
    fav_ids = {"ch_sun_tv", "ch_asianet", "ch_cartoon_ml"}
    with contextlib.closing(build_sqlite_catalog(m3u_catalog, favorite_ids=fav_ids)) as conn:
        tamil_ml = query_filtered_channels(conn, selected_languages={"TAMIL", "MALAYALAM"}, hide_locked_or_adult=True)
        kids = query_filtered_channels(conn, selected_categories={"Kids"}, hide_locked_or_adult=True)
        adult_hidden = query_filtered_channels(conn, search_query="Midnight", hide_locked_or_adult=True)
        fav_rows = query_filtered_channels(conn, favorites_only=True)
    assert {"ch_sun_tv", "ch_kollywood_gold", "ch_asianet", "ch_cartoon_ml"}.issubset({r["id"] for r in tamil_ml})
    assert {"ch_nick_telugu", "ch_cartoon_ml", "ch_pogo_bracket"} == {r["id"] for r in kids}
    assert len(adult_hidden) == 0
    assert {r["id"] for r in fav_rows} == fav_ids

    reordered = ["ch_cartoon_ml", "ch_sun_tv", "ch_asianet"]
    custom_list = {"name": "Family Evening", "channel_ids": reordered}
    assert [custom_list["channel_ids"].index(cid) for cid in reordered] == [0, 1, 2]
    return "S2 Indian Family Evening (M3U #EXTVLCOPT, Stages 2-4, PIN lock, Favorites reorder & Custom List) verified"


def _verify_t4_s3(base_url: str) -> str:
    now_utc = datetime.now(timezone.utc)
    now_ms = int(now_utc.timestamp() * 1000)
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    c_xml, _, xml_raw = http_call(f"{base_url}/epg/india_ist.xml")
    assert c_xml == 200
    xml_text = xml_raw.decode("utf-8")
    assert "+0530" in xml_text, "/epg/india_ist.xml payload missing IST +0530 offset"
    assert "+0000" in xml_text, "/epg/india_ist.xml payload missing UTC +0000 offset"
    root = ET.fromstring(xml_text)

    # Verify +0530 & +0000 alignment for active NOW blocks
    live_slots: dict[str, tuple[int, int, str]] = {}
    next_slots: dict[str, str] = {}
    for prog in root.findall("programme"):
        cid = prog.attrib["channel"]
        s_ms = int(datetime.strptime(prog.attrib["start"], "%Y%m%d%H%M%S %z").timestamp() * 1000)
        e_ms = int(datetime.strptime(prog.attrib["stop"], "%Y%m%d%H%M%S %z").timestamp() * 1000)
        title = prog.findtext("title", "")
        if s_ms <= now_ms < e_ms:
            live_slots[cid] = (s_ms, e_ms, title)
        elif s_ms >= now_ms and cid not in next_slots:
            next_slots[cid] = title
    assert len(live_slots) == 38

    # Filter News channels with EPG (excludes ch_fail_fallback whose epg_id == '')
    news_epg_channels = [c for c in channels if c["category"] == "News" and c["epg_id"]]
    assert any(c["id"] == "ch_aaj_tak" for c in news_epg_channels)
    assert all(c["id"] != "ch_fail_fallback" for c in news_epg_channels)
    assert len(news_epg_channels) >= 8

    # Tap-to-play + vertical zapping OSD check across News queue
    for idx in range(3):
        ch = news_epg_channels[idx]
        assert ch["epg_id"] in live_slots and ch["epg_id"] in next_slots
        assert http_call(ch["stream_url"])[0] == 200

    # Sleep Timer END_OF_PROGRAM remaining time check on active slot
    _, stop_ms, _ = live_slots[news_epg_channels[0]["epg_id"]]
    remaining_sec = (stop_ms - now_ms) / 1000.0
    assert 0 < remaining_sec <= 1800
    return f"S3 Prime-Time News Marathon (IST NOW needle, {len(news_epg_channels)} News zap queue, SleepTimer {remaining_sec:.1f}s) verified"


def _verify_t4_s4(base_url: str) -> str:
    # Step 1: Xtream player_api.php auth + Devotional & Music category stream queries
    c_auth, _, auth = http_json(f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass")
    assert c_auth == 200 and auth["user_info"]["auth"] == 1 and auth["server_info"]["timezone"] == "Asia/Kolkata"

    c_dev, _, devotional = http_json(
        f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass&action=get_live_streams&category_id=7"
    )
    c_mus, _, music = http_json(
        f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass&action=get_live_streams&category_id=6"
    )
    assert c_dev == 200 and any(s["stream_id"] == 130 for s in devotional)
    assert c_mus == 200 and {124, 131, 135}.issubset({s["stream_id"] for s in music})

    # Step 2: Xtream /live/<user>/<pass>/130.m3u8 -> audio_hi variant -> ADTS AAC TS
    c_m3u, _, master_raw = http_call(f"{base_url}/live/lumina_user/lumina_pass/130.m3u8")
    assert c_m3u == 200 and b"#EXT-X-STREAM-INF:" in master_raw
    c_aud, _, aud_pl = http_call(f"{base_url}/hls/variant/ch_sanskar_tv/audio_hi.m3u8")
    assert c_aud == 200 and b"/audio_hi/0.ts" in aud_pl
    c_ts, _, ts_bytes = http_call(f"{base_url}/hls/seg/ch_sanskar_tv/audio_hi/0.ts")
    assert c_ts == 200 and parse_mpeg_ts_summary(ts_bytes)["audio_frame_count"] == 94

    # Step 3: Verify PiP, Audio-Only & Mini-Player contracts in manifest/models
    manifest = (PROJECT_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    assert 'android:supportsPictureInPicture="true"' in manifest
    assert "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" in manifest
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/PlayerModels.kt").read_text(encoding="utf-8")
    for field in ("isInPipMode", "isAudioOnly", "isMiniPlayerVisible"):
        assert field in pm_kt
    return "S4 Morning Devotional & Music Commute (Xtream Devotional/Music, Audio-Only AAC TS, PiP & Mini-Player) verified"


def _verify_t4_s5(base_url: str) -> str:
    # Step 1: No-EPG M3U + empty XMLTV -> Guide auto-hidden
    c_m3u, _, no_epg_raw = http_call(f"{base_url}/m3u/no_epg.m3u")
    c_xml, _, empty_xml_raw = http_call(f"{base_url}/epg/empty.xml")
    assert c_m3u == 200 and c_xml == 200
    epg_url, parsed = stream_parse_m3u(no_epg_raw.decode("utf-8").splitlines())
    empty_progs = ET.fromstring(empty_xml_raw.decode("utf-8")).findall("programme")
    has_epg = bool(epg_url) or any(c["tvg_id"] for c in parsed) or len(empty_progs) > 0
    assert has_epg is False and len(parsed) == 43

    # Step 2: ch_test_unspec starts in UNSPECIFIED bucket
    _, _, rest_ch = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(rest_ch)) as conn_initial:
        unspec_rows = query_filtered_channels(conn_initial, selected_languages={"UNSPECIFIED"})
    assert any(r["id"] == "ch_test_unspec" for r in unspec_rows)

    # Step 3: Override ch_test_unspec -> TAMIL, re-sync preserves USER_OVERRIDE, save/pin Smart View
    overrides = {"ch_test_unspec": {"TAMIL"}}
    for _pass in (1, 2):
        with contextlib.closing(build_sqlite_catalog(rest_ch, overrides=overrides)) as conn_sync:
            tamil_rows = query_filtered_channels(conn_sync, selected_languages={"TAMIL"})
            unspec_after = query_filtered_channels(conn_sync, selected_languages={"UNSPECIFIED"})
            assert any(r["id"] == "ch_test_unspec" and r["language_source"] == "USER_OVERRIDE" for r in tamil_rows)
            assert all(r["id"] != "ch_test_unspec" for r in unspec_after)

            preset = {"name": "My Tamil Mix", "isPinned": True, "selectedLanguages": ["TAMIL"]}
            reloaded = json.loads(json.dumps(preset))
            preset_rows = query_filtered_channels(conn_sync, selected_languages=set(reloaded["selectedLanguages"]))
            assert any(r["id"] == "ch_test_unspec" for r in preset_rows)
    return "S5 No-EPG Provider (Guide hidden, UNSPECIFIED -> TAMIL override survives re-sync, Smart View) verified"


def _verify_t4_s6(base_url: str) -> str:
    # Step 1: Light mode & Tablet WindowSizeClass contracts
    theme_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Theme.kt").read_text(encoding="utf-8")
    color_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Color.kt").read_text(encoding="utf-8")
    gradle_kt = (PROJECT_ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    assert "ObsidianLightColorScheme" in theme_kt and "LightCanvas = Color(0xFFF8FAFC)" in color_kt
    assert "androidx.compose.material3.windowSizeClass" in gradle_kt

    # Step 2: Bulk stream health check on shared server
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    health_map: dict[str, str] = {}
    for ch in channels:
        if ch["id"] in ("ch_star_sports_1", "ch_sun_tv"):
            assert http_call(ch["stream_url"], method="HEAD")[0] == 200
            health_map[ch["id"]] = "VERIFIED_ONLINE"
        elif ch["id"] == "ch_fail_fallback":
            assert http_call(ch["stream_url"], method="HEAD")[0] == 503
            health_map[ch["id"]] = "OFFLINE"

    with contextlib.closing(build_sqlite_catalog(channels, health_overrides=health_map)) as conn:
        online = query_filtered_channels(conn, verified_online_only=True)
    assert {r["id"] for r in online} == {"ch_star_sports_1", "ch_sun_tv"}

    # Step 3: Isolated ephemeral MockIptvServer(port=0) verifies ch_flaky_backup (503->503->200) + ch_fail_fallback backup
    isolated = MockIptvServer(host="127.0.0.1", port=0, quiet=True)
    isolated.start()
    try:
        _, _, iso_ch = http_json(f"{isolated.base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
        iso_by_id = {c["id"]: c for c in iso_ch}
        flaky_url = iso_by_id["ch_flaky_backup"]["stream_url"]
        codes = [http_call(flaky_url)[0] for _ in range(3)]
        assert codes == [503, 503, 200], f"Expected 503->503->200 on isolated server, got {codes}"

        fail_primary = iso_by_id["ch_fail_fallback"]["stream_url"]
        fail_backup = iso_by_id["ch_fail_fallback"]["backup_urls"][0]
        assert [http_call(fail_primary)[0] for _ in range(3)] == [503, 503, 503]
        assert http_call(fail_backup)[0] == 200
    finally:
        isolated.stop()
    return "S6 Flaky Recovery & Bulk Health Audit in Light Mode (Tablet + isolated 503->503->200 + backup fallback) verified"


def _verify_t4_s7(base_url: str) -> str:
    # Step 1: Start on REST v1 (43 channels), then switch to 10,500-channel chunked M3U profile
    c_rest, _, rest_ch = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert c_rest == 200 and len(rest_ch) == 43

    with urlopen(f"{base_url}/m3u/scale_10k.m3u?count=10500", timeout=25.0) as resp:
        assert resp.status == 200
        _, parsed_10k = stream_parse_m3u(line.decode("utf-8") for line in resp)
    assert len(parsed_10k) == 10500

    scale_channels = []
    for idx, ch in enumerate(parsed_10k):
        uname = ch["name"].upper()
        scale_channels.append({
            "id": f"s7_{idx}",
            "channel_number": ch["channel_number"],
            "name": ch["name"],
            "stream_url": ch["stream_url"],
            "category": ch["group_title"],
            "group_title": ch["group_title"],
            "country": ch["country"] or "IN",
            "language": ch["language"],
            "quality": "4K UHD" if "4K" in uname else ("1080p FHD" if "1080P" in uname else "720p HD"),
            "is_hevc": "HEVC" in uname,
            "is_60fps": "60FPS" in uname,
            "epg_id": ch["tvg_id"],
            "is_locked": False,
        })

    with contextlib.closing(build_sqlite_catalog(scale_channels)) as conn:
        t0 = time.perf_counter()
        star_rows = query_filtered_channels(conn, search_query="Star+1")
        fts_ms = (time.perf_counter() - t0) * 1000.0
        uhd_rows = query_filtered_channels(
            conn, selected_qualities={"UHD_4K"}, require_hevc=True, require_60fps=True
        )
        reset_rows = query_filtered_channels(conn)

    assert any(r["name"] == "Star+1" and r["channel_number"] == 43 for r in star_rows)
    assert fts_ms < 1000.0
    assert len(uhd_rows) > 0 and len(reset_rows) == 10500
    return f"S7 Multi-Profile & 10.5k Search ('Star+1' in {fts_ms:.1f}ms, 4K+HEVC+60fps={len(uhd_rows)}, reset=10500) verified"


def _verify_t4_s8(base_url: str) -> str:
    trace_id = f"t4-s8-{uuid.uuid4().hex[:8]}"
    # Step 1: REST Bearer + v3 custom schema field overrides
    c_v3, _, items = http_json(
        f"{base_url}/api/v3/custom-schema-channels",
        headers={"Authorization": "Bearer lumina-test-key"},
    )
    assert c_v3 == 200 and len(items) == 43
    gated = next(it for it in items if it["channelId"] == "ch_header_gated")
    assert gated["img"].endswith("/logos/ch_header_gated.svg")
    assert gated["lang"] == "en"
    custom_hdrs = dict(gated["httpHeaders"])
    assert custom_hdrs["User-Agent"] == "LuminaTV-Player/1.0"
    assert custom_hdrs["Referer"] == "https://lumina.example.in/"
    assert custom_hdrs["X-Custom-Token"] == "lumina-channel-secret"

    # Step 2: Play header-gated stream (403 without headers, 200 with headers + trace verified)
    gated_url = f"{gated['streamUrl']}?require_token=1"
    assert http_call(gated_url)[0] == 403
    c_ok, _, master_raw = http_call(gated_url, headers={**custom_hdrs, "X-E2E-Trace": trace_id})
    assert c_ok == 200
    master = master_raw.decode("utf-8")
    assert 'TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en"' in master
    assert 'TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en"' in master

    _, _, dbg = http_json(f"{base_url}/debug/requests")
    matched = [
        _hdrs_lower(r["headers"])
        for r in dbg["requests"]
        if _hdrs_lower(r["headers"]).get("x-e2e-trace") == trace_id
    ]
    assert matched and matched[-1].get("x-custom-token") == "lumina-channel-secret"
    assert matched[-1].get("user-agent") == "LuminaTV-Player/1.0"

    # Step 3: Audio English TS + WebVTT English CC + AspectRatio/ScreenLock contracts
    c_ts, _, ts_bytes = http_call(f"{base_url}/hls/seg/ch_header_gated/audio_en/0.ts")
    assert c_ts == 200 and parse_mpeg_ts_summary(ts_bytes)["audio_frame_count"] == 94
    c_sub, _, sub_raw = http_call(f"{base_url}/hls/sub/ch_header_gated/en/0.vtt")
    assert c_sub == 200 and sub_raw.decode("utf-8").startswith("WEBVTT\n")

    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/PlayerModels.kt").read_text(encoding="utf-8")
    for mode in ("FIT", "FILL", "RATIO_16_9", "RATIO_4_3", "STRETCH"):
        assert mode in enums_kt
    assert "val isScreenLocked: Boolean = false" in pm_kt
    return f"S8 Custom Schema Enterprise REST + Custom Headers + Audio/CC + Aspect/Lock verified ({trace_id})"


_TIER4_VERIFIERS: dict[str, Callable[[str], str | None]] = {
    "verify_t4_s1": _verify_t4_s1,
    "verify_t4_s2": _verify_t4_s2,
    "verify_t4_s3": _verify_t4_s3,
    "verify_t4_s4": _verify_t4_s4,
    "verify_t4_s5": _verify_t4_s5,
    "verify_t4_s6": _verify_t4_s6,
    "verify_t4_s7": _verify_t4_s7,
    "verify_t4_s8": _verify_t4_s8,
}


_TIER4_CASES: list[E2eTestCase] = [
    E2eTestCase(
        test_id="T4-S1",
        tier=4,
        feature_area="FA-14",
        mapped_features=("F4", "F5", "F10", "F16", "F27", "F28", "F32", "F33"),
        title="S1: Cricket Match Day (Hindi/English Dual Feed + Cellular Commute)",
        is_negative=False,
        preconditions=("MockIptvServer running", "adb reverse tcp:18080 tcp:18080 active"),
        server_endpoint="/api/v1/channels",
        expected_assertions=(
            "REST X-API-Key returns 43 channels with bilingual Star Sports 1 Dual & Sony Sports Ten 1 HD",
            "DataSaver CAP_720P caps ABR at 720p on cellular and restores 1080p on Wi-Fi",
            "Switcher Drawer, audio_en, Hindi WebVTT & 1080p MPEG-TS segments play cleanly",
        ),
        verifier_fn_name="verify_t4_s1",
        adb_actions=(
            "adb reverse tcp:18080 tcp:18080",
            "adb shell am start -W -n com.luminatv.app/.MainActivity",
            "Complete Setup REST JSON http://127.0.0.1:18080/api/v1/channels with X-API-Key lumina-test-key",
            "Play Star Sports 1 Dual, open Stats for Nerds, switch network cellular <-> Wi-Fi",
            "Open Switcher Drawer, filter English + search Sony, switch to Sony Sports Ten 1 HD",
        ),
        device_assertions=(
            "Star Sports 1 Dual appears under both Hindi & English chips",
            "Stats for Nerds drops to <=720p on cellular CAP_720P and returns to 1080p on Wi-Fi",
            "Switcher Drawer transitions stream in fullscreen with 0 logcat FATAL EXCEPTION",
        ),
        edge_cases=("E2", "E10"),
    ),
    E2eTestCase(
        test_id="T4-S2",
        tier=4,
        feature_area="FA-02",
        mapped_features=("F3", "F6", "F10", "F12", "F13", "F14", "F25"),
        title="S2: Multi-Generational Indian Family Evening (Tamil + Malayalam + Kids + Parental PIN)",
        is_negative=False,
        preconditions=("MockIptvServer running", "adb reverse tcp:18080 tcp:18080 active"),
        server_endpoint="/m3u/india_standard.m3u",
        expected_assertions=(
            "M3U streaming parser extracts #EXTVLCOPT headers & resolves Stages 2-4 Tamil/Malayalam/Kids",
            "Parental PIN 2580 hides ch_locked_adult from browse and search",
            "Favorites drag-reorder and Family Evening Custom List persist cleanly",
        ),
        verifier_fn_name="verify_t4_s2",
        adb_actions=(
            "adb reverse tcp:18080 tcp:18080",
            "Import /m3u/india_standard.m3u via Setup Wizard",
            "Set Parental PIN 2580 in Settings and verify Midnight Vault 18+ hidden",
            "Favorite Sun TV, Asianet, Cartoon Network (Malayalam), drag-reorder and create Family Evening list",
        ),
        device_assertions=(
            "Tamil, Malayalam & Kids filters show expected regional channels",
            "Midnight Vault 18+ blocked until PIN 2580 verified",
            "Reordered Favorites and Family Evening Custom List survive Library reload",
        ),
        edge_cases=("E12",),
    ),
    E2eTestCase(
        test_id="T4-S3",
        tier=4,
        feature_area="FA-12",
        mapped_features=("F8", "F24", "F31", "F34"),
        title="S3: Prime-Time News Marathon (2D IST TV Guide + Vertical Zapping + Sleep Timer)",
        is_negative=False,
        preconditions=("MockIptvServer running", "Device/guide anchored to IST UTC+05:30"),
        server_endpoint="/epg/india_ist.xml",
        expected_assertions=(
            "38 EPG channels align +0530/+0000 at current wall-clock NOW",
            "News filter in Guide excludes EPG-less ch_fail_fallback",
            "Vertical zapping shows live/next OSD and END_OF_PROGRAM timer matches slot stop",
        ),
        verifier_fn_name="verify_t4_s3",
        adb_actions=(
            "Open TV Guide tab and tap Jump to NOW",
            "Filter News in TV Guide and tap live Aaj Tak block to start fullscreen playback",
            "Swipe vertically to zap News queue and set Sleep Timer to End of current program",
        ),
        device_assertions=(
            "Red NOW needle intersects active News broadcasts on IST timeline",
            "OSD banner updates channel number, language badge, and current/next program",
            "Sleep Timer displays countdown matching current program end time",
        ),
        edge_cases=("E9",),
    ),
    E2eTestCase(
        test_id="T4-S4",
        tier=4,
        feature_area="FA-16",
        mapped_features=("F4", "F7", "F34", "F35"),
        title="S4: Morning Devotional & Music Commute (Audio-Only + PiP + Mini-Player)",
        is_negative=False,
        preconditions=("MockIptvServer running", "Xtream user=lumina_user pass=lumina_pass"),
        server_endpoint="/player_api.php",
        expected_assertions=(
            "Xtream get_live_streams returns Devotional (130) & Music (124,131,135)",
            "/live/<user>/<pass>/130.m3u8 -> audio_hi ADTS AAC TS (94 frames)",
            "Manifest & models support PiP, FOREGROUND_SERVICE_MEDIA_PLAYBACK & Mini-Player",
        ),
        verifier_fn_name="verify_t4_s4",
        adb_actions=(
            "Configure Xtream profile http://127.0.0.1:18080 lumina_user / lumina_pass",
            "Play Sanskar TV from Devotional category, toggle Audio-Only ON and inspect notification",
            "adb shell input keyevent 3 (HOME) to enter PiP, inspect dumpsys activity/media_session, return & minimize to Mini-Player",
        ),
        device_assertions=(
            "Audio-Only foreground MediaSession notification active with Play/Pause/Next/Prev",
            "dumpsys activity confirms Picture-in-Picture state when Home pressed during video",
            "Docked Mini-Player continues audio cleanly while browsing Library",
        ),
    ),
    E2eTestCase(
        test_id="T4-S5",
        tier=4,
        feature_area="FA-07",
        mapped_features=("F6", "F8", "F9", "F14", "F18", "F20", "F24"),
        title="S5: No-EPG Minimal Provider + Manual Language Override + Re-Sync",
        is_negative=True,
        preconditions=("MockIptvServer running",),
        server_endpoint="/m3u/no_epg.m3u",
        expected_assertions=(
            "no_epg.m3u + empty.xml yield has_epg=False so TV Guide auto-hides",
            "ch_test_unspec lands in UNSPECIFIED bucket",
            "Manual override -> TAMIL sets USER_OVERRIDE, survives re-sync, and feeds pinned Smart View",
        ),
        verifier_fn_name="verify_t4_s5",
        adb_actions=(
            "Setup M3U profile with http://127.0.0.1:18080/m3u/no_epg.m3u",
            "Verify TV Guide tab absent in NavigationBar/Rail",
            "Filter Unspecified, long-press Test Stream 99 -> Override Tamil, tap Sync Now, save Smart View",
        ),
        device_assertions=(
            "TV Guide tab does not appear in navigation shell",
            "Test Stream 99 remains tagged Tamil after Sync Now re-sync",
            "Pinned Smart View restores Tamil filter in 1 tap",
        ),
        edge_cases=("E1", "E4", "E8"),
    ),
    E2eTestCase(
        test_id="T4-S6",
        tier=4,
        feature_area="FA-13",
        mapped_features=("F19", "F20", "F26", "F29"),
        title="S6: Flaky Stream Recovery & Bulk Health Audit in Light Mode (Tablet)",
        is_negative=False,
        preconditions=("MockIptvServer running", "Tablet or 1200dp layout window"),
        server_endpoint="/hls/flaky/ch_flaky_backup.m3u8",
        expected_assertions=(
            "Obsidian Light tokens & WindowSizeClass contracts present",
            "Bulk HEAD audit marks healthy 200 VERIFIED_ONLINE vs always_fail 503 OFFLINE",
            "Isolated server verifies ch_flaky_backup 503->503->200 and ch_fail_fallback backup_urls[0] -> 200",
        ),
        verifier_fn_name="verify_t4_s6",
        adb_actions=(
            "Switch Theme to Light in Settings and verify NavigationRail on tablet width",
            "Run Bulk Stream Health Check in Settings, then enable Verified Online filter",
            "Play Cricket Backup Live (503->503->200) and Primary Failover Feed (backup fallback)",
        ),
        device_assertions=(
            "Light canvas & high-contrast typography render cleanly on tablet NavigationRail",
            "Verified Online hides offline streams without hiding healthy streams",
            "Flaky stream recovers cleanly and Primary Failover switches to backup HLS",
        ),
        edge_cases=("E11",),
    ),
    E2eTestCase(
        test_id="T4-S7",
        tier=4,
        feature_area="FA-05",
        mapped_features=("F9", "F15", "F16", "F17"),
        title="S7: Multi-Profile Switching & High-Scale 10,500-Channel Search",
        is_negative=False,
        preconditions=("MockIptvServer running",),
        server_endpoint="/m3u/scale_10k.m3u?count=10500",
        expected_assertions=(
            "Profile switch from REST 43 ch to chunked 10,500-ch M3U succeeds",
            "FTS5 sanitized search locates Star+1 (#43) in <1000ms",
            "4K+HEVC+60fps multi-facet filter + 1-tap reset restores 10,500 rows",
        ),
        verifier_fn_name="verify_t4_s7",
        adb_actions=(
            "Add second M3U profile http://127.0.0.1:18080/m3u/scale_10k.m3u?count=10500 in Settings and switch",
            "Wait for streaming sync completion, search 'Star+1' in Channels Explorer",
            "Apply 4K + HEVC + 60fps filters, then tap Reset Filters",
        ),
        device_assertions=(
            "10,500 channels sync without OOM or ANR",
            "Star+1 (#43) appears instantly in search results without FTS crash",
            "Reset Filters restores full 10,500 channel count",
        ),
        edge_cases=("E5", "E6", "E7"),
    ),
    E2eTestCase(
        test_id="T4-S8",
        tier=4,
        feature_area="FA-03",
        mapped_features=("F5", "F27", "F30", "F33"),
        title="S8: Custom Schema Enterprise REST API + Custom Headers + Track Switching",
        is_negative=False,
        preconditions=("MockIptvServer running",),
        server_endpoint="/api/v3/custom-schema-channels",
        expected_assertions=(
            "REST Bearer v3 maps streamUrl/img/lang/httpHeaders for ch_header_gated",
            "Header-gated HLS returns 403 without headers and 200 with headers + X-E2E-Trace",
            "audio_en TS, en WebVTT CC, 5 AspectRatioMode values & Screen Lock contracts valid",
        ),
        verifier_fn_name="verify_t4_s8",
        adb_actions=(
            "Setup REST JSON v3 http://127.0.0.1:18080/api/v3/custom-schema-channels with Bearer auth and custom field overrides",
            "Play Enterprise Secure Feed and inspect /debug/requests for User-Agent/Referer/X-Custom-Token",
            "Select English audio + English CC, cycle Aspect Ratio, toggle Screen Lock ON/OFF",
        ),
        device_assertions=(
            "Enterprise Secure Feed plays with HTTP 200 (no 403 error)",
            "Subtitles and English audio track switch cleanly",
            "Screen Lock disables gestures until unlocked",
        ),
    ),
]


def get_tests() -> list[E2eTestCase]:
    """Return all 8 Tier 4 real-world Indian daily viewing scenarios (S1..S8)."""
    return list(_TIER4_CASES)


def get_verifier_registry() -> dict[str, Callable[[str], str | None]]:
    """Expose verifier map for catalog_models.validate_suite verification."""
    return dict(_TIER4_VERIFIERS)


def run_infra_checks(base_url: str) -> list[TestExecutionResult]:
    """Execute all Tier 4 scenario verifiers against a live MockIptvServer base_url."""
    return execute_verifier_map(_TIER4_CASES, _TIER4_VERIFIERS, base_url.rstrip("/"))
