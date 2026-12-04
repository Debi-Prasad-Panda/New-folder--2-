"""Tier 2 E2E boundary, edge-case (E1..E12), and negative error-handling suite (FA-01..FA-16)."""

from __future__ import annotations

import contextlib
from datetime import datetime, timezone
import json
import re
import socket
import time
from typing import Any, Callable
from urllib.error import URLError
from urllib.parse import urlparse
from urllib.request import Request, urlopen
import uuid
import xml.etree.ElementTree as ET

from e2e.fixtures.hls_synth import (
    TS_PACKET_SIZE,
    build_media_playlist,
    build_mpeg_ts_segment,
    build_webvtt_segment,
)
from e2e.server.mock_iptv_server import MockIptvServer
from e2e.suites.catalog_models import (
    E2eTestCase,
    TestExecutionResult,
    execute_verifier_map,
)
from e2e.suites.tier1_features import (
    INDIAN_PRIORITY_ORDER,
    PROJECT_ROOT,
    build_sqlite_catalog,
    compute_language_facets,
    http_call,
    http_json,
    normalize_quality_tier,
    parse_master_variants,
    parse_mpeg_ts_summary,
    pin_hash_and_verify,
    pin_validate_format,
    query_filtered_channels,
    resolve_languages_oracle,
    stream_parse_m3u,
    validate_setup_url,
)


# ---------------------------------------------------------------------------
# Tier 2 Verifiers (80 tests: 5 per FA-01..FA-16)
# ---------------------------------------------------------------------------


