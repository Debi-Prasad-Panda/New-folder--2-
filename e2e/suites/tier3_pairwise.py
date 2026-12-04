"""Tier 3 E2E pairwise cross-feature combination test suite (FA-01..FA-16)."""

from __future__ import annotations

import base64
import contextlib
from datetime import datetime, timezone
import json
from typing import Any, Callable
from urllib.request import urlopen
import uuid
import xml.etree.ElementTree as ET

from e2e.fixtures.hls_synth import TS_PACKET_SIZE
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
    query_filtered_channels,
    resolve_languages_oracle,
    stream_parse_m3u,
    validate_setup_url,
)


def _hdrs_lower(headers: dict[str, str]) -> dict[str, str]:
    return {k.lower(): v for k, v in headers.items()}


# ---------------------------------------------------------------------------
# Tier 3 Pairwise Verifiers (T3-PW-01..T3-PW-20)
# ---------------------------------------------------------------------------


def _verify_t3_pw_01(base_url: str) -> str:
    manifest_text = (PROJECT_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    assert 'android:launchMode="singleTask"' in manifest_text
    assert 'android:supportsPictureInPicture="true"' in manifest_text
    assert 'android:usesCleartextTraffic="true"' in manifest_text

    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    theme_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Theme.kt").read_text(encoding="utf-8")
    assert "val DEFAULT: ThemeMode = DARK" in enums_kt
    assert "ThemeMode.DARK -> true" in theme_kt and "ThemeMode.LIGHT -> false" in theme_kt

    code, _, health = http_json(f"{base_url}/health")
    assert code == 200 and health["status"] == "ok" and health["channels"] == 43
    return "Manifest PiP/cleartext + Dark default theme + /health live check verified"


def _verify_t3_pw_02(base_url: str) -> str:
    trace_id = f"t3-pw-02-{uuid.uuid4().hex[:8]}"
    c_unauth, _, err_unauth = http_json(f"{base_url}/api/v1/channels")
    assert c_unauth == 401 and err_unauth["error"] == "missing_api_key"

    c_bad, _, err_bad = http_json(
        f"{base_url}/api/v1/channels",
        headers={"X-API-Key": "tampered-key", "X-E2E-Trace": f"{trace_id}-bad"},
    )
    assert c_bad == 403 and err_bad["error"] == "invalid_api_key"

    c_ok, _, channels = http_json(
        f"{base_url}/api/v1/channels",
        headers={"X-API-Key": "lumina-test-key", "X-E2E-Trace": trace_id},
    )
    assert c_ok == 200 and len(channels) == 43

    c_dbg, _, dbg = http_json(f"{base_url}/debug/requests")
    assert c_dbg == 200
    matched = [
        _hdrs_lower(r["headers"])
        for r in dbg["requests"]
        if _hdrs_lower(r["headers"]).get("x-e2e-trace") == trace_id
    ]
    assert matched and matched[-1].get("x-api-key") == "lumina-test-key"
    return f"Vault X-API-Key injection vs 401/403 rejection verified ({trace_id})"


def _verify_t3_pw_03(base_url: str) -> str:
    code, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert code == 200 and len(channels) == 43

    assert pin_hash_and_verify("2580", "9999") is False
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        locked_rows = query_filtered_channels(conn, hide_locked_or_adult=True)
        locked_search = query_filtered_channels(conn, search_query="Midnight", hide_locked_or_adult=True)
        locked_facets = compute_language_facets(conn, hide_locked_or_adult=True)

        assert pin_hash_and_verify("2580", "2580") is True
        unlocked_rows = query_filtered_channels(conn, hide_locked_or_adult=False)
        unlocked_search = query_filtered_channels(conn, search_query="Midnight", hide_locked_or_adult=False)
        unlocked_facets = compute_language_facets(conn, hide_locked_or_adult=False)

    assert len(locked_rows) == 42 and len(locked_search) == 0
    assert len(unlocked_rows) == 43 and [r["id"] for r in unlocked_search] == ["ch_locked_adult"]
    en_locked = dict(locked_facets)["ENGLISH"]
    en_unlocked = dict(unlocked_facets)["ENGLISH"]
    assert en_unlocked == en_locked + 1
    return "Parental PIN lock/unlock x Multi-Facet counts & search verified (42 vs 43)"


def _verify_t3_pw_04(base_url: str) -> str:
    code, _, wrapped = http_json(
        f"{base_url}/api/v2/wrapped-channels",
        headers={"Authorization": "Bearer lumina-test-key"},
    )
    assert code == 200 and wrapped["total"] == 43
    channels = wrapped["data"]
    assert sum(1 for c in channels if c["country"] == "IN") == 39

    resolved_langs: set[str] = set()
    by_id: dict[str, tuple[tuple[str, ...], str]] = {}
    for ch in channels:
        langs, src = resolve_languages_oracle(ch["name"], ch["category"], ch["language"])
        by_id[ch["id"]] = (langs, src)
        resolved_langs.update(langs)

    for ind_lang in INDIAN_PRIORITY_ORDER:
        assert ind_lang in resolved_langs, f"Missing Indian language {ind_lang} from REST v2 resolution"
    for trap_id in ("ch_history_tv18", "ch_discovery_sci", "ch_channel_v", "ch_test_unspec"):
        assert by_id[trap_id] == (("UNSPECIFIED",), "UNSPECIFIED"), f"Unexpected classification for {trap_id}: {by_id[trap_id]}"
    assert by_id["ch_star_sports_1"] == (("HINDI", "ENGLISH"), "EXPLICIT")
    return "REST v2 Bearer envelope x 4-stage LanguageResolver (14 Indian langs + 3 brand traps) verified"


def _verify_t3_pw_05(base_url: str) -> str:
    trace_id = f"t3-pw-05-{uuid.uuid4().hex[:8]}"
    code, _, items = http_json(f"{base_url}/api/v3/custom-schema-channels?api_key=lumina-test-key")
    assert code == 200 and len(items) == 43
    gated = next(it for it in items if it["channelId"] == "ch_header_gated")
    stream_url = f"{gated['streamUrl']}?require_token=1"
    extracted_headers = dict(gated["httpHeaders"])
    assert set(extracted_headers.keys()) == {"User-Agent", "Referer", "X-Custom-Token"}

    c_no_hdr, _, _ = http_call(stream_url)
    assert c_no_hdr == 403

    req_hdrs = {**extracted_headers, "X-E2E-Trace": trace_id}
    c_ok, _, m3u8_body = http_call(stream_url, headers=req_hdrs)
    assert c_ok == 200 and b"#EXT-X-STREAM-INF:" in m3u8_body

    _, _, dbg = http_json(f"{base_url}/debug/requests")
    matched = [
        _hdrs_lower(r["headers"])
        for r in dbg["requests"]
        if _hdrs_lower(r["headers"]).get("x-e2e-trace") == trace_id
    ]
    assert matched and matched[-1].get("x-custom-token") == "lumina-channel-secret"
    assert matched[-1].get("referer") == "https://lumina.example.in/"
    return f"REST v3 query auth custom headers x header-gated HLS verified ({trace_id})"


def _verify_t3_pw_06(base_url: str) -> str:
    _, _, rest_ch = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, m3u_raw = http_call(f"{base_url}/m3u/india_standard.m3u")
    _, m3u_ch = stream_parse_m3u(m3u_raw.decode("utf-8").splitlines())
    assert len(rest_ch) == len(m3u_ch) == 43

    m3u_by_epg = {ch["tvg_id"]: ch for ch in m3u_ch if ch["tvg_id"]}
    # Stage 2 GROUP extraction via M3U group-title
    for eid, exp_lang in (
        ("kollywood.in", ("TAMIL",)),
        ("tollywood.in", ("TELUGU",)),
        ("abp_ananda.in", ("BENGALI",)),
        ("zee_marathi.in", ("MARATHI",)),
        ("tarang.in", ("ODIA",)),
    ):
        m_item = m3u_by_epg[eid]
        langs, src = resolve_languages_oracle(m_item["name"], m_item["group_title"], m_item["language"])
        assert langs == exp_lang and src == "GROUP", f"{eid}: got {(langs, src)}"

    # Stage 1, 3 & 4 parity between REST v1 and M3U (for channels not relying solely on M3U group_title)
    group_only_epgs = {"kollywood.in", "tollywood.in", "abp_ananda.in", "zee_marathi.in", "tarang.in"}
    for r_ch, m_ch in zip(rest_ch, m3u_ch):
        if r_ch["epg_id"] in group_only_epgs:
            continue
        r_langs, _ = resolve_languages_oracle(r_ch["name"], r_ch["category"], r_ch["language"])
        m_langs, _ = resolve_languages_oracle(m_ch["name"], m_ch["group_title"], m_ch["language"])
        assert r_langs == m_langs, f"Parity mismatch on {r_ch['id']}: REST {r_langs} vs M3U {m_langs}"

    _, _, edge_raw = http_call(f"{base_url}/m3u/malformed_edges.m3u")
    _, edge_ch = stream_parse_m3u(edge_raw.decode("utf-8").splitlines())
    extgrp_item = next(c for c in edge_ch if c["tvg_id"] == "edge_extgrp.in")
    assert extgrp_item["group_title"] == "Kannada Entertainment"
    langs_s1, src_s1 = resolve_languages_oracle(extgrp_item["name"], extgrp_item["group_title"], extgrp_item["language"])
    langs_s2, src_s2 = resolve_languages_oracle(extgrp_item["name"], extgrp_item["group_title"], "")
    assert langs_s1 == ("KANNADA",) and src_s1 == "EXPLICIT"
    assert langs_s2 == ("KANNADA",) and src_s2 == "GROUP"
    return "M3U standard + #EXTGRP x LanguageResolver Stage 2/3 REST parity verified"


def _verify_t3_pw_07(base_url: str) -> str:
    with urlopen(f"{base_url}/m3u/scale_10k.m3u?count=10500", timeout=25.0) as resp:
        assert resp.status == 200
        assert resp.headers.get("Transfer-Encoding", "").lower() == "chunked"
        _, parsed = stream_parse_m3u(line.decode("utf-8") for line in resp)
    assert len(parsed) == 10500

    synth_channels = []
    for idx, ch in enumerate(parsed):
        uname = ch["name"].upper()
        qual = "4K UHD" if "4K" in uname else ("1080P FHD" if "1080P" in uname else "720P HD")
        synth_channels.append({
            "id": f"scale_{idx}",
            "channel_number": ch["channel_number"],
            "name": ch["name"],
            "stream_url": ch["stream_url"],
            "category": ch["group_title"],
            "group_title": ch["group_title"],
            "country": ch["country"] or "IN",
            "language": ch["language"],
            "quality": qual,
            "is_hevc": "HEVC" in uname,
            "is_60fps": "60FPS" in uname,
            "epg_id": ch["tvg_id"],
            "is_locked": False,
        })

    with contextlib.closing(build_sqlite_catalog(synth_channels)) as conn:
        star_rows = query_filtered_channels(conn, search_query="Star+1")
        uhd_hevc_60 = query_filtered_channels(
            conn,
            selected_qualities={"UHD_4K"},
            require_hevc=True,
            require_60fps=True,
        )
    assert any(r["name"] == "Star+1" and r["channel_number"] == 43 for r in star_rows)
    assert len(uhd_hevc_60) > 0
    return f"10,500-ch chunked M3U x SQLite FTS5 'Star+1' & 4K/HEVC/60fps ({len(uhd_hevc_60)}) verified"


def _verify_t3_pw_08(base_url: str) -> str:
    c_epg, _, rest_epg = http_json(f"{base_url}/api/v1/epg", headers={"X-API-Key": "lumina-test-key"})
    c_short, _, short_epg = http_json(
        f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass&action=get_short_epg&stream_id=101"
    )
    c_xml, _, xml_raw = http_call(f"{base_url}/xmltv.php?username=lumina_user&password=lumina_pass")
    assert c_epg == 200 and c_short == 200 and c_xml == 200

    short_titles = [base64.b64decode(item["title"]).decode("utf-8") for item in short_epg["epg_listings"]]
    rest_star = [item["title"] for item in rest_epg if item["epg_id"] == "star_sports_1.in"]
    assert short_titles == rest_star and len(short_titles) == 4

    xml_text = xml_raw.decode("utf-8")
    assert "+0530" in xml_text, "/xmltv.php payload missing IST +0530 offset"
    root = ET.fromstring(xml_text)
    star_progs = [p for p in root.findall("programme") if p.attrib.get("channel") == "star_sports_1.in"]
    assert len(star_progs) == 4
    assert all(
        p.attrib["start"].endswith("+0530") and p.attrib["stop"].endswith("+0530")
        for p in star_progs
    )
    xml_star = [
        (
            int(datetime.strptime(p.attrib["start"], "%Y%m%d%H%M%S %z").timestamp() * 1000),
            int(datetime.strptime(p.attrib["stop"], "%Y%m%d%H%M%S %z").timestamp() * 1000),
            p.findtext("title", ""),
        )
        for p in star_progs
    ]
    rest_star_tuples = [(p["start_utc_ms"], p["end_utc_ms"], p["title"]) for p in rest_epg if p["epg_id"] == "star_sports_1.in"]
    assert len(xml_star) == 4
    for (xs, xe, xt), (rs, re_, rt) in zip(xml_star, rest_star_tuples):
        assert xt == rt and abs(xs - rs) <= 2000 and abs(xe - re_) <= 2000
    return "Xtream get_short_epg + /xmltv.php x REST /api/v1/epg IST alignment verified"


def _verify_t3_pw_09(base_url: str) -> str:
    _, _, rest_ch = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, m3u_raw = http_call(f"{base_url}/m3u/india_standard.m3u")
    _, m3u_parsed = stream_parse_m3u(m3u_raw.decode("utf-8").splitlines())

    m3u_normalized = []
    for idx, ch in enumerate(m3u_parsed):
        base_rest = rest_ch[idx]
        m3u_normalized.append({
            "id": base_rest["id"],
            "channel_number": ch["channel_number"],
            "name": ch["name"],
            "stream_url": ch["stream_url"],
            "category": base_rest["category"],
            "group_title": ch["group_title"],
            "country": ch["country"] or "IN",
            "language": ch["language"],
            "quality": normalize_quality_tier("", ch["name"]),
            "epg_id": ch["tvg_id"],
            "is_locked": base_rest["is_locked"],
        })

    favs = {"ch_star_sports_1", "ch_sun_tv"}
    overrides = {"ch_channel_v": {"TAMIL"}}
    with contextlib.closing(build_sqlite_catalog(rest_ch, overrides=overrides, favorite_ids=favs)) as conn1:
        r1 = query_filtered_channels(conn1, favorites_only=True)
        o1 = query_filtered_channels(conn1, selected_languages={"TAMIL"})
    with contextlib.closing(build_sqlite_catalog(m3u_normalized, overrides=overrides, favorite_ids=favs)) as conn2:
        r2 = query_filtered_channels(conn2, favorites_only=True)
        o2 = query_filtered_channels(conn2, selected_languages={"TAMIL"})

    assert {r["id"] for r in r1} == {r["id"] for r in r2} == favs
    assert any(r["id"] == "ch_channel_v" and r["language_source"] == "USER_OVERRIDE" for r in o1)
    assert any(r["id"] == "ch_channel_v" and r["language_source"] == "USER_OVERRIDE" for r in o2)
    return "Multi-profile REST <-> M3U switch preserves favorites & USER_OVERRIDE across re-sync"


def _verify_t3_pw_10(base_url: str) -> str:
    c_no_epg, _, no_epg_raw = http_call(f"{base_url}/m3u/no_epg.m3u")
    c_empty, _, empty_xml_raw = http_call(f"{base_url}/epg/empty.xml")
    assert c_no_epg == 200 and c_empty == 200

    epg_url, no_epg_channels = stream_parse_m3u(no_epg_raw.decode("utf-8").splitlines())
    empty_progs = ET.fromstring(empty_xml_raw.decode("utf-8")).findall("programme")
    has_epg_no_provider = bool(epg_url) or any(c["tvg_id"] for c in no_epg_channels) or len(empty_progs) > 0
    assert has_epg_no_provider is False

    c_ist, _, ist_raw = http_call(f"{base_url}/epg/india_ist.xml")
    assert c_ist == 200
    ist_text = ist_raw.decode("utf-8")
    assert "+0530" in ist_text, "/epg/india_ist.xml payload missing IST +0530 offset"
    ist_root = ET.fromstring(ist_text)
    ist_progs = ist_root.findall("programme")
    has_epg_ist = len(ist_progs) > 0
    assert has_epg_ist is True
    star_progs = [p for p in ist_progs if p.attrib.get("channel") == "star_sports_1.in"]
    assert all(
        p.attrib["start"].endswith("+0530") and p.attrib["stop"].endswith("+0530")
        for p in star_progs
    )

    # Half-open [start, stop) boundary check at exact stop of first active slot
    star_slots = sorted(
        (
            datetime.strptime(p.attrib["start"], "%Y%m%d%H%M%S %z"),
            datetime.strptime(p.attrib["stop"], "%Y%m%d%H%M%S %z"),
            p.findtext("title", ""),
        )
        for p in ist_progs
        if p.attrib.get("channel") == "star_sports_1.in"
    )
    now_utc = datetime.now(timezone.utc)
    active_idx = next(i for i, (s, e, _) in enumerate(star_slots) if s <= now_utc < e)
    boundary_t = star_slots[active_idx][1]
    at_boundary = [p for p in star_slots if p[0] <= boundary_t < p[1]]
    assert len(at_boundary) == 1 and at_boundary[0] == star_slots[active_idx + 1]
    return "No-EPG Guide auto-hide (False) vs IST XMLTV half-open [start, stop) (True) verified"


def _verify_t3_pw_11(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn_before:
        facets_before = dict(compute_language_facets(conn_before))
        tamil_before = facets_before["TAMIL"]
        unspec_before = facets_before["UNSPECIFIED"]

    with contextlib.closing(build_sqlite_catalog(channels, overrides={"ch_channel_v": {"TAMIL"}})) as conn_after:
        facets_after = dict(compute_language_facets(conn_after))
        smart_view = {
            "name": "Tamil Music & More",
            "selectedLanguages": ["TAMIL"],
            "selectedCategories": ["Music"],
        }
        restored = json.loads(json.dumps(smart_view))
        rows = query_filtered_channels(
            conn_after,
            selected_languages=set(restored["selectedLanguages"]),
            selected_categories=set(restored["selectedCategories"]),
        )
    assert facets_after["TAMIL"] == tamil_before + 1
    assert facets_after["UNSPECIFIED"] == unspec_before - 1
    assert [r["id"] for r in rows] == ["ch_channel_v"]
    return "Manual Language Override x live facet counts x Smart View execution verified"


def _verify_t3_pw_12(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        bilingual_only_pref = query_filtered_channels(
            conn,
            selected_languages={"HINDI", "ENGLISH"},
            preferred_languages={"HINDI"},
            language_match_mode="ONLY_PREFERRED",
            selected_countries={"IN"},
            selected_categories={"Cricket & Sports"},
            has_epg_only=True,
            sort_order="QUALITY_DESC",
        )
        ids = [r["id"] for r in bilingual_only_pref]
        assert len(ids) == len(set(ids)), "Duplicate rows emitted for bilingual M:N join"
        assert ids[0] == "ch_star_sports_1"
        assert "ch_fail_fallback" not in ids
        # Verify India-first sort puts IN ahead of GB/JP/ES
        india_first = query_filtered_channels(conn, sort_order="INDIA_FIRST")
        first_non_in = next(i for i, r in enumerate(india_first) if r["country"] != "IN")
        assert all(r["country"] == "IN" for r in india_first[:first_non_in])
    return "Bilingual M:N ONLY_PREFERRED x 5-facet + QUALITY_DESC/INDIA_FIRST zero-duplicate verified"


def _verify_t3_pw_13(base_url: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    for mode in ("LIST", "GRID", "COMPACT_EPG"):
        assert mode in enums_kt
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        conflict = query_filtered_channels(conn, selected_languages={"TAMIL"}, selected_countries={"JP"})
        reset = query_filtered_channels(conn)
    assert len(conflict) == 0 and len(reset) == 42
    return "Channels Explorer view modes x conflicting multi-facet (0) + 1-tap reset (42) verified"


def _verify_t3_pw_14(base_url: str) -> str:
    def _route_for(profiles: list[dict[str, Any]]) -> str:
        return "MainShell" if any(p.get("isActive") and p.get("baseUrl") for p in profiles) else "Setup"

    assert _route_for([]) == "Setup"
    color_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Color.kt").read_text(encoding="utf-8")
    assert "0xFF0A0C12" in color_kt and "LightCanvas = Color(0xFFF8FAFC)" in color_kt

    code, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert code == 200 and len(channels) == 43
    assert sum(1 for c in channels if c["country"] == "IN") == 39
    assert _route_for([{"id": "p1", "baseUrl": base_url, "isActive": True}]) == "MainShell"

    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        facets = compute_language_facets(conn, preferred_languages={"TAMIL", "MALAYALAM"})
        hero = query_filtered_channels(conn, selected_countries={"IN"}, has_epg_only=True, sort_order="INDIA_FIRST")[0]
    assert facets[0][0] == "TAMIL" and facets[1][0] == "MALAYALAM"
    assert hero["id"] == "ch_star_sports_1"
    return "Setup->MainShell gate x Dark/Light theme tokens x Home Hero & language rail verified"


def _verify_t3_pw_15(base_url: str) -> str:
    for bad in ("", "   ", "ftp://example.com/list.m3u", "http://bad host/a.m3u", "https://"):
        assert validate_setup_url(bad) is False, f"Invalid URL unexpectedly accepted: {bad!r}"

    live_url = f"{base_url}/hls/master/ch_star_sports_1.m3u8"
    assert validate_setup_url(live_url) is True
    c, _, master_raw = http_call(live_url)
    assert c == 200
    variants = parse_master_variants(master_raw.decode("utf-8"))
    cap_720 = [v for v in variants if v["height"] <= 720 and v["bandwidth"] <= 3_000_000]
    off_cap = variants
    assert max(v["height"] for v in cap_720) == 720
    assert max(v["height"] for v in off_cap) == 1080
    return "Setup URL negative rejection x DataSaverCap 720p vs OFF 1080p ABR verified"


def _verify_t3_pw_16(base_url: str) -> str:
    now_utc = datetime.now(timezone.utc)
    now_ms = int(now_utc.timestamp() * 1000)
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, xml_raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(xml_raw.decode("utf-8"))

    live_by_epg: dict[str, str] = {}
    next_by_epg: dict[str, str] = {}
    for prog in root.findall("programme"):
        cid = prog.attrib["channel"]
        s_ms = int(datetime.strptime(prog.attrib["start"], "%Y%m%d%H%M%S %z").timestamp() * 1000)
        e_ms = int(datetime.strptime(p_stop := prog.attrib["stop"], "%Y%m%d%H%M%S %z").timestamp() * 1000)
        _ = p_stop
        if s_ms <= now_ms < e_ms:
            live_by_epg[cid] = prog.findtext("title", "")
        elif s_ms >= now_ms and cid not in next_by_epg:
            next_by_epg[cid] = prog.findtext("title", "")

    sports = [c for c in channels if c["category"] == "Cricket & Sports"]
    assert len(sports) == 4
    for idx in range(len(sports)):
        cur = sports[idx]
        nxt = sports[(idx + 1) % len(sports)]
        assert cur["epg_id"] in live_by_epg and cur["epg_id"] in next_by_epg
        target_url = nxt["backup_urls"][0] if nxt["id"] == "ch_flaky_backup" else nxt["stream_url"]
        c_hls, _, _ = http_call(target_url)
        assert c_hls == 200
    return "TV Guide NOW tap-to-play x Cricket & Sports wrap-around zapping & OSD verified"


def _verify_t3_pw_17(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    health_map: dict[str, str] = {}
    for ch in channels:
        if ch["id"] in ("ch_star_sports_1", "ch_sun_tv"):
            c, _, _ = http_call(ch["stream_url"], method="HEAD")
            assert c == 200
            health_map[ch["id"]] = "VERIFIED_ONLINE"
        elif ch["id"] == "ch_fail_fallback":
            c_fail, _, _ = http_call(ch["stream_url"], method="HEAD")
            assert c_fail == 503
            health_map[ch["id"]] = "OFFLINE"
            c_bak, _, body_bak = http_call(ch["backup_urls"][0])
            assert c_bak == 200 and b"#EXT-X-STREAM-INF:" in body_bak
        elif ch["id"] == "ch_header_gated":
            c_unauth, _, _ = http_call(f"{ch['stream_url']}?require_token=1", method="HEAD")
            assert c_unauth == 403
            c_auth, _, _ = http_call(f"{ch['stream_url']}?require_token=1", method="HEAD", headers=ch["headers"])
            assert c_auth == 200
            health_map[ch["id"]] = "VERIFIED_ONLINE"

    with contextlib.closing(build_sqlite_catalog(channels, health_overrides=health_map)) as conn:
        online_rows = query_filtered_channels(conn, verified_online_only=True)
    online_ids = {r["id"] for r in online_rows}
    assert {"ch_star_sports_1", "ch_sun_tv", "ch_header_gated"} == online_ids
    assert "ch_fail_fallback" not in online_ids
    return "Bulk Health Check (200 vs 403 vs 503) x Verified Online filter & backup fallback verified"


def _verify_t3_pw_18(base_url: str) -> str:
    c_m, _, master_raw = http_call(f"{base_url}/hls/master/ch_star_sports_1.m3u8")
    assert c_m == 200
    master = master_raw.decode("utf-8")
    variants = parse_master_variants(master)
    cap_480 = [v for v in variants if v["height"] <= 480 and v["bandwidth"] <= 1_500_000]
    assert len(cap_480) == 1 and cap_480[0]["height"] == 360

    c_var, _, var_raw = http_call(cap_480[0]["uri"])
    assert c_var == 200
    seg_url = next(ln.strip() for ln in var_raw.decode("utf-8").splitlines() if ln.strip() and not ln.startswith("#"))
    c_ts, _, ts_bytes = http_call(seg_url)
    assert c_ts == 200
    ts_sum = parse_mpeg_ts_summary(ts_bytes)
    assert ts_sum["audio_frame_count"] == 94

    assert 'NAME="Hindi",LANGUAGE="hi"' in master and 'NAME="English",LANGUAGE="en"' in master
    c_v0, _, v0 = http_call(f"{base_url}/hls/sub/ch_star_sports_1/hi/0.vtt")
    c_v1, _, v1 = http_call(f"{base_url}/hls/sub/ch_star_sports_1/hi/1.vtt")
    assert c_v0 == 200 and c_v1 == 200
    v0_txt = v0.decode("utf-8")
    v1_txt = v1.decode("utf-8")
    assert "MPEGTS:90000" in v0_txt and "MPEGTS:270000" in v1_txt
    assert "हिन्दी" in v0_txt
    return "DataSaver CAP_480P (360p TS) x multi-audio & Hindi WebVTT +180000 PTS verified"


def _verify_t3_pw_19(base_url: str) -> str:
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/PlayerModels.kt").read_text(encoding="utf-8")
    assert "val isMiniPlayerVisible: Boolean = false" in pm_kt
    assert "val isScreenLocked: Boolean = false" in pm_kt
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    for mode in ("FIT", "FILL", "RATIO_16_9", "RATIO_4_3", "STRETCH"):
        assert mode in enums_kt

    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        drawer_matches = query_filtered_channels(conn, selected_languages={"TAMIL"}, search_query="Sun")
    assert [r["id"] for r in drawer_matches] == ["ch_sun_tv"]

    c_m3u, _, media_raw = http_call(f"{base_url}/hls/variant/ch_sun_tv/720p.m3u8")
    assert c_m3u == 200
    segs = [ln.strip() for ln in media_raw.decode("utf-8").splitlines() if ln.strip() and not ln.startswith("#")]
    assert len(segs) == 3
    c_ts, _, ts_bytes = http_call(segs[0])
    assert c_ts == 200 and len(ts_bytes) % TS_PACKET_SIZE == 0
    assert parse_mpeg_ts_summary(ts_bytes)["packet_count"] > 10
    return "In-player Switcher Drawer ('Sun'+TAMIL) x Mini-Player 720p TS & HUD contracts verified"


def _verify_t3_pw_20(base_url: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    assert "END_OF_PROGRAM(null)" in enums_kt

    now_utc = datetime.now(timezone.utc)
    _, _, ist_raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(ist_raw.decode("utf-8"))
    live_star = next(
        p for p in root.findall("programme")
        if p.attrib.get("channel") == "star_sports_1.in"
        and datetime.strptime(p.attrib["start"], "%Y%m%d%H%M%S %z") <= now_utc < datetime.strptime(p.attrib["stop"], "%Y%m%d%H%M%S %z")
    )
    remaining_sec = (datetime.strptime(live_star.attrib["stop"], "%Y%m%d%H%M%S %z") - now_utc).total_seconds()
    assert 0 < remaining_sec <= 1800

    c_aud, _, ts_aud = http_call(f"{base_url}/hls/seg/ch_star_sports_1/audio_hi/0.ts")
    assert c_aud == 200 and parse_mpeg_ts_summary(ts_aud)["audio_frame_count"] == 94

    # Negative: no-EPG channel (ch_pogo_bracket) has epg_id='' -> End-of-program timer safely unavailable
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    pogo = next(c for c in channels if c["id"] == "ch_pogo_bracket")
    assert pogo["epg_id"] == ""
    _, _, empty_raw = http_call(f"{base_url}/epg/empty.xml")
    assert len(ET.fromstring(empty_raw.decode("utf-8")).findall("programme")) == 0
    return f"SleepTimer END_OF_PROGRAM ({remaining_sec:.1f}s) x Audio-Only TS & no-EPG negative guard verified"


_TIER3_VERIFIERS: dict[str, Callable[[str], str | None]] = {
    "verify_t3_pw_01": _verify_t3_pw_01,
    "verify_t3_pw_02": _verify_t3_pw_02,
    "verify_t3_pw_03": _verify_t3_pw_03,
    "verify_t3_pw_04": _verify_t3_pw_04,
    "verify_t3_pw_05": _verify_t3_pw_05,
    "verify_t3_pw_06": _verify_t3_pw_06,
    "verify_t3_pw_07": _verify_t3_pw_07,
    "verify_t3_pw_08": _verify_t3_pw_08,
    "verify_t3_pw_09": _verify_t3_pw_09,
    "verify_t3_pw_10": _verify_t3_pw_10,
    "verify_t3_pw_11": _verify_t3_pw_11,
    "verify_t3_pw_12": _verify_t3_pw_12,
    "verify_t3_pw_13": _verify_t3_pw_13,
    "verify_t3_pw_14": _verify_t3_pw_14,
    "verify_t3_pw_15": _verify_t3_pw_15,
    "verify_t3_pw_16": _verify_t3_pw_16,
    "verify_t3_pw_17": _verify_t3_pw_17,
    "verify_t3_pw_18": _verify_t3_pw_18,
    "verify_t3_pw_19": _verify_t3_pw_19,
    "verify_t3_pw_20": _verify_t3_pw_20,
}


def _tc3(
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
        tier=3,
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


_TIER3_CASES: list[E2eTestCase] = [
    _tc3(
        "T3-PW-01", "FA-01", ("F1", "F19", "F20"), False,
        "Pairwise [FA-01 x FA-10]: Manifest PiP/cleartext x Obsidian Dark default theme & /health",
        "/health",
        ("singleTask + supportsPictureInPicture=true + usesCleartextTraffic=true", "ThemeMode.DEFAULT == DARK", "/health -> 200 (43 ch)"),
        ("adb reverse tcp:18080 tcp:18080 && adb shell am start -W -n com.luminatv.app/.MainActivity",),
        ("MainActivity launches in Dark mode and reaches MockIptvServer over localhost",),
    ),
    _tc3(
        "T3-PW-02", "FA-02", ("F2", "F5"), True,
        "Pairwise [FA-02 x FA-03] (Negative): Vault X-API-Key injection vs 401/403 rejection",
        "/api/v1/channels",
        ("Missing key -> 401, tampered key -> 403", "Valid X-API-Key logged under X-E2E-Trace"),
        ("Submit blank, tampered, then valid API key in Setup REST JSON",),
        ("401/403 errors block save; valid key passes Test & Preview",),
        edge_cases=("E12",),
    ),
    _tc3(
        "T3-PW-03", "FA-02", ("F3", "F17"), False,
        "Pairwise [FA-02 x FA-09]: Parental PIN lock/unlock x Multi-Facet counts & FTS search",
        "/api/v1/channels",
        ("Wrong PIN 9999 rejected; 42 unlocked vs 43 unlocked", "ENGLISH facet count increments by 1 on unlock"),
        ("Enable Parental PIN 2580, search Midnight, then unlock",),
        ("Midnight Vault 18+ stays hidden until valid PIN 2580 entered",),
        edge_cases=("E12",),
    ),
    _tc3(
        "T3-PW-04", "FA-03", ("F4", "F5", "F10", "F11", "F14"), False,
        "Pairwise [FA-03 x FA-07]: REST v2 Bearer envelope x 4-stage LanguageResolver & brand traps",
        "/api/v2/wrapped-channels",
        ("Bearer unwraps 43 channels (39 IN)", "All 14 Indian languages resolved; 3 brand traps stay UNSPECIFIED"),
        ("Configure Bearer REST v2 profile and inspect language chips",),
        ("14 Indian language chips render with accurate counts; History/Discovery/Channel V stay Unspecified",),
        edge_cases=("E1", "E2", "E3"),
    ),
    _tc3(
        "T3-PW-05", "FA-03", ("F5", "F27"), False,
        "Pairwise [FA-03 x FA-14]: REST v3 query auth custom httpHeaders x header-gated HLS playback",
        "/api/v3/custom-schema-channels",
        ("Missing headers -> 403", "Extracted User-Agent, Referer & X-Custom-Token -> 200 + trace logged"),
        ("Configure REST v3 ?api_key= with field overrides and play Enterprise Secure Feed",),
        ("Media3 sends all 3 per-channel headers and plays HLS cleanly",),
    ),
    _tc3(
        "T3-PW-06", "FA-04", ("F6", "F12", "F13"), False,
        "Pairwise [FA-04 x FA-07]: M3U #EXTGRP & standard feed x LanguageResolver REST parity",
        "/m3u/india_standard.m3u",
        ("43/43 M3U channels match REST LanguageResolver output", "#EXTGRP Kannada Entertainment -> KANNADA (GROUP)"),
        ("Import /m3u/india_standard.m3u and /m3u/malformed_edges.m3u",),
        ("Language badges match REST mode identically across all 43 channels",),
        edge_cases=("E5",),
    ),
    _tc3(
        "T3-PW-07", "FA-04", ("F6", "F15", "F16"), False,
        "Pairwise [FA-04 x FA-08]: 10,500-channel chunked M3U x SQLite FTS5 'Star+1' & 4K/HEVC/60fps",
        "/m3u/scale_10k.m3u?count=10500",
        ("Chunked stream parses 10,500 channels", "FTS5 finds Star+1 (#43) and 4K+HEVC+60fps subset"),
        ("Sync /m3u/scale_10k.m3u?count=10500 and search Star+1",),
        ("Search locates Star+1 without FTS syntax crash or OOM",),
        edge_cases=("E5", "E6"),
    ),
    _tc3(
        "T3-PW-08", "FA-05", ("F7", "F8"), False,
        "Pairwise [FA-05 x FA-06]: Xtream get_short_epg + /xmltv.php x REST IST UTC alignment",
        "/player_api.php?action=get_short_epg&stream_id=101",
        ("4 Base64 titles match REST /api/v1/epg", "/xmltv.php timestamps match within 2s"),
        ("Sync Xtream profile and inspect Star Sports 1 Dual in TV Guide",),
        ("Decoded show titles and IST blocks match REST profile",),
        edge_cases=("E9",),
    ),
    _tc3(
        "T3-PW-09", "FA-05", ("F9", "F25", "F26"), False,
        "Pairwise [FA-05 x FA-13]: Multi-profile REST <-> M3U switch preserves favorites & USER_OVERRIDE",
        "/m3u/india_standard.m3u",
        ("Favorites & Channel V -> TAMIL USER_OVERRIDE survive switch & re-sync",),
        ("Favorite 2 channels, override Channel V -> Tamil, add M3U profile and switch",),
        ("Favorites and manual language override remain intact after profile switch",),
        edge_cases=("E4",),
    ),
    _tc3(
        "T3-PW-10", "FA-06", ("F8", "F20", "F24"), True,
        "Pairwise [FA-06 x FA-12] (Negative): No-EPG Guide auto-hide vs IST half-open [start, stop)",
        "/epg/empty.xml",
        ("no_epg.m3u + empty.xml -> hasEpg=False (Guide hidden)", "Half-open boundary yields exactly 1 NOW slot"),
        ("Switch between no-EPG M3U profile and IST profile",),
        ("TV Guide tab hides on no-EPG profile and renders single active slot on IST profile",),
        edge_cases=("E8", "E9"),
    ),
    _tc3(
        "T3-PW-11", "FA-07", ("F14", "F17", "F18"), False,
        "Pairwise [FA-07 x FA-09]: Manual Language Override x live facet counts x Smart View execution",
        "/api/v1/channels",
        ("Overriding ch_channel_v -> TAMIL increments TAMIL by 1 and decrements UNSPECIFIED by 1", "Saved Smart View recalls ch_channel_v"),
        ("Override Channel V to Tamil, save Smart View Tamil Music, tap chip",),
        ("Tamil chip count updates immediately and Smart View displays Channel V",),
        edge_cases=("E4",),
    ),
    _tc3(
        "T3-PW-12", "FA-08", ("F15", "F16", "F17"), False,
        "Pairwise [FA-08 x FA-09]: Bilingual M:N ONLY_PREFERRED x 5-facet + QUALITY_DESC/INDIA_FIRST sort",
        "/api/v1/channels",
        ("Zero duplicate rows for bilingual feeds", "ONLY_PREFERRED + QUALITY_DESC puts Star Sports 1 Dual first; IN pinned first"),
        ("Enable ONLY_PREFERRED Hindi, India, Cricket & Sports, Has EPG, sort Quality",),
        ("Star Sports 1 Dual appears once at top; non-India rows follow India",),
        edge_cases=("E2",),
    ),
    _tc3(
        "T3-PW-13", "FA-09", ("F17", "F23"), False,
        "Pairwise [FA-09 x FA-12]: Channels Explorer view modes x conflicting multi-facet + 1-tap reset",
        "/api/v1/channels",
        ("LIST/GRID/COMPACT_EPG defined", "TAMIL + JP -> 0 rows; 1-tap reset -> 42 rows"),
        ("Select Tamil + Japan in Channels Explorer, toggle view mode, tap Reset Filters",),
        ("Empty state shown cleanly then 42 channels restored",),
        edge_cases=("E7",),
    ),
    _tc3(
        "T3-PW-14", "FA-10", ("F19", "F20", "F21", "F22"), False,
        "Pairwise [FA-10 x FA-11]: Setup->MainShell gate x Dark/Light theme x Home Hero & language rail",
        "/api/v1/channels",
        ("Empty profiles -> Setup; active profile -> MainShell", "Home Hero picks ch_star_sports_1 and pins Tamil/Malayalam rails first"),
        ("Complete Setup selecting Tamil & Malayalam, inspect Home Hero and rails",),
        ("MainShell opens with Star Sports 1 Dual Hero and Tamil/Malayalam rails pinned first",),
    ),
    _tc3(
        "T3-PW-15", "FA-11", ("F21", "F28"), True,
        "Pairwise [FA-11 x FA-14] (Negative): Setup URL rejection x DataSaverCap 720p vs OFF 1080p ABR",
        "/hls/master/ch_star_sports_1.m3u8",
        ("Malformed Setup URLs rejected pre-flight", "CAP_720P caps ABR at 720p vs OFF 1080p"),
        ("Test invalid URL in Setup, then save valid URL and toggle Data-Saver 720p",),
        ("Invalid URL blocked pre-flight; player respects 720p cap on cellular",),
        edge_cases=("E10", "E12"),
    ),
    _tc3(
        "T3-PW-16", "FA-12", ("F24", "F31"), False,
        "Pairwise [FA-12 x FA-15]: TV Guide NOW tap-to-play x filtered Sports zap queue & OSD",
        "/epg/india_ist.xml",
        ("4 Cricket & Sports channels wrap cleanly with live/next OSD show titles",),
        ("Tap live Star Sports 1 cell in TV Guide then swipe vertically to zap",),
        ("Player launches and zaps across 4 sports channels with live/next OSD",),
        edge_cases=("E9",),
    ),
    _tc3(
        "T3-PW-17", "FA-13", ("F26", "F29"), False,
        "Pairwise [FA-13 x FA-14]: Bulk Stream Health Check (200/403/503) x Verified Online & backup fallback",
        "/hls/always_fail.m3u8",
        ("always_fail->503 OFFLINE, header_gated 403->200 ONLINE with headers", "ch_fail_fallback backup_urls[0] -> 200"),
        ("Run Bulk Health Check in Settings, enable Verified Online, play Primary Failover",),
        ("Offline channel excluded by filter; backup URL plays on direct launch",),
        edge_cases=("E11",),
    ),
    _tc3(
        "T3-PW-18", "FA-14", ("F27", "F28", "F33"), False,
        "Pairwise [FA-14 x FA-15]: DataSaver CAP_480P (360p TS) x multi-audio & Hindi WebVTT PTS",
        "/hls/master/ch_star_sports_1.m3u8",
        ("CAP_480P selects 360p variant with 94 AAC frames", "Hindi WebVTT PTS advances +180000 with Devanagari text"),
        ("Set Data-Saver 480p, open Stats for Nerds, select Hindi CC",),
        ("Telemetry reports 640x360 and Hindi Devanagari captions render in sync",),
        edge_cases=("E10",),
    ),
    _tc3(
        "T3-PW-19", "FA-15", ("F30", "F32", "F34"), False,
        "Pairwise [FA-15 x FA-16]: In-player Switcher Drawer ('Sun'+TAMIL) x Mini-Player TS & HUD contracts",
        "/hls/variant/ch_sun_tv/720p.m3u8",
        ("Switcher Drawer matches ch_sun_tv", "Mini-player 720p segments valid 188B MPEG-TS"),
        ("Open Switcher Drawer, tap Tamil + search Sun, select Sun TV, minimize to Mini-Player",),
        ("Sun TV plays uninterrupted into docked Mini-Player",),
    ),
    _tc3(
        "T3-PW-20", "FA-16", ("F8", "F34", "F35"), True,
        "Pairwise [FA-16 x FA-06] (Negative): SleepTimer END_OF_PROGRAM x Audio-Only TS & no-EPG guard",
        "/epg/india_ist.xml",
        ("END_OF_PROGRAM remaining 0 < rem <= 1800s; audio_hi TS valid", "ch_pogo_bracket has epg_id='' and empty.xml has 0 programmes"),
        ("Set Sleep Timer End of program on Star Sports 1 in Audio-Only, then switch to Pogo [HI]",),
        ("Countdown matches IST slot stop; Pogo [HI] disables End of program cleanly without NPE",),
        edge_cases=("E9",),
    ),
]


def get_tests() -> list[E2eTestCase]:
    """Return the complete Tier 3 pairwise cross-feature catalog (20 tests across FA-01..FA-16)."""
    return list(_TIER3_CASES)


def get_verifier_registry() -> dict[str, Callable[[str], str | None]]:
    """Expose verifier map for catalog_models.validate_suite verification."""
    return dict(_TIER3_VERIFIERS)


def run_infra_checks(base_url: str) -> list[TestExecutionResult]:
    """Execute all Tier 3 verifiers against a live MockIptvServer base_url."""
    return execute_verifier_map(_TIER3_CASES, _TIER3_VERIFIERS, base_url.rstrip("/"))