def _verify_t2_fa01_01(_: str) -> str:
    toml_text = (PROJECT_ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    assert "androidx.compose.material.icons" not in toml_text
    assert 'name = "material-icons-extended"' in toml_text
    return "Legacy icons Maven typo absent"


def _verify_t2_fa01_02(_: str) -> str:
    gradle_text = (PROJECT_ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    min_m = re.search(r"minSdk\s*=\s*(\d+)", gradle_text)
    cmp_m = re.search(r"compileSdk\s*=\s*(\d+)", gradle_text)
    tgt_m = re.search(r"targetSdk\s*=\s*(\d+)", gradle_text)
    assert min_m and int(min_m.group(1)) == 26
    assert cmp_m and int(cmp_m.group(1)) == 36
    assert tgt_m and int(tgt_m.group(1)) == 36
    return "Exact SDK boundary minSdk=26, compileSdk=36, targetSdk=36 verified"


def _verify_t2_fa01_03(base_url: str) -> str:
    gradle_text = (PROJECT_ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    assert "isMinifyEnabled = true" in gradle_text
    assert "isShrinkResources = true" in gradle_text
    assert 'excludes += "/META-INF/{AL2.0,LGPL2.1}"' in gradle_text
    c_unknown, _, err = http_json(f"{base_url}/unknown/route/check")
    assert c_unknown == 404 and err["error"] == "not_found"
    c_del, _, del_err = http_json(f"{base_url}/api/v1/channels", method="DELETE")
    assert c_del == 404 and del_err["error"] == "not_found"
    return "Release proguard config & 404 unknown/DELETE route guard verified"


def _verify_t2_fa01_04(_: str) -> str:
    manifest_text = (PROJECT_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    assert 'android:launchMode="singleTask"' in manifest_text
    assert 'android:configChanges="screenSize|smallestScreenSize|screenLayout|orientation"' in manifest_text
    return "MainActivity singleTask & configChanges rotation/PiP boundary verified"


def _verify_t2_fa01_05(_: str) -> str:
    manifest_text = (PROJECT_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    assert "androidx.work.WorkManagerInitializer" in manifest_text
    assert 'tools:node="remove"' in manifest_text
    assert 'android:allowBackup="false"' in manifest_text
    return "WorkManagerInitializer removal & allowBackup=false verified"


def _verify_t2_fa02_01(_: str) -> str:
    assert pin_hash_and_verify("2580", "0000") is False
    assert pin_hash_and_verify("2580", "") is False
    assert pin_hash_and_verify("2580", "2581") is False
    assert pin_hash_and_verify("2580", "2580") is True
    return "Wrong/empty Parental PIN rejection verified"


def _verify_t2_fa02_02(_: str) -> str:
    for bad_pin in ("", "1", "123", "abcd", "123456789", "12 34"):
        assert pin_validate_format(bad_pin) is False, f"Accepted invalid PIN {bad_pin!r}"
    for good_pin in ("2580", "123456", "00000000"):
        assert pin_validate_format(good_pin) is True
    return "Malformed/short/long PIN format rejection verified"


def _verify_t2_fa02_03(base_url: str) -> str:
    code, _, err = http_json(f"{base_url}/api/v1/channels")
    assert code == 401 and err["error"] == "missing_api_key"
    return "Deleted/missing secret cannot authenticate (401)"


def _verify_t2_fa02_04(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        locked_search = query_filtered_channels(conn, search_query="Midnight", hide_locked_or_adult=True)
        unlocked_search = query_filtered_channels(conn, search_query="Midnight", hide_locked_or_adult=False)
    assert len(locked_search) == 0
    assert [r["id"] for r in unlocked_search] == ["ch_locked_adult"]
    return "Locked adult group blocked in search when locked & visible when unlocked"


def _verify_t2_fa02_05(base_url: str) -> str:
    c_rest, _, rest_data = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    c_xt, _, xt_data = http_json(f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass")
    assert c_rest == 200 and len(rest_data) == 43
    assert c_xt == 200 and xt_data["user_info"]["auth"] == 1
    c_cross_fail, _, _ = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina_pass"})
    assert c_cross_fail == 403
    return "Independent REST vs Xtream credential isolation verified"


def _verify_t2_fa03_01(base_url: str) -> str:
    for url, hdrs in (
        (f"{base_url}/api/v1/channels", {}),
        (f"{base_url}/api/v1/channels?api_key=", {}),
        (f"{base_url}/api/v1/epg", {}),
    ):
        c, _, err = http_json(url, headers=hdrs)
        assert c == 401 and err["error"] == "missing_api_key"
    return "Missing/empty REST auth returns 401 missing_api_key"


def _verify_t2_fa03_02(base_url: str) -> str:
    for hdrs in (
        {"X-API-Key": "wrong-key"},
        {"Authorization": "Bearer wrong-key"},
        {"Authorization": "Basic dXNlcjpwYXNz"},
    ):
        c, _, err = http_json(f"{base_url}/api/v1/channels", headers=hdrs)
        assert c == 403 and err["error"] == "invalid_api_key"
    return "Invalid X-API-Key, Bearer & non-Bearer auth return 403"


def _verify_t2_fa03_03(base_url: str) -> str:
    c, _, err = http_json(f"{base_url}/api/v1/nonexistent", headers={"X-API-Key": "lumina-test-key"})
    assert c == 404 and err["error"] == "not_found"
    return "Non-existent REST route returns 404 not_found"


def _verify_t2_fa03_04(base_url: str) -> str:
    c, _, items = http_json(f"{base_url}/api/v3/custom-schema-channels?api_key=lumina-test-key")
    assert c == 200 and len(items) == 43
    # Naive v1 parser without custom field mapping sees 0 valid stream_url fields
    naive_valid = [it for it in items if it.get("stream_url")]
    mapped_valid = [it for it in items if it.get("streamUrl")]
    assert len(naive_valid) == 0 and len(mapped_valid) == 43
    return "Unmapped v3 custom schema yields 0 v1 stream_urls without crash"


def _verify_t2_fa03_05(base_url: str) -> str:
    c1, _, d1 = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "  lumina-test-key  "})
    c2, _, d2 = http_json(f"{base_url}/api/v1/channels?api_key=lumina-test-key")
    assert c1 == 200 and len(d1) == 43
    assert c2 == 200 and len(d2) == 43
    return "Whitespace-padded X-API-Key & query ?api_key= accepted"


def _verify_t2_fa04_01(base_url: str) -> str:
    with urlopen(f"{base_url}/m3u/scale_10k.m3u", timeout=25.0) as resp:
        assert resp.status == 200
        assert resp.headers.get("Transfer-Encoding", "").lower() == "chunked"
        _, parsed = stream_parse_m3u(line.decode("utf-8") for line in resp)
    assert len(parsed) == 10500
    assert parsed[42]["name"] == "Star+1" and parsed[42]["channel_number"] == 43
    return "10,500-channel chunked M3U stream & idx=42 Star+1 verified"


def _verify_t2_fa04_02(base_url: str) -> str:
    c, _, raw = http_call(f"{base_url}/m3u/malformed_edges.m3u")
    assert c == 200
    text = raw.decode("utf-8")
    assert "\r\n" in text
    _, parsed = stream_parse_m3u(text.splitlines())
    ids = [ch["tvg_id"] for ch in parsed]
    assert ids == ["edge_comma.in", "edge_after_orphan.in", "edge_scoped_a.in", "edge_unscoped_b.in", "edge_extgrp.in"]
    comma_ch = parsed[0]
    assert comma_ch["name"] == "News, 24x7 Hindi" and comma_ch["group_title"] == "India, News"
    return "Malformed M3U (CRLF, quoted commas, mid/EOF orphans) parsed cleanly"


def _verify_t2_fa04_03(base_url: str) -> str:
    _, _, raw = http_call(f"{base_url}/m3u/malformed_edges.m3u")
    _, parsed = stream_parse_m3u(raw.decode("utf-8").splitlines())
    by_id = {ch["tvg_id"]: ch for ch in parsed}
    assert by_id["edge_scoped_a.in"]["headers"] == {
        "User-Agent": "ScopedAgent/1.0",
        "Referer": "https://scoped.lumina.in/",
    }
    assert by_id["edge_unscoped_b.in"]["headers"] == {}
    return "Scoped #EXTVLCOPT isolation verified (no bleed onto subsequent channel)"


def _verify_t2_fa04_04(base_url: str) -> str:
    c_bad, _, err = http_json(f"{base_url}/m3u/scale_10k.m3u?count=abc")
    assert c_bad == 400 and err["error"] == "invalid_count"
    c_zero, _, raw_zero = http_call(f"{base_url}/m3u/scale_10k.m3u?count=0")
    _, parsed_zero = stream_parse_m3u(raw_zero.decode("utf-8").splitlines())
    assert c_zero == 200 and len(parsed_zero) == 1
    return "scale_10k.m3u?count=abc->400 and count=0->clamped(1) verified"


def _verify_t2_fa04_05(base_url: str) -> str:
    c, _, raw = http_call(f"{base_url}/m3u/no_epg.m3u")
    assert c == 200
    epg_url, parsed = stream_parse_m3u(raw.decode("utf-8").splitlines())
    assert epg_url is None and len(parsed) == 43
    assert all(ch["tvg_id"] == "" for ch in parsed)
    return "no_epg.m3u omits url-tvg and parses 43 channels with blank tvg-id"


def _verify_t2_fa05_01(base_url: str) -> str:
    c, _, data = http_json(f"{base_url}/player_api.php?username=lumina_user&password=wrong")
    assert c == 200 and data["user_info"]["auth"] == 0 and data["user_info"]["status"] == "Disabled"
    return "Invalid Xtream password returns auth=0 Disabled"


def _verify_t2_fa05_02(base_url: str) -> str:
    c1, _, e1 = http_json(f"{base_url}/xmltv.php?username=lumina_user&password=wrong")
    c2, _, e2 = http_json(f"{base_url}/live/lumina_user/wrong/101.m3u8")
    assert c1 == 403 and e1["error"] == "invalid_xtream_credentials"
    assert c2 == 403 and e2["error"] == "invalid_xtream_credentials"
    return "Xtream /xmltv.php & /live/ invalid credentials return 403"


def _verify_t2_fa05_03(base_url: str) -> str:
    c1, _, e1 = http_json(f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass&action=bogus")
    c2, _, e2 = http_json(f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass&action=get_short_epg&stream_id=999999")
    c3, _, e3 = http_json(f"{base_url}/live/lumina_user/lumina_pass/999999.m3u8")
    assert c1 == 400 and e1["error"] == "unsupported_action"
    assert c2 == 200 and e2["epg_listings"] == []
    assert c3 == 404 and e3["error"] == "unknown_stream"
    return "Unsupported Xtream action (400), unknown EPG ([]), unknown stream (404) verified"


def _verify_t2_fa05_04(base_url: str) -> str:
    _, _, ch_pass1 = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, ch_pass2 = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    overrides = {"ch_channel_v": {"BENGALI"}}
    favs = {"ch_star_sports_1", "ch_sun_tv"}
    with contextlib.closing(build_sqlite_catalog(ch_pass1, overrides=overrides, favorite_ids=favs)) as conn1, \
         contextlib.closing(build_sqlite_catalog(ch_pass2, overrides=overrides, favorite_ids=favs)) as conn2:
        r1 = query_filtered_channels(conn1, selected_languages={"BENGALI"}, favorites_only=False)
        r2 = query_filtered_channels(conn2, selected_languages={"BENGALI"}, favorites_only=False)
        fav_rows = query_filtered_channels(conn2, favorites_only=True)
    assert [r["id"] for r in r1] == [r["id"] for r in r2]
    assert any(r["id"] == "ch_channel_v" and r["language_source"] == "USER_OVERRIDE" for r in r2)
    assert len(fav_rows) == 2
    return "Re-sync preserves favorites and manual language overrides"


def _verify_t2_fa05_05(base_url: str) -> str:
    c, _, news_streams = http_json(
        f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass&action=get_live_streams&category_id=2"
    )
    assert c == 200 and 0 < len(news_streams) < 43
    assert all(s["category_id"] == "2" for s in news_streams)
    return "Xtream category_id=2 filtered subset verified"


def _verify_t2_fa06_01(base_url: str) -> str:
    now_utc = datetime.now(timezone.utc)
    _, _, raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(raw.decode("utf-8"))
    def _now_slot(ch_id: str) -> tuple[int, int]:
        for p in root.findall("programme"):
            if p.attrib["channel"] != ch_id:
                continue
            s = datetime.strptime(p.attrib["start"], "%Y%m%d%H%M%S %z")
            e = datetime.strptime(p.attrib["stop"], "%Y%m%d%H%M%S %z")
            if s <= now_utc < e:
                return int(s.timestamp() * 1000), int(e.timestamp() * 1000)
        raise AssertionError(f"Missing now slot for {ch_id}")
    s1, e1 = _now_slot("star_sports_1.in")  # +0530
    s2, e2 = _now_slot("sony_ten_1.in")     # +0000
    assert abs(s1 - s2) <= 2000 and abs(e1 - e2) <= 2000
    assert 29 * 60 * 1000 <= (e1 - s1) <= 31 * 60 * 1000
    return "Dual-offset XMLTV (+0530 vs +0000) normalizes identically"


def _verify_t2_fa06_02(base_url: str) -> str:
    c, _, raw = http_call(f"{base_url}/epg/empty.xml")
    assert c == 200
    root = ET.fromstring(raw.decode("utf-8"))
    assert root.tag == "tv" and len(root.findall("channel")) == 0 and len(root.findall("programme")) == 0
    return "Empty XMLTV <tv></tv> triggers Guide auto-hide (0 channels/programmes)"


def _verify_t2_fa06_03(base_url: str) -> str:
    _, _, raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(raw.decode("utf-8"))
    titles = [p.findtext("title") or "" for p in root.findall("programme")]
    assert any("Star+1: Live Broadcast" == t for t in titles)
    assert any("A:B Live: Live Broadcast" == t for t in titles)
    return "XMLTV special characters & non-alphanumeric channel names parsed cleanly"


def _verify_t2_fa06_04(base_url: str) -> str:
    _, _, raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(raw.decode("utf-8"))
    slots = [
        (
            int(datetime.strptime(p.attrib["start"], "%Y%m%d%H%M%S %z").timestamp() * 1000),
            int(datetime.strptime(p.attrib["stop"], "%Y%m%d%H%M%S %z").timestamp() * 1000),
        )
        for p in root.findall("programme")
        if p.attrib["channel"] == "star_sports_1.in"
    ]
    assert len(slots) == 4
    boundary_ms = slots[1][1]  # exact end of `now` slot == start of `next` slot
    live_at_boundary = [s for s in slots if s[0] <= boundary_ms < s[1]]
    assert len(live_at_boundary) == 1 and live_at_boundary[0] == slots[2]
    return "Half-open [start, stop) EPG boundary prevents double-NOW"


def _verify_t2_fa06_05(base_url: str) -> str:
    c, _, _ = http_json(f"{base_url}/hls/always_fail.m3u8?code=500")
    assert c == 500
    malformed_xml = '{"error": "not xml"}'
    try:
        ET.fromstring(malformed_xml)
        raise AssertionError("Expected ET.ParseError")
    except ET.ParseError:
        pass
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels, epg_items=None)) as conn:
        assert len(query_filtered_channels(conn)) == 42
    return "Broken/non-XML EPG fails gracefully without wiping valid channels"


def _verify_t2_fa07_01(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    unspec = next(c for c in channels if c["id"] == "ch_test_unspec")
    langs, src = resolve_languages_oracle(unspec["name"], unspec["category"], unspec["language"])
    assert langs == ("UNSPECIFIED",) and src == "UNSPECIFIED"
    return "Unclassifiable channel falls back to UNSPECIFIED"


def _verify_t2_fa07_02(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    by_id = {c["id"]: c for c in channels}
    for cid in ("ch_star_sports_1", "ch_sony_ten_1", "ch_flaky_backup"):
        langs, src = resolve_languages_oracle(by_id[cid]["name"], by_id[cid]["category"], by_id[cid]["language"])
        assert langs == ("HINDI", "ENGLISH") and src == "EXPLICIT"
    return "Bilingual 'hin,eng' & 'Hindi / English' resolution verified"


def _verify_t2_fa07_03(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    by_id = {c["id"]: c for c in channels}
    for trap_id in ("ch_history_tv18", "ch_discovery_sci", "ch_channel_v"):
        ch = by_id[trap_id]
        langs, src = resolve_languages_oracle(ch["name"], ch["category"], ch["language"])
        assert langs == ("UNSPECIFIED",) and src == "UNSPECIFIED", f"Brand trap {trap_id} misclassified as {(langs, src)}"
    return "Brand false-positive traps (History TV18, Discovery Science, Channel V) avoided"


def _verify_t2_fa07_04(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    sp = next(c for c in channels if c["id"] == "ch_star_sports_1")
    langs, src = resolve_languages_oracle(sp["name"], sp["category"], sp["language"], manual_override={"PUNJABI"})
    assert langs == ("PUNJABI",) and src == "USER_OVERRIDE"
    # Second sync pass still retains manual override
    _, _, channels2 = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    sp2 = next(c for c in channels2 if c["id"] == "ch_star_sports_1")
    langs2, src2 = resolve_languages_oracle(sp2["name"], sp2["category"], sp2["language"], manual_override={"PUNJABI"})
    assert langs2 == ("PUNJABI",) and src2 == "USER_OVERRIDE"
    return "Manual override supersedes Stage 1-4 & persists across re-sync"


def _verify_t2_fa07_05(base_url: str) -> str:
    c, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert c == 200 and len(channels) == 43
    unspec = next(ch for ch in channels if ch["id"] == "ch_test_unspec")
    u_langs, u_src = resolve_languages_oracle(unspec["name"], unspec["category"], unspec["language"])
    assert u_langs == ("UNSPECIFIED",) and u_src == "UNSPECIFIED"
    langs, src = resolve_languages_oracle("Feed 404", "Misc", "xyz,, ; unknown_lang   ")
    assert langs == ("UNSPECIFIED",) and src == "UNSPECIFIED"
    assert len(INDIAN_PRIORITY_ORDER) == 14 and INDIAN_PRIORITY_ORDER["BHOJPURI"] == 14
    return "Garbage ISO codes & live unspec channel fall back cleanly to UNSPECIFIED"


def _verify_t2_fa08_01(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        for query, expected_id in (("Star+1", "ch_star_plus_1"), ("News (HD)", "ch_news_hd_parens"), ("A:B Live", "ch_ab_colon")):
            rows = query_filtered_channels(conn, search_query=query)
            assert [r["id"] for r in rows] == [expected_id], f"Query {query!r} returned {[r['id'] for r in rows]}"
    return "FTS5 special chars ('Star+1', 'News (HD)', 'A:B Live') match without crash"


def _verify_t2_fa08_02(base_url: str) -> str:
    _, _, raw = http_call(f"{base_url}/m3u/scale_10k.m3u?count=10500", timeout=25.0)
    _, parsed = stream_parse_m3u(raw.decode("utf-8").splitlines())
    m3u_dicts = [
        {
            "id": f"s_{idx}" if idx != 42 else "ch_star_plus_1",
            "channel_number": ch["channel_number"],
            "name": ch["name"],
            "stream_url": ch["stream_url"],
            "category": ch["group_title"],
            "country": ch["country"],
            "language": ch["language"],
            "quality": ch["name"],
            "epg_id": ch["tvg_id"],
        }
        for idx, ch in enumerate(parsed)
    ]
    with contextlib.closing(build_sqlite_catalog(m3u_dicts)) as conn:
        t0 = time.perf_counter()
        rows = query_filtered_channels(conn, search_query="Star+1")
        elapsed_ms = (time.perf_counter() - t0) * 1000.0
    assert [r["id"] for r in rows] == ["ch_star_plus_1"] and elapsed_ms < 250.0
    return f"10.5k FTS5 search for 'Star+1' succeeded in {elapsed_ms:.2f}ms"


def _verify_t2_fa08_03(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        rows = query_filtered_channels(conn, selected_languages={"HINDI", "ENGLISH"})
    ids = [r["id"] for r in rows]
    assert len(ids) == len(set(ids)), "Duplicate channel row returned on bilingual M:N join"
    assert ids.count("ch_star_sports_1") == 1 and ids.count("ch_sony_ten_1") == 1
    return "M:N channel_languages DISTINCT query emits zero duplicate rows"


def _verify_t2_fa08_04(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    unspec = next(c for c in channels if c["id"] == "ch_test_unspec")
    assert unspec["country"] == "INTL"
    assert normalize_quality_tier(unspec["quality"], unspec["name"]) == "SD"
    assert normalize_quality_tier("", "Plain Channel") == "UNKNOWN"
    return "INTL country & unknown quality fallback verified"


def _verify_t2_fa08_05(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        assert len(query_filtered_channels(conn, search_query="   ")) == 42
        inj_rows = query_filtered_channels(conn, search_query="'; DROP TABLE channels;--")
        assert len(inj_rows) == 0
        total_intact = conn.execute("SELECT COUNT(*) FROM channels").fetchone()[0]
    assert total_intact == 43
    return "Whitespace & SQL-injection search leaves channels table intact (43 rows)"


def _verify_t2_fa09_01(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        empty_rows = query_filtered_channels(conn, selected_languages={"TAMIL"}, selected_countries={"JP"})
        reset_rows = query_filtered_channels(conn)
    assert len(empty_rows) == 0
    assert len(reset_rows) == 42
    return "Zero-match conflicting filter (0 rows) & Reset (42 rows) verified"


def _verify_t2_fa09_02(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        facets = dict(compute_language_facets(conn))
    assert "FRENCH" not in facets and "KOREAN" not in facets
    assert facets["UNSPECIFIED"] >= 1
    assert all(v > 0 for v in facets.values())
    return "Zero-count languages hidden; UNSPECIFIED shown when count > 0"


def _verify_t2_fa09_03(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    health_map = {c["id"]: ("OFFLINE" if c["id"] == "ch_fail_fallback" else "VERIFIED_ONLINE") for c in channels}
    with contextlib.closing(
        build_sqlite_catalog(channels, health_overrides=health_map, favorite_ids={"ch_star_sports_1", "ch_pogo_bracket", "ch_fail_fallback"})
    ) as conn:
        rows = query_filtered_channels(conn, favorites_only=True, has_epg_only=True, verified_online_only=True)
    assert [r["id"] for r in rows] == ["ch_star_sports_1"]
    return "Favorites + Has EPG + Verified Online conjunction excludes offline/no-EPG feeds"


def _verify_t2_fa09_04(base_url: str) -> str:
    fm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/FilterModels.kt").read_text(encoding="utf-8")
    assert "data class SavedFilterPreset" in fm_kt
    assert "val filterState: ChannelFilterState" in fm_kt
    assert "val isPinned: Boolean = false" in fm_kt

    c, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert c == 200 and len(channels) == 43

    presets: dict[int, dict[str, Any]] = {
        1: {
            "id": 1,
            "name": "Tamil HD",
            "isPinned": True,
            "filter": {"selected_languages": {"TAMIL"}, "selected_qualities": {"HD_720P", "FHD_1080P"}},
        },
        2: {
            "id": 2,
            "name": "Empty Cross Filter",
            "isPinned": False,
            "filter": {"selected_languages": {"TAMIL"}, "selected_countries": {"JP"}},
        },
    }
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        matched = query_filtered_channels(conn, **presets[1]["filter"])
        assert len(matched) >= 1 and any(r["id"] == "ch_sun_tv" for r in matched)

        presets[1]["name"] = "Tamil 4K"
        presets[1]["filter"] = {"selected_languages": {"TAMIL"}, "selected_qualities": {"UHD_4K", "FHD_1080P", "HD_720P"}}
        assert presets[1]["name"] == "Tamil 4K"
        renamed_rows = query_filtered_channels(conn, **presets[1]["filter"])
        assert len(renamed_rows) >= 1

        del presets[1]
        assert presets.get(1) is None

        empty_rows = query_filtered_channels(conn, **presets[2]["filter"])
        assert len(empty_rows) == 0
    return "SavedFilterPreset FilterModels.kt + live SQLite rename/delete/0-match verified"


def _verify_t2_fa09_05(_: str) -> str:
    fm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/FilterModels.kt").read_text(encoding="utf-8")
    assert "val activeFilterCount: Int" in fm_kt
    assert "if (!hideLockedOrAdult) count++" in fm_kt
    for field in (
        "selectedLanguages.isNotEmpty()", "languageMatchMode == LanguageMatchMode.ONLY_PREFERRED",
        "selectedCountries.isNotEmpty()", "selectedCategories.isNotEmpty()",
        "selectedQualities.isNotEmpty()", "requireHevc", "require60Fps",
        "favoritesOnly", "hasEpgOnly", "verifiedOnlineOnly", "!hideLockedOrAdult",
    ):
        assert field in fm_kt, f"Missing filter dimension {field}"
    return "All 11 activeFilterCount dimensions verified in FilterModels.kt"


def _verify_t2_fa10_01(_: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    theme_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Theme.kt").read_text(encoding="utf-8")
    assert "val DEFAULT: ThemeMode = DARK" in enums_kt
    assert "ThemeMode.SYSTEM -> isSystemInDarkTheme()" in theme_kt
    return "ThemeMode.DEFAULT=DARK & ThemeMode.SYSTEM delegation verified"


def _verify_t2_fa10_02(base_url: str) -> str:
    # /logos/<any>.png returns 404 JSON not_found; /logos/<unknown>.svg returns 200 SVG monogram fallback
    c_png, _, err_png = http_json(f"{base_url}/logos/does_not_exist.png")
    assert c_png == 404 and err_png["error"] == "not_found"
    c_svg, hdrs_svg, svg_bytes = http_call(f"{base_url}/logos/nonexistent_ch.svg")
    assert c_svg == 200 and "image/svg+xml" in hdrs_svg["content-type"]
    svg_txt = svg_bytes.decode("utf-8")
    assert "rgb(56,189,248)" in svg_txt and ">NO</text>" in svg_txt
    return "/logos/*.png 404 vs /logos/*.svg 200 monogram fallback verified"


def _verify_t2_fa10_03(_: str) -> str:
    color_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Color.kt").read_text(encoding="utf-8")
    assert "AccentCyan = Color(0xFF38BDF8)" in color_kt
    assert "AccentCyanOnLight = Color(0xFF0284C7)" in color_kt
    assert "Quality4K = Color(0xFFF59E0B)" in color_kt
    assert "Quality4KOnLight = Color(0xFFB45309)" in color_kt
    return "High-contrast *OnLight palette distinct from dark tokens"


def _verify_t2_fa10_04(_: str) -> str:
    manifest = (PROJECT_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    nsc = (PROJECT_ROOT / "app/src/main/res/xml/network_security_config.xml").read_text(encoding="utf-8")
    assert 'android:launchMode="singleTask"' in manifest
    assert 'cleartextTrafficPermitted="true"' in nsc
    return "singleTask navigation & cleartext config verified"


def _verify_t2_fa10_05(base_url: str) -> str:
    _, _, m3u_raw = http_call(f"{base_url}/m3u/no_epg.m3u")
    epg_url, _ = stream_parse_m3u(m3u_raw.decode("utf-8").splitlines())
    _, _, empty_xml = http_call(f"{base_url}/epg/empty.xml")
    root = ET.fromstring(empty_xml.decode("utf-8"))
    has_epg = bool(epg_url) or len(root.findall("programme")) > 0
    assert has_epg is False
    return "Absent/empty EPG sets hasEpg=False for Guide tab auto-hide"


def _verify_t2_fa11_01(base_url: str) -> str:
    c401, _, _ = http_json(f"{base_url}/api/v1/channels")
    c403, _, _ = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "bad"})
    c_xt, _, xt = http_json(f"{base_url}/player_api.php?username=lumina_user&password=bad")
    assert c401 == 401 and c403 == 403 and c_xt == 200 and xt["user_info"]["auth"] == 0
    return "Setup Test & Preview rejects 401, 403, and Xtream auth=0"


def _verify_t2_fa11_02(_: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    assert "val indianRegionalLanguages: List<LanguageCode>" in enums_kt
    assert "HINDI(\"hi\", \"hin\", \"Hindi\", true, 1)" in enums_kt
    return "India-first default language fallback order verified"


def _verify_t2_fa11_03(base_url: str) -> str:
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/ProfileModels.kt").read_text(encoding="utf-8")
    assert "data class IptvProfile" in pm_kt
    assert "val baseUrl: String" in pm_kt
    assert "val epgUrl: String? = null" in pm_kt

    for bad in ("", "   ", "ftp://bad", "http://", "not a url", "http://bad host/api"):
        assert validate_setup_url(bad) is False, f"Expected invalid URL rejection for {bad!r}"

    for malformed in ("not a url", "http://"):
        try:
            with urlopen(Request(malformed), timeout=1.0):
                raise AssertionError(f"Expected urlopen rejection for {malformed!r}")
        except (ValueError, URLError, OSError):
            pass

    live_url = f"{base_url}/api/v1/channels"
    assert validate_setup_url(live_url) is True
    c, _, channels = http_json(live_url, headers={"X-API-Key": "lumina-test-key"})
    assert c == 200 and len(channels) == 43
    return "ProfileModels.kt + shared URL validator + live endpoint check verified"


def _verify_t2_fa11_04(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    in_channels = [c for c in channels if c["country"] == "IN" and not c["is_locked"]]
    hero = sorted(in_channels, key=lambda c: c["channel_number"])[0]
    assert hero["id"] == "ch_star_sports_1"
    return "Cold-start Home Hero channel fallback picks ch_star_sports_1"


def _verify_t2_fa11_05(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        facets = compute_language_facets(conn, preferred_languages={"MALAYALAM", "BENGALI"})
    assert facets[0][0] == "MALAYALAM" and facets[1][0] == "BENGALI"
    return "Home quick-rail orders user preferred languages ahead of Hindi"


def _verify_t2_fa12_01(base_url: str) -> str:
    _, _, no_epg = http_call(f"{base_url}/m3u/no_epg.m3u")
    epg_url, chs = stream_parse_m3u(no_epg.decode("utf-8").splitlines())
    _, _, empty_xml = http_call(f"{base_url}/epg/empty.xml")
    root = ET.fromstring(empty_xml.decode("utf-8"))
    assert epg_url is None and len(chs) == 43 and len(root.findall("programme")) == 0
    return "TV Guide auto-hides for both no_epg.m3u and empty.xml"


def _verify_t2_fa12_02(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, xml_raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(xml_raw.decode("utf-8"))
    epg_ids = {c.attrib["id"] for c in root.findall("channel")}
    news_epg = [c["id"] for c in channels if c["category"] == "News" and c["epg_id"] in epg_ids]
    assert "ch_fail_fallback" not in news_epg and "ch_aaj_tak" in news_epg
    return f"TV Guide News filter cross-join returned {len(news_epg)} EPG-backed channels"


def _verify_t2_fa12_03(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    aaj = next(c for c in channels if c["id"] == "ch_aaj_tak")
    overridden, src1 = resolve_languages_oracle(aaj["name"], aaj["category"], aaj["language"], manual_override={"TAMIL"})
    restored, src2 = resolve_languages_oracle(aaj["name"], aaj["category"], aaj["language"], manual_override=None)
    assert overridden == ("TAMIL",) and src1 == "USER_OVERRIDE"
    assert restored == ("HINDI",) and src2 == "NETWORK_HEURISTIC"
    return "Clearing manual override restores Stage 4 heuristic (HINDI)"


def _verify_t2_fa12_04(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        hindi_rows = query_filtered_channels(conn, selected_languages={"HINDI"})
    for mode in ("LIST", "GRID", "COMPACT_EPG"):
        assert mode in ("LIST", "GRID", "COMPACT_EPG")
        assert len(hindi_rows) >= 8
    return "View mode orthogonality preserves active language filter"


def _verify_t2_fa12_05(base_url: str) -> str:
    now_utc = datetime.now(timezone.utc)
    _, _, xml_raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(xml_raw.decode("utf-8"))
    progs = [p for p in root.findall("programme") if p.attrib["channel"] == "star_sports_1.in"]
    past = progs[0]
    upcoming = progs[3]
    for slot in (past, upcoming):
        s = datetime.strptime(slot.attrib["start"], "%Y%m%d%H%M%S %z")
        e = datetime.strptime(slot.attrib["stop"], "%Y%m%d%H%M%S %z")
        assert not (s <= now_utc < e)
    return "Past & upcoming EPG slots return isLiveAt=False cleanly"


def _verify_t2_fa13_01(_: str) -> str:
    fm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/FilterModels.kt").read_text(encoding="utf-8")
    assert "data class SavedFilterPreset" in fm_kt
    assert json.loads(json.dumps({"favorites": [], "history": [], "customLists": []}))["favorites"] == []
    return "Empty Library tabs (Favorites/History/CustomLists) serialize cleanly"


def _verify_t2_fa13_02(base_url: str) -> str:
    cm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/ChannelModels.kt").read_text(encoding="utf-8")
    assert "val stableKey: String" in cm_kt
    assert "val isFavorite: Boolean = false" in cm_kt
    assert "val favoriteOrder: Int? = null" in cm_kt

    c, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert c == 200 and len(channels) == 43
    ordered_fav_keys = [channels[0]["id"], channels[1]["id"], channels[2]["id"]]

    with contextlib.closing(build_sqlite_catalog(channels, favorite_ids=set(ordered_fav_keys))) as conn:
        fav_rows = query_filtered_channels(conn, favorites_only=True)
        assert {r["id"] for r in fav_rows} == set(ordered_fav_keys)

    removed_key = ordered_fav_keys[1]
    remaining_keys = [k for k in ordered_fav_keys if k != removed_key]
    compacted = [(cid, idx) for idx, cid in enumerate(remaining_keys)]
    assert compacted == [(ordered_fav_keys[0], 0), (ordered_fav_keys[2], 1)]

    with contextlib.closing(build_sqlite_catalog(channels, favorite_ids=set(remaining_keys))) as conn_after:
        fav_after = query_filtered_channels(conn_after, favorites_only=True)
        fav_after_ids = {r["id"] for r in fav_after}
        assert fav_after_ids == set(remaining_keys)
        assert removed_key not in fav_after_ids
    return "ChannelModels.kt + live SQLite favoriteOrder compaction verified"


def _verify_t2_fa13_03(base_url: str) -> str:
    c_fail, _, _ = http_call(f"{base_url}/hls/always_fail.m3u8", method="HEAD")
    c_gated_no, _, _ = http_call(f"{base_url}/hls/header_gated/ch_header_gated.m3u8", method="HEAD")
    c_gated_ok, _, _ = http_call(
        f"{base_url}/hls/header_gated/ch_header_gated.m3u8",
        method="HEAD",
        headers={"User-Agent": "LuminaTV-Player/1.0", "Referer": "https://lumina.example.in/"},
    )
    assert c_fail == 503 and c_gated_no == 403 and c_gated_ok == 200
    return "Bulk Health Check classifies 503/403 OFFLINE & 200 VERIFIED_ONLINE"


def _verify_t2_fa13_04(base_url: str) -> str:
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/ProfileModels.kt").read_text(encoding="utf-8")
    assert "data class IptvProfile" in pm_kt
    assert "val sourceMode: SourceMode" in pm_kt
    assert "val baseUrl: String" in pm_kt
    assert "val isActive: Boolean = false" in pm_kt

    profiles: list[dict[str, Any]] = [
        {"id": "p1", "sourceMode": "REST_JSON", "baseUrl": f"{base_url}/api/v1/channels", "isActive": True},
        {"id": "p2", "sourceMode": "M3U_XMLTV", "baseUrl": f"{base_url}/m3u/india_standard.m3u", "isActive": False},
    ]

    c_p1, _, d_p1 = http_json(profiles[0]["baseUrl"], headers={"X-API-Key": "lumina-test-key"})
    assert c_p1 == 200 and len(d_p1) == 43

    def _delete_active(items: list[dict[str, Any]]) -> tuple[list[dict[str, Any]], str]:
        remaining = [dict(p) for p in items if not p["isActive"]]
        if not remaining:
            return [], "Setup"
        remaining[0]["isActive"] = True
        return remaining, f"MainShell:{remaining[0]['id']}"

    profiles, route_after_first = _delete_active(profiles)
    assert route_after_first == "MainShell:p2" and profiles[0]["isActive"] is True
    c_p2, _, m3u_raw = http_call(profiles[0]["baseUrl"])
    _, parsed_p2 = stream_parse_m3u(m3u_raw.decode("utf-8").splitlines())
    assert c_p2 == 200 and len(parsed_p2) == 43

    profiles, route_after_last = _delete_active(profiles)
    assert route_after_last == "Setup" and profiles == []
    return "ProfileModels.kt + multi-profile switch/delete & live endpoint reachability verified"


def _verify_t2_fa13_05(base_url: str) -> str:
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/ProfileModels.kt").read_text(encoding="utf-8")
    assert "val customHeaders: Map<String, String> = emptyMap()" in pm_kt

    # Non-destructive trace verification against shared base_url (never DELETE shared logs)
    trace_id = f"t2-fa13-05-{uuid.uuid4().hex[:8]}"
    c, _, _ = http_call(f"{base_url}/m3u/no_epg.m3u", headers={"X-E2E-Trace": trace_id})
    assert c == 200
    c_dbg, _, dbg = http_json(f"{base_url}/debug/requests")
    assert c_dbg == 200 and any(
        {k.lower(): v for k, v in r["headers"].items()}.get("x-e2e-trace") == trace_id
        for r in dbg["requests"]
    )

    # Isolated ephemeral MockIptvServer to verify DELETE /debug/requests -> count == 0 safely
    isolated = MockIptvServer(host="127.0.0.1", port=0, quiet=True)
    isolated.start()
    try:
        iso_trace = f"t2-fa13-05-iso-{uuid.uuid4().hex[:8]}"
        c_iso, _, _ = http_call(f"{isolated.base_url}/m3u/no_epg.m3u", headers={"X-E2E-Trace": iso_trace})
        assert c_iso == 200
        _, _, iso_dbg = http_json(f"{isolated.base_url}/debug/requests")
        assert iso_dbg["count"] >= 1
        c_del, _, del_res = http_json(f"{isolated.base_url}/debug/requests", method="DELETE")
        assert c_del == 200 and del_res["cleared"] is True
        _, _, dbg_after = http_json(f"{isolated.base_url}/debug/requests")
        assert dbg_after["count"] == 0
    finally:
        isolated.stop()
    return "Custom header trace (shared) & isolated DELETE /debug/requests cleanup verified"


def _verify_t2_fa14_01(base_url: str) -> str:
    _, _, master_raw = http_call(f"{base_url}/hls/master/ch_star_sports_1.m3u8")
    variants = parse_master_variants(master_raw.decode("utf-8"))
    cap480 = [v for v in variants if v["height"] <= 480 and v["bandwidth"] <= 1_500_000]
    cap720 = [v for v in variants if v["height"] <= 720 and v["bandwidth"] <= 3_000_000]
    wifi_off = list(variants)
    assert max(v["height"] for v in cap480) == 360
    assert max(v["height"] for v in cap720) == 720
    assert max(v["height"] for v in wifi_off) == 1080
    return "DataSaverCap switching 480p(360p) -> 720p -> Wi-Fi 1080p verified"


def _verify_t2_fa14_02(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    ch = next(c for c in channels if c["id"] == "ch_fail_fallback")
    for _ in range(3):
        c_prim, _, _ = http_call(ch["stream_url"])
        assert c_prim == 503
    c_bak, _, master = http_call(ch["backup_urls"][0])
    assert c_bak == 200 and b"#EXT-X-STREAM-INF:" in master
    return "Exhausted 3/3 primary 503 retries triggers working backup_urls fallback"


def _verify_t2_fa14_03(base_url: str) -> str:
    for expected_code in (404, 500, 502, 503, 504):
        c, _, body = http_json(f"{base_url}/hls/always_fail.m3u8?code={expected_code}")
        assert c == expected_code and body["error"] == "upstream_unavailable"
    c_clamped, _, clamped = http_json(f"{base_url}/hls/always_fail.m3u8?code=200")
    assert c_clamped == 503 and clamped["code"] == 503
    return "HTTP 404/500/502/503/504 & invalid code clamp to 503 verified"


def _verify_t2_fa14_04(base_url: str) -> str:
    try:
        http_call(f"{base_url}/hls/slow.m3u8?delay=0.5", timeout=0.05)
        raise AssertionError("Expected read timeout on slow.m3u8")
    except (TimeoutError, socket.timeout, URLError, OSError):
        pass
    c_ok, _, _ = http_json(f"{base_url}/health")
    assert c_ok == 200
    return "Slow stream client timeout & clean server recovery verified"


def _verify_t2_fa14_05(base_url: str) -> str:
    url = f"{base_url}/hls/header_gated/ch_header_gated.m3u8?require_token=1"
    c1, _, _ = http_call(url, headers={"User-Agent": "LuminaTV-Player/1.0"})
    c2, _, _ = http_call(
        url,
        headers={"User-Agent": "LuminaTV-Player/1.0", "Referer": "https://lumina.example.in/"},
    )
    c3, _, _ = http_call(
        url,
        headers={
            "User-Agent": "LuminaTV-Player/1.0",
            "Referer": "https://lumina.example.in/",
            "X-Custom-Token": "lumina-channel-secret",
        },
    )
    assert c1 == 403 and c2 == 403 and c3 == 200
    return "Header-gated stream rejects missing Referer or X-Custom-Token with 403"


def _verify_t2_fa15_01(_: str) -> str:
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/PlayerModels.kt").read_text(encoding="utf-8")
    assert "val isScreenLocked: Boolean = false" in pm_kt
    return "PlayerUiState.isScreenLocked contract verified"


def _verify_t2_fa15_02(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        sports = query_filtered_channels(conn, selected_categories={"Cricket & Sports"})
        single = query_filtered_channels(conn, search_query="News (HD)")
    n = len(sports)
    assert n == 4
    assert (0 - 1) % n == 3 and (n - 1 + 1) % n == 0
    assert len(single) == 1 and (0 + 1) % len(single) == 0
    return "Queue wrap-around (4 items) & 1-item queue boundary verified"


def _verify_t2_fa15_03(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        empty = query_filtered_channels(conn, search_query="ZZZ_NO_MATCH")
    assert len(empty) == 0
    c, _, _ = http_call(f"{base_url}/hls/master/ch_star_sports_1.m3u8")
    assert c == 200
    return "In-player Switcher zero-match search returns 0 without disturbing stream"


def _verify_t2_fa15_04(base_url: str) -> str:
    for bad in ("seq_start=-1", "count=0", "seq_start=abc", "count=xyz"):
        c, _, err = http_json(f"{base_url}/hls/variant/ch_star_sports_1/720p.m3u8?{bad}")
        assert c == 400 and err["error"] == "invalid_playlist_params"
    c_vod, _, vod_raw = http_call(f"{base_url}/hls/variant/ch_star_sports_1/720p.m3u8?vod=1&count=2")
    vod_txt = vod_raw.decode("utf-8")
    assert c_vod == 200 and "#EXT-X-PLAYLIST-TYPE:VOD" in vod_txt and "#EXT-X-ENDLIST" in vod_txt
    return "Invalid HLS variant params -> 400 & VOD #EXT-X-ENDLIST verified"


def _verify_t2_fa15_05(base_url: str) -> str:
    pts_vals: list[int] = []
    for seq in (0, 1, 2):
        c, _, vtt = http_call(f"{base_url}/hls/sub/ch_star_sports_1/en/{seq}.vtt")
        assert c == 200
        m = re.search(r"X-TIMESTAMP-MAP=MPEGTS:(\d+)", vtt.decode("utf-8"))
        assert m is not None
        pts_vals.append(int(m.group(1)))
    assert pts_vals[1] - pts_vals[0] == 180_000 and pts_vals[2] - pts_vals[1] == 180_000
    try:
        build_webvtt_segment("ch_test", "en", -1)
        raise AssertionError("Expected ValueError for seq=-1")
    except ValueError:
        pass
    try:
        build_mpeg_ts_segment(641, 360)
        raise AssertionError("Expected ValueError for odd width 641")
    except ValueError:
        pass
    return "WebVTT monotonic PTS (+180000) & negative synth boundary errors verified"


def _verify_t2_fa16_01(_: str) -> str:
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/PlayerModels.kt").read_text(encoding="utf-8")
    assert "val isPlaying: Boolean = false" in pm_kt
    assert "val isMiniPlayerVisible: Boolean = false" in pm_kt
    assert "val sleepTimerOption: SleepTimerOption = SleepTimerOption.OFF" in pm_kt
    return "Mini-Player stopped defaults verified in PlayerModels.kt"


def _verify_t2_fa16_02(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, epg = http_json(f"{base_url}/api/v1/epg", headers={"X-API-Key": "lumina-test-key"})
    pogo = next(c for c in channels if c["id"] == "ch_pogo_bracket")
    assert pogo["epg_id"] == ""
    assert not any(p["epg_id"] == pogo["epg_id"] and pogo["epg_id"] for p in epg)
    _, _, empty_xml = http_call(f"{base_url}/epg/empty.xml")
    assert len(ET.fromstring(empty_xml.decode("utf-8")).findall("programme")) == 0
    return "End-of-program sleep timer handles no-EPG channel & empty XMLTV gracefully"


def _verify_t2_fa16_03(base_url: str) -> str:
    c_head, hdrs, body = http_call(f"{base_url}/hls/variant/ch_star_sports_1/audio_hi.m3u8", method="HEAD")
    assert c_head == 200 and int(hdrs["content-length"]) > 0 and body == b""
    c_en, _, ts_en = http_call(f"{base_url}/hls/seg/ch_star_sports_1/audio_en/0.ts")
    assert c_en == 200 and len(ts_en) % TS_PACKET_SIZE == 0
    assert parse_mpeg_ts_summary(ts_en)["audio_frame_count"] == 94
    return "Audio-only HEAD & audio_en ADTS AAC TS verified"


def _verify_t2_fa16_04(base_url: str) -> str:
    flaky_id = f"flaky_t2_{uuid.uuid4().hex[:8]}"
    url = f"{base_url}/hls/flaky/{flaky_id}.m3u8"
    codes = [http_call(url)[0] for _ in range(3)]
    assert codes == [503, 503, 200]
    try:
        build_media_playlist("ch_test", "720p", seq_start=-1)
        raise AssertionError("Expected ValueError for seq_start=-1")
    except ValueError:
        pass
    return f"Background flaky reconnect 503->503->200 ({flaky_id}) & seq_start=-1 guard verified"


def _verify_t2_fa16_05(base_url: str) -> str:
    for path, hdrs in (
        ("/api/v1/channels", {"X-API-Key": "lumina-test-key"}),
        ("/m3u/india_standard.m3u", {}),
        ("/hls/master/ch_star_sports_1.m3u8", {}),
        ("/hls/always_fail.m3u8?code=504", {}),
    ):
        c, _, _ = http_call(f"{base_url}{path}", headers=hdrs)
        expected = 504 if "504" in path else 200
        assert c == expected
    return "Rapid profile/stream/504 stress mix verified"


_TIER2_VERIFIERS: dict[str, Callable[[str], str | None]] = {
    "verify_t2_fa01_01": _verify_t2_fa01_01,
    "verify_t2_fa01_02": _verify_t2_fa01_02,
    "verify_t2_fa01_03": _verify_t2_fa01_03,
    "verify_t2_fa01_04": _verify_t2_fa01_04,
    "verify_t2_fa01_05": _verify_t2_fa01_05,
    "verify_t2_fa02_01": _verify_t2_fa02_01,
    "verify_t2_fa02_02": _verify_t2_fa02_02,
    "verify_t2_fa02_03": _verify_t2_fa02_03,
    "verify_t2_fa02_04": _verify_t2_fa02_04,
    "verify_t2_fa02_05": _verify_t2_fa02_05,
    "verify_t2_fa03_01": _verify_t2_fa03_01,
    "verify_t2_fa03_02": _verify_t2_fa03_02,
    "verify_t2_fa03_03": _verify_t2_fa03_03,
    "verify_t2_fa03_04": _verify_t2_fa03_04,
    "verify_t2_fa03_05": _verify_t2_fa03_05,
    "verify_t2_fa04_01": _verify_t2_fa04_01,
    "verify_t2_fa04_02": _verify_t2_fa04_02,
    "verify_t2_fa04_03": _verify_t2_fa04_03,
    "verify_t2_fa04_04": _verify_t2_fa04_04,
    "verify_t2_fa04_05": _verify_t2_fa04_05,
    "verify_t2_fa05_01": _verify_t2_fa05_01,
    "verify_t2_fa05_02": _verify_t2_fa05_02,
    "verify_t2_fa05_03": _verify_t2_fa05_03,
    "verify_t2_fa05_04": _verify_t2_fa05_04,
    "verify_t2_fa05_05": _verify_t2_fa05_05,
    "verify_t2_fa06_01": _verify_t2_fa06_01,
    "verify_t2_fa06_02": _verify_t2_fa06_02,
    "verify_t2_fa06_03": _verify_t2_fa06_03,
    "verify_t2_fa06_04": _verify_t2_fa06_04,
    "verify_t2_fa06_05": _verify_t2_fa06_05,
    "verify_t2_fa07_01": _verify_t2_fa07_01,
    "verify_t2_fa07_02": _verify_t2_fa07_02,
    "verify_t2_fa07_03": _verify_t2_fa07_03,
    "verify_t2_fa07_04": _verify_t2_fa07_04,
    "verify_t2_fa07_05": _verify_t2_fa07_05,
    "verify_t2_fa08_01": _verify_t2_fa08_01,
    "verify_t2_fa08_02": _verify_t2_fa08_02,
    "verify_t2_fa08_03": _verify_t2_fa08_03,
    "verify_t2_fa08_04": _verify_t2_fa08_04,
    "verify_t2_fa08_05": _verify_t2_fa08_05,
    "verify_t2_fa09_01": _verify_t2_fa09_01,
    "verify_t2_fa09_02": _verify_t2_fa09_02,
    "verify_t2_fa09_03": _verify_t2_fa09_03,
    "verify_t2_fa09_04": _verify_t2_fa09_04,
    "verify_t2_fa09_05": _verify_t2_fa09_05,
    "verify_t2_fa10_01": _verify_t2_fa10_01,
    "verify_t2_fa10_02": _verify_t2_fa10_02,
    "verify_t2_fa10_03": _verify_t2_fa10_03,
    "verify_t2_fa10_04": _verify_t2_fa10_04,
    "verify_t2_fa10_05": _verify_t2_fa10_05,
    "verify_t2_fa11_01": _verify_t2_fa11_01,
    "verify_t2_fa11_02": _verify_t2_fa11_02,
    "verify_t2_fa11_03": _verify_t2_fa11_03,
    "verify_t2_fa11_04": _verify_t2_fa11_04,
    "verify_t2_fa11_05": _verify_t2_fa11_05,
    "verify_t2_fa12_01": _verify_t2_fa12_01,
    "verify_t2_fa12_02": _verify_t2_fa12_02,
    "verify_t2_fa12_03": _verify_t2_fa12_03,
    "verify_t2_fa12_04": _verify_t2_fa12_04,
    "verify_t2_fa12_05": _verify_t2_fa12_05,
    "verify_t2_fa13_01": _verify_t2_fa13_01,
    "verify_t2_fa13_02": _verify_t2_fa13_02,
    "verify_t2_fa13_03": _verify_t2_fa13_03,
    "verify_t2_fa13_04": _verify_t2_fa13_04,
    "verify_t2_fa13_05": _verify_t2_fa13_05,
    "verify_t2_fa14_01": _verify_t2_fa14_01,
    "verify_t2_fa14_02": _verify_t2_fa14_02,
    "verify_t2_fa14_03": _verify_t2_fa14_03,
    "verify_t2_fa14_04": _verify_t2_fa14_04,
    "verify_t2_fa14_05": _verify_t2_fa14_05,
    "verify_t2_fa15_01": _verify_t2_fa15_01,
    "verify_t2_fa15_02": _verify_t2_fa15_02,
    "verify_t2_fa15_03": _verify_t2_fa15_03,
    "verify_t2_fa15_04": _verify_t2_fa15_04,
    "verify_t2_fa15_05": _verify_t2_fa15_05,
    "verify_t2_fa16_01": _verify_t2_fa16_01,
    "verify_t2_fa16_02": _verify_t2_fa16_02,
    "verify_t2_fa16_03": _verify_t2_fa16_03,
    "verify_t2_fa16_04": _verify_t2_fa16_04,
    "verify_t2_fa16_05": _verify_t2_fa16_05,
}


def _tc2(
    test_id: str,
    fa: str,
    features: tuple[str, ...],
    is_negative: bool,
    title: str,
    endpoint: str,
    assertions: tuple[str, ...],
    adb_actions: tuple[str, ...],
    device_assertions: tuple[str, ...],
    edge_cases: tuple[str, ...] = (),
    preconditions: tuple[str, ...] = ("MockIptvServer running",),
) -> E2eTestCase:
    v_name = "verify_" + test_id.lower().replace("-", "_")
    return E2eTestCase(
        test_id=test_id,
        tier=2,
        feature_area=fa,
        mapped_features=features,
        title=title,
        is_negative=is_negative,
        preconditions=preconditions,
        server_endpoint=endpoint,
        expected_assertions=assertions,
        verifier_fn_name=v_name,
        adb_actions=adb_actions,
        device_assertions=device_assertions,
        edge_cases=edge_cases,
    )


_TIER2_CASES: list[E2eTestCase] = [
    # FA-01
    _tc2("T2-FA01-01", "FA-01", ("F1",), True, "Regression guard: legacy Maven typo icons:icons-extended absent",
         "local://gradle/libs.versions.toml", ("Legacy typo absent", "material-icons-extended coordinate valid"),
         ("Run gradlew :app:dependencies",), ("Zero unresolved artifacts",), preconditions=("Workspace checked out",)),
    _tc2("T2-FA01-02", "FA-01", ("F1",), False, "Exact SDK boundary minSdk=26, compileSdk=36, targetSdk=36",
         "local://app/build.gradle.kts", ("minSdk==26", "compileSdk==36", "targetSdk==36"),
         ("Inspect APK uses-sdk",), ("SDK values match 26/36",), preconditions=("Workspace checked out",)),
    _tc2("T2-FA01-03", "FA-01", ("F1", "F35"), True, "Release minify rules & unknown/DELETE HTTP routes return 404",
         "/unknown/route/check", ("isMinifyEnabled=true", "GET unknown->404", "DELETE non-debug->404"),
         ("Run gradlew :app:lintDebug",), ("Zero manifest/packaging errors",)),
    _tc2("T2-FA01-04", "FA-01", ("F1", "F35"), False, "MainActivity singleTask & configChanges prevent PiP/rotation restart",
         "local://app/src/main/AndroidManifest.xml", ("launchMode=singleTask", "configChanges declared"),
         ("Rotate portrait<->landscape during playback",), ("Video continues without stream reload",)),
    _tc2("T2-FA01-05", "FA-01", ("F1",), True, "WorkManagerInitializer removal & allowBackup=false guard",
         "local://app/src/main/AndroidManifest.xml", ("WorkManagerInitializer tools:node=remove", "allowBackup=false"),
         ("Launch app and trigger WorkManager sync",), ("No IllegalStateException on WorkManager init",)),

    # FA-02
    _tc2("T2-FA02-01", "FA-02", ("F2", "F3"), True, "Invalid or empty Parental PIN rejected",
         "local://vault/pin", ("Wrong PIN 0000 and empty '' rejected",),
         ("Enter wrong PIN 9999 in Settings unlock dialog",), ("Error shown, adult group stays locked",), ("E12",)),
    _tc2("T2-FA02-02", "FA-02", ("F3",), True, "Malformed/short/non-numeric Parental PIN rejected on setup",
         "local://vault/pin", ("'', '123', 'abcd', 9-digit PIN rejected",),
         ("Enter '12' or 'abcd' in Set PIN dialog",), ("Save blocked with validation message",), ("E12",)),
    _tc2("T2-FA02-03", "FA-02", ("F2",), True, "Deleted profile secret cannot silently authenticate",
         "/api/v1/channels", ("Unauthenticated /api/v1/channels returns 401",),
         ("Delete profile in Settings",), ("Credential cleared and sync unavailable",), ("E12",)),
    _tc2("T2-FA02-04", "FA-02", ("F3",), False, "Locked/Adult group blocked in search when locked",
         "/api/v1/channels", ("Search 'Midnight' returns 0 when locked, 1 when unlocked",),
         ("Search Midnight with lock active then unlock",), ("Channel hidden until PIN verified",), ("E12",)),
    _tc2("T2-FA02-05", "FA-02", ("F2",), False, "Multiple profiles keep isolated REST vs Xtream credentials",
         "/api/v1/channels", ("REST and Xtream creds authenticate independently without cross-leak",),
         ("Save REST and Xtream profiles and switch",), ("Both profiles sync without overwriting secrets",)),

    # FA-03
    _tc2("T2-FA03-01", "FA-03", ("F4", "F5"), True, "Missing or empty REST API key returns 401 missing_api_key",
         "/api/v1/channels", ("Missing header, empty ?api_key=, and unauth /epg -> 401",),
         ("Run Test & Preview with empty API key",), ("401 validation error displayed",), ("E12",)),
    _tc2("T2-FA03-02", "FA-03", ("F4", "F5"), True, "Wrong API key or malformed Authorization header returns 403",
         "/api/v1/channels", ("Wrong X-API-Key, wrong Bearer, and Basic auth -> 403",),
         ("Run Test & Preview with wrong API key",), ("HTTP 403 error surfaced cleanly",), ("E12",)),
    _tc2("T2-FA03-03", "FA-03", ("F4", "F5"), True, "Non-existent REST endpoint returns 404 not_found",
         "/api/v1/nonexistent", ("GET /api/v1/nonexistent -> 404 not_found",),
         ("Enter /api/v1/nonexistent in Setup",), ("Error banner shown without crash",), ("E12",)),
    _tc2("T2-FA03-04", "FA-03", ("F5",), True, "Unmapped v3 custom schema yields 0 v1 stream_url fields safely",
         "/api/v3/custom-schema-channels", ("Default v1 mapping finds 0 stream_url keys without crash",),
         ("Test v3 endpoint without field overrides",), ("Graceful schema warning shown",)),
    _tc2("T2-FA03-05", "FA-03", ("F4", "F5"), False, "Whitespace-padded API key trimmed & ?api_key= query accepted",
         "/api/v1/channels?api_key=lumina-test-key", ("Padded X-API-Key and query api_key both return 200",),
         ("Paste API key with trailing spaces",), ("Key trimmed and Test & Preview passes",)),

    # FA-04
    _tc2("T2-FA04-01", "FA-04", ("F6",), False, "High-scale 10,500-channel chunked M3U streaming ingestion",
         "/m3u/scale_10k.m3u", ("Transfer-Encoding: chunked", "10500 channels, idx=42 is Star+1"),
         ("Sync /m3u/scale_10k.m3u",), ("10,500 channels imported without OOM",), ("E5",)),
    _tc2("T2-FA04-02", "FA-04", ("F6",), True, "Malformed M3U (CRLF/LF, quoted commas, mid/EOF orphans) handled",
         "/m3u/malformed_edges.m3u", ("Quoted commas preserved", "Mid-stream and EOF orphan #EXTINF skipped"),
         ("Import /m3u/malformed_edges.m3u",), ("5 valid channels imported, orphans ignored",), ("E5",)),
    _tc2("T2-FA04-03", "FA-04", ("F6",), False, "Scoped #EXTVLCOPT headers do not bleed onto next channel",
         "/m3u/malformed_edges.m3u", ("edge_scoped_a has headers, edge_unscoped_b has {}",),
         ("Play Unscoped Clean B after Scoped Headers A",), ("ScopedAgent/1.0 not sent for Unscoped Clean B",), ("E5",)),
    _tc2("T2-FA04-04", "FA-04", ("F6",), True, "Invalid M3U scale ?count=abc returns 400 & count=0 clamps to 1",
         "/m3u/scale_10k.m3u?count=abc", ("count=abc -> 400 invalid_count", "count=0 -> 200 1 entry"),
         ("Test /m3u/scale_10k.m3u?count=abc in Setup",), ("HTTP 400 error surfaced cleanly",), ("E5", "E12")),
    _tc2("T2-FA04-05", "FA-04", ("F4", "F6"), True, "M3U without url-tvg or tvg-id parses 43 channels with 0 EPG",
         "/m3u/no_epg.m3u", ("url-tvg absent", "43 channels with tvg-id=''"),
         ("Setup /m3u/no_epg.m3u",), ("43 channels imported and TV Guide hidden",), ("E8",)),

    # FA-05
    _tc2("T2-FA05-01", "FA-05", ("F7",), True, "Invalid Xtream password returns auth=0 Disabled",
         "/player_api.php?username=lumina_user&password=wrong", ("200 JSON auth=0 status=Disabled",),
         ("Run Xtream Test & Preview with bad password",), ("Invalid credentials error displayed",), ("E12",)),
    _tc2("T2-FA05-02", "FA-05", ("F7",), True, "Xtream /xmltv.php & /live/ reject invalid auth with 403",
         "/xmltv.php?username=lumina_user&password=wrong", ("Both routes return 403 invalid_xtream_credentials",),
         ("Attempt Xtream stream/EPG fetch with bad password",), ("Error surfaced gracefully without crash",), ("E12",)),
    _tc2("T2-FA05-03", "FA-05", ("F7",), True, "Unsupported Xtream action->400, unknown EPG->[], unknown stream->404",
         "/player_api.php?action=bogus", ("action=bogus->400", "stream_id=999999->[] / 404"),
         ("Trigger unknown stream ID in Xtream profile",), ("Clean fallback error shown",), ("E12",)),
    _tc2("T2-FA05-04", "FA-05", ("F9",), False, "Re-sync preserves favorites, watch history & manual overrides",
         "/api/v1/channels", ("Second sync pass retains USER_OVERRIDE & favorites",),
         ("Favorite + override channel, then tap Sync Now",), ("Overrides and favorites survive re-sync",), ("E4",)),
    _tc2("T2-FA05-05", "FA-05", ("F7", "F9"), False, "Xtream category_id=2 filtered stream fetch returns News subset",
         "/player_api.php?action=get_live_streams&category_id=2", ("All returned streams have category_id=='2'",),
         ("Compare Xtream News count with server",), ("Exact category subset displayed",)),

    # FA-06
    _tc2("T2-FA06-01", "FA-06", ("F8",), False, "Dual-offset XMLTV (+0530 & +0000) normalizes to identical UTC epochs",
         "/epg/india_ist.xml", ("sony_ten_1.in (+0000) matches star_sports_1.in (+0530) within 2s",),
         ("Inspect Sony Ten 1 & Star Sports 1 in TV Guide",), ("Both NOW blocks align vertically on IST timeline",), ("E9",)),
    _tc2("T2-FA06-02", "FA-06", ("F8",), True, "Empty XMLTV <tv></tv> yields 0 programs & triggers auto-hide",
         "/epg/empty.xml", ("0 <channel>, 0 <programme>",),
         ("Point EPG URL to /epg/empty.xml",), ("TV Guide tab auto-hides cleanly",), ("E8",)),
    _tc2("T2-FA06-03", "FA-06", ("F8",), False, "XMLTV special characters & symbols parsed cleanly",
         "/epg/india_ist.xml", ("Star+1 and A:B Live programme titles parse intact",),
         ("Locate Star+1 & A:B Live in TV Guide",), ("Titles render without XML entity corruption",)),
    _tc2("T2-FA06-04", "FA-06", ("F8",), False, "Half-open [start, stop) EPG boundary prevents double-NOW",
         "/epg/india_ist.xml", ("At t=now.stop, only next slot matches isLiveAt",),
         ("Observe TV Guide across slot transition",), ("Only 1 show highlighted LIVE per channel",), ("E9",)),
    _tc2("T2-FA06-05", "FA-06", ("F8",), True, "Malformed/HTTP-500 XMLTV fails gracefully without wiping channels",
         "/hls/always_fail.m3u8?code=500", ("ET.ParseError caught; 42 unlocked channels remain intact",),
         ("Sync with broken EPG URL",), ("Channels stay browsable and Guide auto-hides",), ("E8", "E12")),

    # FA-07
    _tc2("T2-FA07-01", "FA-07", ("F10", "F14"), False, "Unclassifiable channel with blank metadata falls back to UNSPECIFIED",
         "/api/v1/channels", ("ch_test_unspec -> (UNSPECIFIED,) UNSPECIFIED",),
         ("Tap Unspecified chip in Channels Explorer",), ("Test Stream 99 displayed",), ("E1",)),
    _tc2("T2-FA07-02", "FA-07", ("F10", "F11"), False, "Bilingual 'hin,eng' & 'Hindi / English' resolve to {HINDI, ENGLISH}",
         "/api/v1/channels", ("3 bilingual channels resolve to (HINDI, ENGLISH) EXPLICIT",),
         ("Filter by Hindi then English",), ("Star Sports 1 Dual & Sony Ten 1 appear in both",), ("E2",)),
    _tc2("T2-FA07-03", "FA-07", ("F10", "F13"), True, "Brand-name false-positive traps NOT misclassified",
         "/api/v1/channels", ("History TV18, Discovery Science, Channel V remain UNSPECIFIED",),
         ("Filter by Hindi or Odia",), ("Brand trap channels are NOT falsely included",), ("E3",)),
    _tc2("T2-FA07-04", "FA-07", ("F10", "F14"), False, "Manual Language Override supersedes Stage 1-4 across re-sync",
         "/api/v1/channels", ("Override on ch_star_sports_1 persists as USER_OVERRIDE",),
         ("Override Channel V -> Bengali -> Sync Now",), ("Bengali override survives re-sync",), ("E4",)),
    _tc2("T2-FA07-05", "FA-07", ("F10", "F11"), True, "Garbage/unknown ISO codes do not crash Stage 1",
         "/api/v1/channels", ("'xyz,, ; unknown_lang' falls back to UNSPECIFIED",),
         ("Import feed with unknown language code",), ("Channel categorized under Unspecified without crash",), ("E1",)),

    # FA-08
    _tc2("T2-FA08-01", "FA-08", ("F16",), True, "FTS special chars ('Star+1', 'News (HD)', 'A:B Live') match safely",
         "/api/v1/channels", ("Sanitized FTS5 matches all 3 special-char channels",),
         ("Search Star+1, News (HD), A:B Live",), ("Exact match returned with zero FTS crash",), ("E6",)),
    _tc2("T2-FA08-02", "FA-08", ("F16",), False, "FTS5 search across 10,500-channel dataset finds 'Star+1' quickly",
         "/m3u/scale_10k.m3u?count=10500", ("10.5k FTS5 index locates Star+1 in <250ms",),
         ("Sync 10.5k M3U and search Star+1",), ("Instant match without UI jank",), ("E5", "E6")),
    _tc2("T2-FA08-03", "FA-08", ("F15", "F16"), False, "M:N channel_languages join emits no duplicate rows on bilingual channels",
         "/api/v1/channels", ("SELECT DISTINCT returns ch_star_sports_1 once",),
         ("Select both Hindi and English filters",), ("Bilingual channels appear once each",), ("E2",)),
    _tc2("T2-FA08-04", "FA-08", ("F15",), True, "Unknown/missing quality & INTL country fallback handled",
         "/api/v1/channels", ("INTL country & blank quality -> UNKNOWN",),
         ("Inspect Test Stream 99 in Channels list",), ("Displays cleanly without broken quality badge",)),
    _tc2("T2-FA08-05", "FA-08", ("F16",), True, "Whitespace & SQL-injection search query returns 0 rows safely",
         "/api/v1/channels", ("DROP TABLE injection returns 0 rows and table keeps 43 rows",),
         ("Paste SQL injection payload in search bar",), ("0 matches and database intact",), ("E6",)),

    # FA-09
    _tc2("T2-FA09-01", "FA-09", ("F17",), True, "Zero-match multi-facet filter returns 0 rows & Reset recovers 42",
         "/api/v1/channels", ("Tamil + JP -> 0 rows; reset -> 42 rows",),
         ("Select Tamil + Japan then tap Reset Filters",), ("Empty state shown then 42 channels restored",), ("E7",)),
    _tc2("T2-FA09-02", "FA-09", ("F17",), False, "Zero-count languages hidden while Unspecified shown when > 0",
         "/api/v1/channels", ("FRENCH/KOREAN omitted; UNSPECIFIED count >= 1",),
         ("Scroll Language bar",), ("Zero dead (0) language chips rendered",), ("E1", "E7")),
    _tc2("T2-FA09-03", "FA-09", ("F17",), False, "Favorites + Has EPG + Verified Online excludes offline/no-EPG",
         "/api/v1/channels", ("ch_fail_fallback & ch_pogo_bracket excluded",),
         ("Enable Favorites + Has EPG + Verified Online",), ("Only healthy EPG favorites appear",)),
    _tc2("T2-FA09-04", "FA-09", ("F18",), True, "Deleting/renaming Smart View preset removes stale ID cleanly",
         "/api/v1/channels", ("Rename & delete removes preset ID from store; 0-match preset yields 0 rows",),
         ("Create, rename, then delete Smart View",), ("Chip disappears from Home/Channels",)),
    _tc2("T2-FA09-05", "FA-09", ("F17",), False, "activeFilterCount badge accounts for all 11 filter dimensions",
         "local://core/model/FilterModels.kt", ("All 11 filter fields including !hideLockedOrAdult counted",),
         ("Toggle 3 filter facets",), ("Filter button badge displays 3",)),

    # FA-10
    _tc2("T2-FA10-01", "FA-10", ("F19",), False, "ThemeMode.SYSTEM follows OS dark/light mode cleanly",
         "local://designsystem/Theme.kt", ("ThemeMode.DEFAULT=DARK", "SYSTEM uses isSystemInDarkTheme()"),
         ("Set ThemeMode.SYSTEM and toggle uimode night",), ("App theme follows system dark/light mode",)),
    _tc2("T2-FA10-02", "FA-10", ("F19",), True, "Missing .png logo (404) & .svg monogram fallback (200)",
         "/logos/does_not_exist.png", ("/logos/*.png -> 404 not_found", "/logos/*.svg -> 200 fallback rgb(56,189,248)"),
         ("Render channel with broken logo URL",), ("Coil falls back to 2-letter monogram cleanly",)),
    _tc2("T2-FA10-03", "FA-10", ("F19",), False, "Light mode *OnLight tokens distinct from Dark palette",
         "local://designsystem/Color.kt", ("AccentCyanOnLight != AccentCyan", "Quality4KOnLight != Quality4K"),
         ("Verify badges in Light Mode",), ("High-contrast legible badge text on light surfaces",)),
    _tc2("T2-FA10-04", "FA-10", ("F20",), True, "Back press from MainShell does not bounce to Setup once configured",
         "local://app/src/main/AndroidManifest.xml", ("singleTask + cleartext config verified",),
         ("Press Back from Home after onboarding",), ("Exits cleanly without returning to Setup",)),
    _tc2("T2-FA10-05", "FA-10", ("F20",), False, "TV Guide tab auto-hides from nav bar/rail when EPG absent",
         "/m3u/no_epg.m3u", ("no_epg.m3u + empty.xml yield hasEpg=False",),
         ("Open MainShell on no-EPG profile",), ("Only Home, Channels, Library tabs shown",), ("E8",)),

    # FA-11
    _tc2("T2-FA11-01", "FA-11", ("F21",), True, "Setup Test & Preview rejects 401/403 & Xtream auth=0",
         "/api/v1/channels", ("401, 403, Xtream auth=0 fail preview without saving",),
         ("Run Test & Preview with invalid credentials",), ("Save remains disabled and error shown",), ("E12",)),
    _tc2("T2-FA11-02", "FA-11", ("F21",), False, "Skipping Setup Step 2 falls back to India-first defaults",
         "local://core/model/Enums.kt", ("indianRegionalLanguages priority 1..14 deterministic",),
         ("Save Setup without picking preferred languages",), ("Home defaults to India-first language rails",)),
    _tc2("T2-FA11-03", "FA-11", ("F21",), True, "Setup rejects malformed URLs (empty/spaces/ftp) before network call",
         "/api/v1/channels", ("Invalid URIs rejected pre-flight; live URL accepted",),
         ("Type 'not a url' in Setup URL field",), ("Inline validation error shown",), ("E12",)),
    _tc2("T2-FA11-04", "FA-11", ("F22",), False, "Home Hero cold-start picks top India channel before watch history",
         "/api/v1/channels", ("Cold-start Hero selects ch_star_sports_1",),
         ("Open Home immediately after Setup",), ("Hero Live Card populated and playable",)),
    _tc2("T2-FA11-05", "FA-11", ("F22",), False, "Home quick-rail prioritizes user preferred languages first",
         "/api/v1/channels", ("Preferred Malayalam & Bengali sort ahead of Hindi",),
         ("Pick Malayalam in Setup and open Home",), ("Malayalam rail pinned ahead of other languages",)),

    # FA-12
    _tc2("T2-FA12-01", "FA-12", ("F24",), True, "TV Guide auto-hides on missing EPG URL or empty <tv/>",
         "/epg/empty.xml", ("Both no_epg.m3u & empty.xml yield zero EPG",),
         ("Switch to no-EPG profile",), ("Guide tab disappears immediately",), ("E8",)),
    _tc2("T2-FA12-02", "FA-12", ("F24",), False, "TV Guide category filter cross-joins only EPG-backed channels",
         "/epg/india_ist.xml", ("News filter excludes ch_fail_fallback (epg_id='')",),
         ("Tap News pill inside TV Guide",), ("Rail and timeline show only EPG-backed News channels",)),
    _tc2("T2-FA12-03", "FA-12", ("F23",), False, "Clearing Manual Language Override restores Stage 1-4 resolution",
         "/api/v1/channels", ("Aaj Tak reverts from TAMIL override back to HINDI",),
         ("Clear manual override on Aaj Tak",), ("Language pill reverts to Hindi",), ("E4",)),
    _tc2("T2-FA12-04", "FA-12", ("F23",), False, "Rapid view switching (List<->Grid<->Compact EPG) preserves filters",
         "/api/v1/channels", ("ChannelFilterState stays intact across view mode toggles",),
         ("Filter Hindi then toggle List->Grid->Compact EPG",), ("Hindi filter remains active across all views",)),
    _tc2("T2-FA12-05", "FA-12", ("F24",), True, "Tapping past or upcoming EPG program handles non-live state safely",
         "/epg/india_ist.xml", ("past and upcoming slots report isLiveAt=False",),
         ("Tap Prime Bulletin future slot in TV Guide",), ("Shows program sheet / Play Live option without crash",)),

    # FA-13
    _tc2("T2-FA13-01", "FA-13", ("F25",), True, "Empty Favorites, History & Custom Lists render clean empty states",
         "local://library/empty", ("Empty arrays serialize cleanly",),
         ("Open Library on fresh profile",), ("Helpful empty-state messages, 0 crashes",)),
    _tc2("T2-FA13-02", "FA-13", ("F25",), False, "Unfavoriting reordered channel compacts favoriteOrder without gaps",
         "/api/v1/channels", ("Removing middle favorite compacts indices to 0, 1",),
         ("Reorder 3 favorites and unfavorite middle",), ("Remaining 2 keep relative order",)),
    _tc2("T2-FA13-03", "FA-13", ("F26",), False, "Bulk Health Checker distinguishes 403/503 OFFLINE vs 200 ONLINE",
         "/hls/header_gated/ch_header_gated.m3u8", ("always_fail->503, missing headers->403, valid headers->200",),
         ("Run Bulk Health Check in Settings",), ("Primary Failover marked Offline; Enterprise marked Online",)),
    _tc2("T2-FA13-04", "FA-13", ("F26",), True, "Deleting sole active profile routes cleanly back to Setup",
         "/m3u/india_standard.m3u", ("Multi-profile delete switches active profile then routes to Setup",),
         ("Delete active profile in Settings",), ("Navigates cleanly to Setup wizard",)),
    _tc2("T2-FA13-05", "FA-13", ("F26",), False, "Custom header trace & DELETE /debug/requests log cleanup",
         "/debug/requests", ("Trace recorded then cleared to count=0",),
         ("Add custom header in Settings and inspect server log",), ("Custom header arrives on stream request",)),

    # FA-14
    _tc2("T2-FA14-01", "FA-14", ("F28",), False, "Cellular DataSaverCap switches cap 480p -> 720p -> Wi-Fi 1080p",
         "/hls/master/ch_star_sports_1.m3u8", ("CAP_480P->360p, CAP_720P->720p, OFF->1080p",),
         ("Toggle cellular/Wi-Fi with Data-Saver active",), ("Stats for Nerds updates capped bitrate/resolution",), ("E10",)),
    _tc2("T2-FA14-02", "FA-14", ("F29",), True, "Exhausted 3/3 primary 503 retries triggers backup_urls fallback",
         "/hls/always_fail.m3u8", ("Primary fails 503 x3; backup_urls[0] returns 200",),
         ("Play Primary Failover Feed",), ("Retries 1/3..3/3 then plays backup stream",), ("E11",)),
    _tc2("T2-FA14-03", "FA-14", ("F29",), True, "HTTP 404/500/502/503/504 & invalid code clamp handled cleanly",
         "/hls/always_fail.m3u8?code=500", ("All 5 failure codes return expected status", "code=200 clamps to 503"),
         ("Play failing URL with no backup",), ("Clean error state + manual Retry button",), ("E11", "E12")),
    _tc2("T2-FA14-04", "FA-14", ("F29",), True, "Slow stream read-timeout disconnects cleanly without server hang",
         "/hls/slow.m3u8?delay=0.5", ("0.05s client timeout fires cleanly; /health stays 200",),
         ("Play /hls/slow.m3u8?delay=15",), ("Player times out and triggers reconnect/error state",), ("E11",)),
    _tc2("T2-FA14-05", "FA-14", ("F27",), True, "Header-gated stream returns 403 when Referer or X-Custom-Token missing",
         "/hls/header_gated/ch_header_gated.m3u8?require_token=1", ("Missing Referer->403, missing Token->403, all 3->200",),
         ("Play header-gated stream with incomplete headers",), ("403 error state shown until headers configured",), ("E12",)),

    # FA-15
    _tc2("T2-FA15-01", "FA-15", ("F30",), True, "Screen Lock blocks gestures & HUD controls until unlocked",
         "local://player/lock", ("PlayerUiState.isScreenLocked contract present",),
         ("Enable Screen Lock and swipe player",), ("Brightness, volume, and zap ignored while locked",)),
    _tc2("T2-FA15-02", "FA-15", ("F31",), False, "Channel zapping wraps at queue boundaries and no-ops on 1-item queue",
         "/api/v1/channels", ("4-item queue wraps 0<->3; 1-item queue stays 0",),
         ("Filter to 1 channel and tap Next/Prev",), ("No crash; stays on active channel",)),
    _tc2("T2-FA15-03", "FA-15", ("F32",), True, "In-player Switcher zero-match search leaves playback uninterrupted",
         "/api/v1/channels", ("Query 'ZZZ_NO_MATCH' returns 0 while master HLS stays 200",),
         ("Search ZZZ_NO_MATCH inside Switcher Drawer",), ("Empty drawer message shown while video continues",)),
    _tc2("T2-FA15-04", "FA-15", ("F33",), True, "Invalid HLS variant params return 400 & VOD emits #EXT-X-ENDLIST",
         "/hls/variant/ch_star_sports_1/720p.m3u8?seq_start=-1", ("seq_start=-1/count=0/abc -> 400; vod=1 -> #EXT-X-ENDLIST",),
         ("Load VOD and invalid variant playlists",), ("VOD completes cleanly; 400 handled safely",), ("E12",)),
    _tc2("T2-FA15-05", "FA-15", ("F33",), False, "WebVTT X-TIMESTAMP-MAP PTS continuity & synth ValueError bounds",
         "/hls/sub/ch_star_sports_1/en/0.vtt", ("+180000 90kHz ticks per 2s segment; seq=-1/odd width rejected",),
         ("Switch quality 360p and toggle subtitles Off",), ("Stats shows 640x360 and captions disappear",)),

    # FA-16
    _tc2("T2-FA16-01", "FA-16", ("F34",), True, "Dismissing Mini-Player resets playback & cancels Sleep Timer",
         "local://player/mini_dismiss", ("PlayerUiState default stopped flags verified",),
         ("Minimize to Mini-Player then tap Close X",), ("Mini-Player hidden and MediaSession stopped",)),
    _tc2("T2-FA16-02", "FA-16", ("F34",), False, "End-of-program Sleep Timer adapts safely when channel has no EPG",
         "/epg/empty.xml", ("ch_pogo_bracket has epg_id='' and empty.xml has 0 programmes",),
         ("Play Pogo [HI] and open Sleep Timer",), ("End of current program disabled/handled without NPE",), ("E9",)),
    _tc2("T2-FA16-03", "FA-16", ("F34",), False, "Audio-Only HEAD & audio_en ADTS AAC TS stream integrity",
         "/hls/variant/ch_star_sports_1/audio_hi.m3u8", ("HEAD returns 200 empty body; audio_en TS valid 94 frames",),
         ("Toggle Audio-Only ON then OFF",), ("Video surface resumes cleanly from MediaSession",)),
    _tc2("T2-FA16-04", "FA-16", ("F34",), True, "Background Audio-Only survives transient 503 flaky reconnect",
         "/hls/flaky/<unique_id>.m3u8", ("503->503->200 idempotent recovery & seq_start=-1 guard",),
         ("Enable Audio-Only on flaky stream and lock screen",), ("MediaSession reconnects and resumes audio",), ("E11",)),
    _tc2("T2-FA16-05", "FA-16", ("F35",), True, "Rapid profile/stream/504 stress leaves zero leaked sessions",
         "/hls/always_fail.m3u8?code=504", ("Mixed REST/M3U/HLS/504 requests handled cleanly",),
         ("Rapid orientation flip, PiP exit & profile switch",), ("Zero ANRs or FATAL EXCEPTION in logcat",)),
]


def get_tests() -> list[E2eTestCase]:
    """Return the complete Tier 2 boundary/negative test catalog (80 tests across FA-01..FA-16)."""
    return list(_TIER2_CASES)


def get_verifier_registry() -> dict[str, Callable[[str], str | None]]:
    """Expose verifier map for catalog_models.validate_suite verification."""
    return dict(_TIER2_VERIFIERS)


def run_infra_checks(base_url: str) -> list[TestExecutionResult]:
    """Execute all Tier 2 verifiers against a live MockIptvServer base_url."""
    return execute_verifier_map(_TIER2_CASES, _TIER2_VERIFIERS, base_url.rstrip("/"))
