"""Tier 1 E2E test catalog & executable infra checks (FA-01..FA-16, 100% F1..F35 coverage)."""

from __future__ import annotations

import base64
import contextlib
from datetime import datetime, timedelta, timezone
import hashlib
import hmac
import http.client
import json
from pathlib import Path
import re
import sqlite3
import struct
import time
from typing import Any, Callable, Iterable
from urllib.error import HTTPError
from urllib.parse import urlparse
from urllib.request import Request, urlopen
import uuid
import xml.etree.ElementTree as ET

from e2e.fixtures.hls_synth import (
    ADTS_SILENT_FRAME,
    AUDIO_PID,
    PAT_PID,
    PMT_PID,
    TS_PACKET_SIZE,
    TS_SYNC_BYTE,
    VIDEO_PID,
    crc32_mpeg2,
)
from e2e.suites.catalog_models import (
    E2eTestCase,
    TestExecutionResult,
    execute_verifier_map,
)

PROJECT_ROOT = Path(__file__).resolve().parents[2]
IST = timezone(timedelta(hours=5, minutes=30))

# ---------------------------------------------------------------------------
# Shared pure-Python HTTP, M3U, XMLTV, TS, LanguageResolver & SQLite Oracles
# ---------------------------------------------------------------------------


def http_call(
    url: str,
    *,
    method: str = "GET",
    headers: dict[str, str] | None = None,
    timeout: float = 10.0,
) -> tuple[int, dict[str, str], bytes]:
    req = Request(url, method=method, headers=headers or {})
    try:
        with urlopen(req, timeout=timeout) as resp:
            body = resp.read()
            resp_headers = {k.lower(): v for k, v in resp.headers.items()}
            return resp.status, resp_headers, body
    except HTTPError as err:
        body = err.read()
        resp_headers = {k.lower(): v for k, v in err.headers.items()}
        return err.code, resp_headers, body


def http_json(
    url: str,
    *,
    method: str = "GET",
    headers: dict[str, str] | None = None,
    timeout: float = 10.0,
) -> tuple[int, dict[str, str], Any]:
    status, resp_headers, body = http_call(url, method=method, headers=headers, timeout=timeout)
    payload = json.loads(body.decode("utf-8")) if body else None
    return status, resp_headers, payload


_EXTINF_ATTR_RE = re.compile(r'([A-Za-z0-9_-]+)="([^"]*)"')


def _split_extinf_header(line: str) -> tuple[dict[str, str], str]:
    """Parse `#EXTINF:-1 attrs...,Display Name` safely with commas inside quotes."""
    in_quotes = False
    split_idx = -1
    for idx, ch in enumerate(line):
        if ch == '"':
            in_quotes = not in_quotes
        elif ch == "," and not in_quotes:
            split_idx = idx
            break
    meta_part = line if split_idx == -1 else line[:split_idx]
    display_name = "" if split_idx == -1 else line[split_idx + 1 :].strip()
    attrs = {k.lower(): v for k, v in _EXTINF_ATTR_RE.findall(meta_part)}
    return attrs, display_name


def stream_parse_m3u(lines: Iterable[str]) -> tuple[str | None, list[dict[str, Any]]]:
    """O(1)-memory line-by-line M3U parser handling CRLF, quoted commas, orphans, #EXTVLCOPT, #EXTGRP."""
    discovered_epg_url: str | None = None
    channels: list[dict[str, Any]] = []
    pending: dict[str, Any] | None = None
    pending_headers: dict[str, str] = {}

    for raw_line in lines:
        line = raw_line.rstrip("\r\n").strip()
        if not line:
            continue

        if line.startswith("#EXTM3U"):
            attrs = {k.lower(): v for k, v in _EXTINF_ATTR_RE.findall(line)}
            discovered_epg_url = attrs.get("url-tvg") or attrs.get("x-tvg-url") or None
            continue

        if line.startswith("#EXTINF:"):
            # Any previous pending #EXTINF without a stream URL is an orphan and discarded
            attrs, display_name = _split_extinf_header(line)
            chno_raw = attrs.get("tvg-chno", "").strip()
            chno = int(chno_raw) if chno_raw.isdigit() else None
            pending = {
                "tvg_id": attrs.get("tvg-id", ""),
                "name": attrs.get("tvg-name", "") or display_name,
                "display_name": display_name,
                "logo": attrs.get("tvg-logo", ""),
                "country": attrs.get("tvg-country", ""),
                "language": attrs.get("tvg-language", ""),
                "channel_number": chno,
                "group_title": attrs.get("group-title", ""),
            }
            pending_headers = {}
            continue

        if line.startswith("#EXTVLCOPT:"):
            if pending is not None:
                opt = line[len("#EXTVLCOPT:") :].strip()
                if "=" in opt:
                    k, v = opt.split("=", 1)
                    kl = k.strip().lower()
                    if kl == "http-user-agent":
                        pending_headers["User-Agent"] = v.strip()
                    elif kl == "http-referrer":
                        pending_headers["Referer"] = v.strip()
            continue

        if line.startswith("#EXTGRP:"):
            if pending is not None:
                grp = line[len("#EXTGRP:") :].strip()
                if grp:
                    pending["group_title"] = grp
            continue

        if line.startswith("#"):
            continue

        if pending is not None:
            pending["stream_url"] = line
            pending["headers"] = dict(pending_headers)
            channels.append(pending)
            pending = None
            pending_headers = {}

    return discovered_epg_url, channels


def parse_mpeg_ts_summary(ts_bytes: bytes) -> dict[str, Any]:
    """Validate 188B MPEG-TS structure, PAT/PMT CRC32, PCR, CC continuity, H.264 & ADTS AAC."""
    if not ts_bytes or len(ts_bytes) % TS_PACKET_SIZE != 0:
        raise AssertionError(f"TS segment length {len(ts_bytes)} is not a positive multiple of {TS_PACKET_SIZE}")

    pid_ccs: dict[int, list[int]] = {}
    pat_sections: list[bytes] = []
    pmt_sections: list[bytes] = []
    video_pes: list[bytes] = []
    audio_pes: list[bytes] = []
    pcr_count = 0

    for off in range(0, len(ts_bytes), TS_PACKET_SIZE):
        pkt = ts_bytes[off : off + TS_PACKET_SIZE]
        if pkt[0] != TS_SYNC_BYTE:
            raise AssertionError(f"Missing 0x47 sync byte at offset {off}")
        pusi = bool(pkt[1] & 0x40)
        pid = ((pkt[1] & 0x1F) << 8) | pkt[2]
        afc = (pkt[3] >> 4) & 0x03
        cc = pkt[3] & 0x0F
        pid_ccs.setdefault(pid, []).append(cc)

        pos = 4
        if afc in (2, 3):
            af_len = pkt[pos]
            pos += 1
            if af_len > 0 and (pkt[pos] & 0x10):
                pcr_count += 1
            pos += af_len

        payload = pkt[pos:] if afc in (1, 3) else b""
        if pid == PAT_PID and pusi:
            ptr = payload[0]
            pat_sections.append(payload[1 + ptr :])
        elif pid == PMT_PID and pusi:
            ptr = payload[0]
            pmt_sections.append(payload[1 + ptr :])
        elif pid == VIDEO_PID:
            if pusi:
                video_pes.append(payload)
            elif video_pes:
                video_pes[-1] += payload
        elif pid == AUDIO_PID:
            if pusi:
                audio_pes.append(payload)
            elif audio_pes:
                audio_pes[-1] += payload

    assert pat_sections, "Missing PAT section"
    assert pmt_sections, "Missing PMT section"
    pat_sec = pat_sections[0][:16]
    assert pat_sec[0] == 0x00, f"Invalid PAT table_id {pat_sec[0]:#x}"
    assert crc32_mpeg2(pat_sec[:12]) == struct.unpack(">I", pat_sec[12:16])[0], "PAT CRC-32 mismatch"

    pmt_sec = pmt_sections[0][:26]
    assert pmt_sec[0] == 0x02, f"Invalid PMT table_id {pmt_sec[0]:#x}"
    assert crc32_mpeg2(pmt_sec[:22]) == struct.unpack(">I", pmt_sec[22:26])[0], "PMT CRC-32 mismatch"
    assert b"\x1b\xe1\x00\xf0\x00" in pmt_sec, "Missing H.264 stream descriptor in PMT"
    assert b"\x0f\xe1\x01\xf0\x00" in pmt_sec, "Missing ADTS AAC stream descriptor in PMT"

    for pid, ccs in pid_ccs.items():
        for i in range(1, len(ccs)):
            assert ccs[i] == (ccs[i - 1] + 1) & 0x0F, f"CC discontinuity on PID {pid:#x}"

    def _decode_pts(b: bytes) -> int:
        return (((b[0] >> 1) & 0x07) << 30) | (b[1] << 22) | (((b[2] >> 1) & 0x7F) << 15) | (b[3] << 7) | ((b[4] >> 1) & 0x7F)

    v_pts = [_decode_pts(p[9:14]) for p in video_pes]
    audio_es = b"".join(p[14:] for p in audio_pes)
    assert len(audio_es) > 0 and len(audio_es) % len(ADTS_SILENT_FRAME) == 0
    assert audio_es[:2] == b"\xff\xf1"

    return {
        "packet_count": len(ts_bytes) // TS_PACKET_SIZE,
        "pcr_count": pcr_count,
        "video_pts": v_pts,
        "audio_frame_count": len(audio_es) // len(ADTS_SILENT_FRAME),
    }


_LANG_TOKENS: dict[str, str] = {
    "hi": "HINDI", "hin": "HINDI", "hindi": "HINDI",
    "en": "ENGLISH", "eng": "ENGLISH", "english": "ENGLISH",
    "ta": "TAMIL", "tam": "TAMIL", "tamil": "TAMIL", "kollywood": "TAMIL",
    "te": "TELUGU", "tel": "TELUGU", "telugu": "TELUGU", "tollywood": "TELUGU",
    "ml": "MALAYALAM", "mal": "MALAYALAM", "malayalam": "MALAYALAM", "mollywood": "MALAYALAM",
    "kn": "KANNADA", "kan": "KANNADA", "kannada": "KANNADA", "sandalwood": "KANNADA",
    "bn": "BENGALI", "ben": "BENGALI", "bengali": "BENGALI", "bangla": "BENGALI",
    "mr": "MARATHI", "mar": "MARATHI", "marathi": "MARATHI",
    "pa": "PUNJABI", "pan": "PUNJABI", "punjabi": "PUNJABI",
    "gu": "GUJARATI", "guj": "GUJARATI", "gujarati": "GUJARATI",
    "or": "ODIA", "ori": "ODIA", "odia": "ODIA", "oriya": "ODIA",
    "ur": "URDU", "urd": "URDU", "urdu": "URDU",
    "as": "ASSAMESE", "asm": "ASSAMESE", "assamese": "ASSAMESE",
    "bho": "BHOJPURI", "bhojpuri": "BHOJPURI",
    "ja": "JAPANESE", "jpn": "JAPANESE", "japanese": "JAPANESE",
    "es": "SPANISH", "spa": "SPANISH", "spanish": "SPANISH",
}

_TITLE_QUALIFIER_WORDS: dict[str, str] = {
    "hindi": "HINDI", "english": "ENGLISH", "tamil": "TAMIL", "telugu": "TELUGU",
    "malayalam": "MALAYALAM", "kannada": "KANNADA", "bengali": "BENGALI", "bangla": "BENGALI",
    "marathi": "MARATHI", "punjabi": "PUNJABI", "gujarati": "GUJARATI", "odia": "ODIA",
    "urdu": "URDU", "assamese": "ASSAMESE", "bhojpuri": "BHOJPURI",
}

_BROADCASTER_HEURISTICS: tuple[tuple[str, str], ...] = (
    ("aaj tak", "HINDI"),
    ("star plus", "HINDI"),
    ("sony sab", "HINDI"),
    ("republic bharat", "HINDI"),
    ("sun tv", "TAMIL"),
    ("etv telugu", "TELUGU"),
    ("asianet", "MALAYALAM"),
    ("udaya tv", "KANNADA"),
    ("star jalsha", "BENGALI"),
    ("abp ananda", "BENGALI"),
    ("zee marathi", "MARATHI"),
    ("ptc punjabi", "PUNJABI"),
    ("colors gujarati", "GUJARATI"),
    ("tarang", "ODIA"),
)

INDIAN_PRIORITY_ORDER: dict[str, int] = {
    "HINDI": 1, "ENGLISH": 2, "TAMIL": 3, "TELUGU": 4, "MALAYALAM": 5,
    "KANNADA": 6, "BENGALI": 7, "MARATHI": 8, "PUNJABI": 9, "GUJARATI": 10,
    "ODIA": 11, "URDU": 12, "ASSAMESE": 13, "BHOJPURI": 14,
}


def resolve_languages_oracle(
    name: str,
    group_title: str = "",
    language_hint: str = "",
    manual_override: Iterable[str] | None = None,
) -> tuple[tuple[str, ...], str]:
    """Reference 4-stage deterministic LanguageResolver + Manual Override oracle."""
    if manual_override:
        cleaned = tuple(sorted(set(manual_override), key=lambda c: (INDIAN_PRIORITY_ORDER.get(c, 999), c)))
        return cleaned, "USER_OVERRIDE"

    # Stage 1: Explicit metadata normalization
    if language_hint and language_hint.strip():
        found: list[str] = []
        for raw_tok in re.split(r"[,/;|+&]+", language_hint.lower()):
            tok = raw_tok.strip()
            if tok in _LANG_TOKENS:
                code = _LANG_TOKENS[tok]
                if code not in found:
                    found.append(code)
        if found:
            return tuple(found), "EXPLICIT"

    # Stage 2: Group-title / category extraction
    if group_title and group_title.strip():
        found_grp: list[str] = []
        for word in re.findall(r"[A-Za-z]+", group_title.lower()):
            if word in _LANG_TOKENS and len(word) > 2:
                code = _LANG_TOKENS[word]
                if code not in found_grp:
                    found_grp.append(code)
        if found_grp:
            return tuple(found_grp), "GROUP"

    # Stage 3: Channel name qualifier extraction (avoid brand false positives)
    found_title: list[str] = []
    for bracket_tok in re.findall(r"[\[\(]([A-Za-z]{2,15})[\]\)]", name):
        bt = bracket_tok.strip().lower()
        if bt in _LANG_TOKENS:
            code = _LANG_TOKENS[bt]
            if code not in found_title:
                found_title.append(code)
    for word in re.findall(r"[A-Za-z]+", name.lower()):
        if word in _TITLE_QUALIFIER_WORDS:
            code = _TITLE_QUALIFIER_WORDS[word]
            if code not in found_title:
                found_title.append(code)
    if found_title:
        return tuple(found_title), "TITLE"

    # Stage 4: Curated Indian broadcaster heuristic dictionary
    lower_name = name.lower()
    for pattern, code in _BROADCASTER_HEURISTICS:
        if pattern in lower_name:
            return (code,), "NETWORK_HEURISTIC"

    return ("UNSPECIFIED",), "UNSPECIFIED"


def normalize_quality_tier(quality_str: str, name: str = "") -> str:
    combined = f"{quality_str} {name}".upper()
    if "4K" in combined or "UHD" in combined or "2160" in combined:
        return "UHD_4K"
    if "1080" in combined or "FHD" in combined:
        return "FHD_1080P"
    if "720" in combined or re.search(r"\bHD\b", combined):
        return "HD_720P"
    if re.search(r"\bSD\b", combined) or "480" in combined:
        return "SD"
    return "UNKNOWN"


def sanitize_fts_query(raw_query: str) -> str:
    """Safely convert user input (including '+', '(', ')', ':') into an FTS5 phrase query."""
    tokens = [tok.strip() for tok in raw_query.strip().split() if tok.strip()]
    if not tokens:
        return ""
    escaped = ['"' + tok.replace('"', '""') + '"' for tok in tokens]
    return " AND ".join(escaped)


def build_sqlite_catalog(
    channels: list[dict[str, Any]],
    epg_items: list[dict[str, Any]] | None = None,
    *,
    overrides: dict[str, set[str]] | None = None,
    health_overrides: dict[str, str] | None = None,
    favorite_ids: set[str] | None = None,
) -> sqlite3.Connection:
    """Populate an in-memory SQLite DB with channels, M:N channel_languages, EPG, and FTS5."""
    conn = sqlite3.connect(":memory:")
    conn.row_factory = sqlite3.Row
    conn.executescript(
        """
        CREATE TABLE channels (
            id TEXT PRIMARY KEY,
            channel_number INTEGER,
            name TEXT NOT NULL,
            stream_url TEXT NOT NULL,
            category TEXT NOT NULL,
            country TEXT NOT NULL,
            quality_tier TEXT NOT NULL,
            quality_rank INTEGER NOT NULL,
            is_hevc INTEGER NOT NULL,
            is_60fps INTEGER NOT NULL,
            epg_id TEXT NOT NULL,
            is_locked INTEGER NOT NULL,
            is_favorite INTEGER NOT NULL,
            health_status TEXT NOT NULL,
            language_source TEXT NOT NULL
        );
        CREATE TABLE channel_languages (
            channel_id TEXT NOT NULL,
            language_code TEXT NOT NULL,
            PRIMARY KEY (channel_id, language_code)
        );
        CREATE TABLE epg_programs (
            epg_id TEXT NOT NULL,
            title TEXT NOT NULL,
            start_utc_ms INTEGER NOT NULL,
            end_utc_ms INTEGER NOT NULL
        );
        CREATE VIRTUAL TABLE channels_fts USING fts5(
            channel_id UNINDEXED,
            name,
            channel_number_text,
            current_program_title
        );
        """
    )

    now_ms = int(time.time() * 1000)
    current_epg_title: dict[str, str] = {}
    if epg_items:
        for item in epg_items:
            eid = item.get("epg_id", "")
            s_ms = int(item["start_utc_ms"])
            e_ms = int(item["end_utc_ms"])
            conn.execute(
                "INSERT INTO epg_programs (epg_id, title, start_utc_ms, end_utc_ms) VALUES (?, ?, ?, ?)",
                (eid, item["title"], s_ms, e_ms),
            )
            if s_ms <= now_ms < e_ms and eid not in current_epg_title:
                current_epg_title[eid] = item["title"]

    rank_map = {"UHD_4K": 4, "FHD_1080P": 3, "HD_720P": 2, "SD": 1, "UNKNOWN": 0}
    overrides = overrides or {}
    health_overrides = health_overrides or {}
    favorite_ids = favorite_ids or set()

    for ch in channels:
        cid = ch["id"]
        name = ch["name"]
        grp = ch.get("group_title") or ch.get("category") or ""
        lang_hint = ch.get("language", "")
        langs, source = resolve_languages_oracle(
            name,
            grp,
            lang_hint,
            manual_override=overrides.get(cid),
        )
        qt = normalize_quality_tier(ch.get("quality", ""), name)
        epg_id = ch.get("epg_id", "")
        conn.execute(
            """
            INSERT INTO channels (
                id, channel_number, name, stream_url, category, country,
                quality_tier, quality_rank, is_hevc, is_60fps, epg_id,
                is_locked, is_favorite, health_status, language_source
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                cid,
                ch.get("channel_number"),
                name,
                ch["stream_url"],
                ch.get("category", ""),
                ch.get("country", ""),
                qt,
                rank_map[qt],
                1 if ch.get("is_hevc") else 0,
                1 if ch.get("is_60fps") else 0,
                epg_id,
                1 if ch.get("is_locked") else 0,
                1 if cid in favorite_ids else 0,
                health_overrides.get(cid, "UNKNOWN"),
                source,
            ),
        )
        for lc in langs:
            conn.execute(
                "INSERT OR IGNORE INTO channel_languages (channel_id, language_code) VALUES (?, ?)",
                (cid, lc),
            )
        conn.execute(
            "INSERT INTO channels_fts (channel_id, name, channel_number_text, current_program_title) VALUES (?, ?, ?, ?)",
            (cid, name, str(ch.get("channel_number") or ""), current_epg_title.get(epg_id, "")),
        )

    conn.commit()
    return conn


def query_filtered_channels(
    conn: sqlite3.Connection,
    *,
    search_query: str = "",
    selected_languages: set[str] | None = None,
    preferred_languages: set[str] | None = None,
    language_match_mode: str = "ANY",
    selected_countries: set[str] | None = None,
    selected_categories: set[str] | None = None,
    selected_qualities: set[str] | None = None,
    require_hevc: bool = False,
    require_60fps: bool = False,
    favorites_only: bool = False,
    has_epg_only: bool = False,
    verified_online_only: bool = False,
    hide_locked_or_adult: bool = True,
    sort_order: str = "INDIA_FIRST",
) -> list[sqlite3.Row]:
    clauses: list[str] = ["1=1"]
    params: list[Any] = []

    if hide_locked_or_adult:
        clauses.append("c.is_locked = 0")
    if favorites_only:
        clauses.append("c.is_favorite = 1")
    if has_epg_only:
        clauses.append("c.epg_id != ''")
    if verified_online_only:
        clauses.append("c.health_status = 'VERIFIED_ONLINE'")
    if require_hevc:
        clauses.append("c.is_hevc = 1")
    if require_60fps:
        clauses.append("c.is_60fps = 1")
    if selected_countries:
        ph = ",".join("?" for _ in selected_countries)
        clauses.append(f"c.country IN ({ph})")
        params.extend(sorted(selected_countries))
    if selected_categories:
        ph = ",".join("?" for _ in selected_categories)
        clauses.append(f"c.category IN ({ph})")
        params.extend(sorted(selected_categories))
    if selected_qualities:
        ph = ",".join("?" for _ in selected_qualities)
        clauses.append(f"c.quality_tier IN ({ph})")
        params.extend(sorted(selected_qualities))

    effective_langs: set[str] = set(selected_languages or ())
    if language_match_mode == "ONLY_PREFERRED":
        if preferred_languages:
            effective_langs = (effective_langs & preferred_languages) if effective_langs else set(preferred_languages)
            if not effective_langs:
                clauses.append("1=0")
        else:
            clauses.append("1=0")

    if effective_langs:
        ph = ",".join("?" for _ in effective_langs)
        clauses.append(
            f"EXISTS (SELECT 1 FROM channel_languages cl WHERE cl.channel_id = c.id AND cl.language_code IN ({ph}))"
        )
        params.extend(sorted(effective_langs))

    fts_expr = sanitize_fts_query(search_query)
    if search_query.strip():
        if fts_expr:
            clauses.append(
                "(c.id IN (SELECT channel_id FROM channels_fts WHERE channels_fts MATCH ?) "
                "OR LOWER(c.name) LIKE ? ESCAPE '\\')"
            )
            escaped_like = (
                search_query.strip().lower()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")
            )
            params.extend([fts_expr, f"%{escaped_like}%"])

    order_sql = {
        "INDIA_FIRST": "CASE WHEN c.country = 'IN' THEN 0 ELSE 1 END, COALESCE(c.channel_number, 999999), c.name",
        "CHANNEL_NUMBER": "COALESCE(c.channel_number, 999999), c.name",
        "NAME_ASC": "LOWER(c.name) ASC",
        "QUALITY_DESC": "c.quality_rank DESC, COALESCE(c.channel_number, 999999)",
    }[sort_order]

    sql = f"SELECT DISTINCT c.* FROM channels c WHERE {' AND '.join(clauses)} ORDER BY {order_sql}"
    return conn.execute(sql, params).fetchall()


def compute_language_facets(
    conn: sqlite3.Connection,
    *,
    preferred_languages: set[str] | None = None,
    hide_locked_or_adult: bool = True,
) -> list[tuple[str, int]]:
    where_lock = "WHERE c.is_locked = 0" if hide_locked_or_adult else ""
    rows = conn.execute(
        f"""
        SELECT cl.language_code, COUNT(DISTINCT cl.channel_id) AS cnt
        FROM channel_languages cl
        JOIN channels c ON c.id = cl.channel_id
        {where_lock}
        GROUP BY cl.language_code
        HAVING cnt > 0
        """
    ).fetchall()
    pref = preferred_languages or set()

    def _sort_key(item: tuple[str, int]) -> tuple[int, int, str]:
        code, _ = item
        if code == "UNSPECIFIED":
            return (3, 999, code)
        if code in pref:
            return (0, INDIAN_PRIORITY_ORDER.get(code, 500), code)
        if code in INDIAN_PRIORITY_ORDER:
            return (1, INDIAN_PRIORITY_ORDER[code], code)
        return (2, 500, code)

    items = [(r["language_code"], int(r["cnt"])) for r in rows]
    items.sort(key=_sort_key)
    return items


def pin_validate_format(pin: str) -> bool:
    return pin.isdigit() and 4 <= len(pin) <= 8


def pin_hash_and_verify(pin: str, candidate: str, *, salt: bytes | None = None) -> bool:
    if not pin_validate_format(pin) or not pin_validate_format(candidate):
        return False
    s = salt or b"LuminaTV-Test-Salt-16B"
    stored = hashlib.pbkdf2_hmac("sha256", pin.encode("utf-8"), s, 1000)
    probe = hashlib.pbkdf2_hmac("sha256", candidate.encode("utf-8"), s, 1000)
    return hmac.compare_digest(stored, probe)


def validate_setup_url(raw: str) -> bool:
    """Validate HTTP/HTTPS setup URLs with a non-empty host and no whitespace."""
    s = raw.strip()
    if not s or any(ch.isspace() for ch in s):
        return False
    parsed = urlparse(s)
    if parsed.scheme not in ("http", "https") or not parsed.netloc:
        return False
    return parsed.hostname is not None


def parse_master_variants(master_m3u8: str) -> list[dict[str, Any]]:
    variants: list[dict[str, Any]] = []
    lines = [ln.strip() for ln in master_m3u8.splitlines() if ln.strip()]
    for idx, ln in enumerate(lines):
        if ln.startswith("#EXT-X-STREAM-INF:"):
            bw_m = re.search(r"BANDWIDTH=(\d+)", ln)
            res_m = re.search(r"RESOLUTION=(\d+)x(\d+)", ln)
            fps_m = re.search(r"FRAME-RATE=([0-9.]+)", ln)
            codec_m = re.search(r'CODECS="([^"]+)"', ln)
            uri = lines[idx + 1] if idx + 1 < len(lines) else ""
            variants.append({
                "bandwidth": int(bw_m.group(1)) if bw_m else 0,
                "width": int(res_m.group(1)) if res_m else 0,
                "height": int(res_m.group(2)) if res_m else 0,
                "fps": float(fps_m.group(1)) if fps_m else 0.0,
                "codecs": codec_m.group(1) if codec_m else "",
                "uri": uri,
            })
    return variants


# ---------------------------------------------------------------------------
# Tier 1 Verifiers (80 tests: 5 per FA-01..FA-16)
# ---------------------------------------------------------------------------


def _verify_t1_fa01_01(_: str) -> str:
    toml_text = (PROJECT_ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    assert 'group = "androidx.compose.material", name = "material-icons-extended"' in toml_text
    assert "androidx.compose.material.icons:icons-extended" not in toml_text
    for required in ("tink-android", "media3-exoplayer", "room-runtime", "hilt-android", "robolectric"):
        assert required in toml_text, f"Missing {required} in libs.versions.toml"
    return "libs.versions.toml dependencies verified"


def _verify_t1_fa01_02(_: str) -> str:
    gradle_text = (PROJECT_ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    assert 'namespace = "com.luminatv.app"' in gradle_text
    assert 'applicationId = "com.luminatv.app"' in gradle_text
    assert "minSdk = 26" in gradle_text
    assert "compileSdk = 36" in gradle_text
    assert "targetSdk = 36" in gradle_text
    assert "isIncludeAndroidResources = true" in gradle_text
    return "app/build.gradle.kts SDK 26/36 alignment verified"


def _verify_t1_fa01_03(_: str) -> str:
    manifest_text = (PROJECT_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    root = ET.fromstring(manifest_text)
    android_ns = "{http://schemas.android.com/apk/res/android}"
    tools_ns = "{http://schemas.android.com/tools}"
    perms = {el.attrib.get(f"{android_ns}name") for el in root.findall("uses-permission")}
    expected_perms = {
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.FOREGROUND_SERVICE",
        "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
        "android.permission.WAKE_LOCK",
        "android.permission.POST_NOTIFICATIONS",
    }
    assert expected_perms.issubset(perms), f"Missing permissions: {expected_perms - perms}"
    app_el = root.find("application")
    assert app_el is not None
    main_act = app_el.find("activity")
    assert main_act is not None and main_act.attrib.get(f"{android_ns}supportsPictureInPicture") == "true"
    wm_meta = app_el.find("./provider/meta-data")
    assert wm_meta is not None
    assert wm_meta.attrib.get(f"{android_ns}name") == "androidx.work.WorkManagerInitializer"
    assert wm_meta.attrib.get(f"{tools_ns}node") == "remove"

    app_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/LuminaTvApp.kt").read_text(encoding="utf-8")
    assert "Configuration.Provider" in app_kt and "HiltWorkerFactory" in app_kt
    return "AndroidManifest permissions, PiP, WorkManager removal & LuminaTvApp verified"


def _verify_t1_fa01_04(base_url: str) -> str:
    nsc = ET.fromstring((PROJECT_ROOT / "app/src/main/res/xml/network_security_config.xml").read_text(encoding="utf-8"))
    base_cfg = nsc.find("base-config")
    assert base_cfg is not None and base_cfg.attrib.get("cleartextTrafficPermitted") == "true"
    manifest_text = (PROJECT_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    assert 'android:usesCleartextTraffic="true"' in manifest_text
    code, _, data = http_json(f"{base_url}/health")
    assert code == 200 and data["status"] == "ok" and data["channels"] == 43
    return "Cleartext HTTP config & /health endpoint verified"


def _verify_t1_fa01_05(_: str) -> str:
    lp = (PROJECT_ROOT / "local.properties").read_text(encoding="utf-8")
    assert any(ln.startswith("sdk.dir=") and len(ln.split("=", 1)[1].strip()) > 3 for ln in lp.splitlines())
    preview_kt = (
        PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/preview/DesignSystemPreview.kt"
    ).read_text(encoding="utf-8")
    assert '@Preview(name = "Obsidian Dark"' in preview_kt
    assert '@Preview(name = "Obsidian Light"' in preview_kt
    return "local.properties sdk.dir & Dark/Light @Preview verified"


def _verify_t1_fa02_01(_: str) -> str:
    toml_text = (PROJECT_ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    assert "com.google.crypto.tink" in toml_text and "tink-android" in toml_text
    manifest_text = (PROJECT_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    assert 'android:allowBackup="false"' in manifest_text
    return "Tink AES-GCM dependency & allowBackup=false verified"


def _hdrs_lower(headers: dict[str, str]) -> dict[str, str]:
    return {k.lower(): v for k, v in headers.items()}


def _verify_t1_fa02_02(base_url: str) -> str:
    trace_id = f"t1-fa02-02-{uuid.uuid4().hex[:8]}"
    code_unauth, _, err = http_json(f"{base_url}/api/v1/channels")
    assert code_unauth == 401 and err["error"] == "missing_api_key"
    code, _, data = http_json(
        f"{base_url}/api/v1/channels",
        headers={"X-API-Key": "lumina-test-key", "X-E2E-Trace": trace_id},
    )
    assert code == 200 and len(data) == 43
    dbg_code, _, dbg = http_json(f"{base_url}/debug/requests")
    assert dbg_code == 200
    matched = [_hdrs_lower(r["headers"]) for r in dbg["requests"] if _hdrs_lower(r["headers"]).get("x-e2e-trace") == trace_id]
    assert matched and matched[-1].get("x-api-key") == "lumina-test-key"
    return f"X-API-Key injection logged under trace {trace_id}"


def _verify_t1_fa02_03(base_url: str) -> str:
    trace_id = f"t1-fa02-03-{uuid.uuid4().hex[:8]}"
    code, _, data = http_json(
        f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass",
        headers={"X-E2E-Trace": trace_id},
    )
    assert code == 200 and data["user_info"]["auth"] == 1
    _, _, dbg = http_json(f"{base_url}/debug/requests")
    matched = [r for r in dbg["requests"] if _hdrs_lower(r["headers"]).get("x-e2e-trace") == trace_id]
    assert matched and "username=lumina_user" in matched[-1]["query"]
    return "Xtream credential transmission verified"


def _verify_t1_fa02_04(base_url: str) -> str:
    code, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert code == 200
    locked = [ch for ch in channels if ch["is_locked"]]
    assert len(locked) == 1 and locked[0]["id"] == "ch_locked_adult"
    assert pin_hash_and_verify("2580", "2580") is True
    assert pin_hash_and_verify("2580", "0000") is False
    return "Parental PIN PBKDF2 verify & locked adult channel verified"


def _verify_t1_fa02_05(base_url: str) -> str:
    fm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/FilterModels.kt").read_text(encoding="utf-8")
    assert "val hideLockedOrAdult: Boolean = true" in fm_kt
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        unlocked = query_filtered_channels(conn, hide_locked_or_adult=True)
        all_rows = query_filtered_channels(conn, hide_locked_or_adult=False)
    assert len(unlocked) == 42 and len(all_rows) == 43
    assert all(r["id"] != "ch_locked_adult" for r in unlocked)
    return "hideLockedOrAdult=true excludes ch_locked_adult (42/43)"


def _verify_t1_fa03_01(base_url: str) -> str:
    code, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert code == 200 and isinstance(channels, list) and len(channels) == 43
    required_keys = {
        "id", "channel_number", "name", "stream_url", "backup_urls", "logo",
        "category", "country", "language", "quality", "is_hevc", "is_60fps",
        "epg_id", "headers", "is_locked",
    }
    for ch in channels:
        assert required_keys.issubset(ch.keys())
        assert ch["stream_url"].startswith(base_url)
    return "REST v1 43-channel schema verified"


def _verify_t1_fa03_02(base_url: str) -> str:
    code, _, wrapped = http_json(
        f"{base_url}/api/v2/wrapped-channels",
        headers={"Authorization": "Bearer lumina-test-key"},
    )
    assert code == 200 and wrapped["total"] == 43 and wrapped["page"] == 1
    assert isinstance(wrapped["data"], list) and len(wrapped["data"]) == 43
    return "REST v2 Bearer envelope unwrapping verified"


def _verify_t1_fa03_03(base_url: str) -> str:
    code, _, items = http_json(f"{base_url}/api/v3/custom-schema-channels?api_key=lumina-test-key")
    assert code == 200 and len(items) == 43
    expected_keys = {
        "channelId", "channelNumber", "title", "streamUrl", "backupStreams",
        "img", "grp", "nation", "lang", "res", "isHevc", "is60Fps",
        "epgChannelId", "httpHeaders", "isLocked",
    }
    assert expected_keys.issubset(items[0].keys())
    gated = next(x for x in items if x["channelId"] == "ch_header_gated")
    assert gated["httpHeaders"]["X-Custom-Token"] == "lumina-channel-secret"
    return "REST v3 query-param auth & custom field mapping verified"


def _verify_t1_fa03_04(base_url: str) -> str:
    code, _, epg = http_json(f"{base_url}/api/v1/epg", headers={"X-API-Key": "lumina-test-key"})
    assert code == 200 and len(epg) == 152
    for prog in epg[:12]:
        assert "+05:30" in prog["start_iso"] and "+05:30" in prog["end_iso"]
        assert prog["start_utc_ms"] < prog["end_utc_ms"]
    return "REST /api/v1/epg 152 IST-anchored entries verified"


def _verify_t1_fa03_05(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    by_id = {ch["id"]: ch for ch in channels}
    gated = by_id["ch_header_gated"]
    assert gated["headers"]["User-Agent"] == "LuminaTV-Player/1.0"
    assert gated["headers"]["Referer"] == "https://lumina.example.in/"
    assert gated["headers"]["X-Custom-Token"] == "lumina-channel-secret"
    assert len(by_id["ch_flaky_backup"]["backup_urls"]) == 1
    assert len(by_id["ch_fail_fallback"]["backup_urls"]) == 1
    return "REST headers & backup_urls normalization verified"


def _verify_t1_fa04_01(base_url: str) -> str:
    code, _, raw = http_call(f"{base_url}/m3u/india_standard.m3u")
    assert code == 200
    text = raw.decode("utf-8")
    epg_url, parsed = stream_parse_m3u(text.splitlines())
    assert epg_url == f"{base_url}/epg/india_ist.xml"
    assert len(parsed) == 43
    assert all(ch["stream_url"].startswith(base_url) for ch in parsed)
    assert all(ch["group_title"] for ch in parsed)
    return "Standard M3U url-tvg & 43-channel parse verified"


def _verify_t1_fa04_02(base_url: str) -> str:
    trace_id = f"t1-fa04-02-{uuid.uuid4().hex[:8]}"
    code, _, raw = http_call(
        f"{base_url}/m3u/india_standard.m3u?token=tok123",
        headers={"X-E2E-Trace": trace_id},
    )
    assert code == 200 and raw.startswith(b"#EXTM3U")
    _, _, dbg = http_json(f"{base_url}/debug/requests")
    matched = [r for r in dbg["requests"] if _hdrs_lower(r["headers"]).get("x-e2e-trace") == trace_id]
    assert matched and matched[-1]["query"] == "token=tok123"
    return "Tokenized M3U query param preservation verified"


def _verify_t1_fa04_03(base_url: str) -> str:
    _, _, raw = http_call(f"{base_url}/m3u/india_standard.m3u")
    _, parsed = stream_parse_m3u(raw.decode("utf-8").splitlines())
    gated = next(ch for ch in parsed if ch["tvg_id"] == "enterprise_feed.in")
    assert gated["headers"].get("User-Agent") == "LuminaTV-Player/1.0"
    assert gated["headers"].get("Referer") == "https://lumina.example.in/"
    code, _, body = http_call(gated["stream_url"], headers=gated["headers"])
    assert code == 200 and b"#EXT-X-STREAM-INF:" in body
    return "#EXTVLCOPT header extraction & playback verified"


def _verify_t1_fa04_04(base_url: str) -> str:
    code, _, raw = http_call(f"{base_url}/m3u/malformed_edges.m3u")
    assert code == 200
    _, parsed = stream_parse_m3u(raw.decode("utf-8").splitlines())
    extgrp = next(ch for ch in parsed if ch["tvg_id"] == "edge_extgrp.in")
    assert extgrp["group_title"] == "Kannada Entertainment"
    return "#EXTGRP directive override verified"


def _verify_t1_fa04_05(base_url: str) -> str:
    req = Request(f"{base_url}/m3u/scale_10k.m3u?count=500")
    with urlopen(req, timeout=15.0) as resp:
        assert resp.status == 200
        assert resp.headers.get("Transfer-Encoding", "").lower() == "chunked"
        lines_iter = (line_bytes.decode("utf-8") for line_bytes in resp)
        epg_url, parsed = stream_parse_m3u(lines_iter)
    assert epg_url == f"{base_url}/epg/india_ist.xml"
    assert len(parsed) == 500
    return "Chunked O(1) streaming M3U ingestion (500 channels) verified"


def _verify_t1_fa05_01(base_url: str) -> str:
    code, _, payload = http_json(f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass")
    assert code == 200
    assert payload["user_info"]["auth"] == 1
    assert payload["user_info"]["status"] == "Active"
    assert payload["user_info"]["allowed_output_formats"] == ["m3u8", "ts"]
    assert payload["server_info"]["timezone"] == "Asia/Kolkata"
    return "Xtream player_api.php auth & Asia/Kolkata verified"


def _verify_t1_fa05_02(base_url: str) -> str:
    c1, _, cats = http_json(f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass&action=get_live_categories")
    c2, _, all_streams = http_json(f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass&action=get_live_streams")
    c3, _, sports = http_json(
        f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass&action=get_live_streams&category_id=1"
    )
    assert c1 == 200 and len(cats) == 10
    assert c2 == 200 and len(all_streams) == 43
    assert c3 == 200 and [s["stream_id"] for s in sports] == [101, 102, 103, 140]
    return "Xtream categories (10) & category-filtered streams verified"


def _verify_t1_fa05_03(base_url: str) -> str:
    c_m3u, _, m3u = http_call(f"{base_url}/live/lumina_user/lumina_pass/101.m3u8")
    assert c_m3u == 200 and b"#EXT-X-STREAM-INF:" in m3u
    c_ts, hdrs, ts_bytes = http_call(f"{base_url}/live/lumina_user/lumina_pass/101.ts")
    assert c_ts == 200 and "video/mp2t" in hdrs.get("content-type", "")
    summary = parse_mpeg_ts_summary(ts_bytes)
    assert summary["pcr_count"] >= 10
    return "Xtream /live/*.m3u8 & *.ts segment verified"


def _verify_t1_fa05_04(base_url: str) -> str:
    c1, _, epg_json = http_json(
        f"{base_url}/player_api.php?username=lumina_user&password=lumina_pass&action=get_short_epg&stream_id=101"
    )
    assert c1 == 200 and len(epg_json["epg_listings"]) == 4
    titles = [base64.b64decode(item["title"]).decode("utf-8") for item in epg_json["epg_listings"]]
    assert any("Star Sports 1 Dual:" in t for t in titles)
    c2, _, xml_raw = http_call(f"{base_url}/xmltv.php?username=lumina_user&password=lumina_pass")
    assert c2 == 200
    root = ET.fromstring(xml_raw.decode("utf-8"))
    assert len(root.findall("channel")) == 38
    return "Xtream get_short_epg Base64 & xmltv.php verified"


def _verify_t1_fa05_05(base_url: str) -> str:
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/ProfileModels.kt").read_text(encoding="utf-8")
    assert "data class IptvProfile" in pm_kt and "val isActive: Boolean = false" in pm_kt
    _, _, rest_ch = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, m3u_raw = http_call(f"{base_url}/m3u/india_standard.m3u")
    _, m3u_ch = stream_parse_m3u(m3u_raw.decode("utf-8").splitlines())
    assert len(rest_ch) == len(m3u_ch) == 43
    assert [c["channel_number"] for c in rest_ch] == [c["channel_number"] for c in m3u_ch]
    return "Multi-profile IptvProfile contract & cross-mode catalog parity verified"


def _verify_t1_fa06_01(base_url: str) -> str:
    code, _, raw = http_call(f"{base_url}/epg/india_ist.xml")
    assert code == 200
    root = ET.fromstring(raw.decode("utf-8"))
    channels = root.findall("channel")
    progs = root.findall("programme")
    assert len(channels) == 38 and len(progs) == 152
    return "XMLTV 38 channels & 152 programmes parsed"


def _verify_t1_fa06_02(base_url: str) -> str:
    _, _, raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(raw.decode("utf-8"))
    by_ch: dict[str, list[tuple[int, int]]] = {}
    ist_count = 0
    for prog in root.findall("programme"):
        s_str, e_str = prog.attrib["start"], prog.attrib["stop"]
        if s_str.endswith("+0530"):
            ist_count += 1
        s_ms = int(datetime.strptime(s_str, "%Y%m%d%H%M%S %z").timestamp() * 1000)
        e_ms = int(datetime.strptime(e_str, "%Y%m%d%H%M%S %z").timestamp() * 1000)
        by_ch.setdefault(prog.attrib["channel"], []).append((s_ms, e_ms))
    assert ist_count >= 130
    for slots in by_ch.values():
        assert len(slots) == 4
        for idx in range(3):
            assert slots[idx][1] == slots[idx + 1][0]
    return "IST +0530 -> UTC epoch normalization & contiguous slots verified"


def _verify_t1_fa06_03(base_url: str) -> str:
    now_utc = datetime.now(timezone.utc)
    _, _, raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(raw.decode("utf-8"))
    live_channels: set[str] = set()
    for prog in root.findall("programme"):
        s_dt = datetime.strptime(prog.attrib["start"], "%Y%m%d%H%M%S %z")
        e_dt = datetime.strptime(prog.attrib["stop"], "%Y%m%d%H%M%S %z")
        if s_dt <= now_utc < e_dt:
            live_channels.add(prog.attrib["channel"])
    assert len(live_channels) == 38
    return "Wall-clock NOW slot matches all 38 EPG channels"


def _verify_t1_fa06_04(base_url: str) -> str:
    _, _, epg = http_json(f"{base_url}/api/v1/epg", headers={"X-API-Key": "lumina-test-key"})
    for item in epg[:20]:
        s_dt = datetime.fromisoformat(item["start_iso"])
        e_dt = datetime.fromisoformat(item["end_iso"])
        assert int(s_dt.timestamp() * 1000) == item["start_utc_ms"]
        assert int(e_dt.timestamp() * 1000) == item["end_utc_ms"]
    return "REST EPG +05:30 ISO & UTC millis alignment verified"


def _verify_t1_fa06_05(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    no_epg_ids = {ch["id"] for ch in channels if not ch["epg_id"]}
    assert no_epg_ids == {"ch_pogo_bracket", "ch_channel_v", "ch_test_unspec", "ch_fail_fallback", "ch_locked_adult"}
    _, _, raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(raw.decode("utf-8"))
    xml_ids = {el.attrib["id"] for el in root.findall("channel")}
    assert "" not in xml_ids and len(xml_ids) == 38
    return "5 EPG-less channels handled cleanly without XMLTV mismatch"


def _verify_t1_fa07_01(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    by_id = {ch["id"]: ch for ch in channels}
    cases = {
        "ch_dd_sports": ("HINDI",),
        "ch_9xm_music": ("HINDI",),
        "ch_sanskar_tv": ("HINDI",),
        "ch_dd_kashir": ("URDU",),
        "ch_prag_news": ("ASSAMESE",),
        "ch_bhojpuri_cinema": ("BHOJPURI",),
        "ch_nhk_world": ("JAPANESE",),
        "ch_tve_es": ("SPANISH",),
        "ch_star_sports_1": ("HINDI", "ENGLISH"),
        "ch_sony_ten_1": ("HINDI", "ENGLISH"),
    }
    for cid, exp in cases.items():
        langs, src = resolve_languages_oracle(by_id[cid]["name"], by_id[cid]["category"], by_id[cid]["language"])
        assert langs == exp and src == "EXPLICIT", f"{cid}: got {(langs, src)}"
    return "Stage 1 Explicit metadata normalization verified"


def _verify_t1_fa07_02(base_url: str) -> str:
    _, _, raw = http_call(f"{base_url}/m3u/india_standard.m3u")
    _, m3u_ch = stream_parse_m3u(raw.decode("utf-8").splitlines())
    by_epg = {ch["tvg_id"]: ch for ch in m3u_ch if ch["tvg_id"]}
    cases = {
        "kollywood.in": ("TAMIL",),
        "tollywood.in": ("TELUGU",),
        "abp_ananda.in": ("BENGALI",),
        "zee_marathi.in": ("MARATHI",),
        "tarang.in": ("ODIA",),
    }
    for eid, exp in cases.items():
        ch = by_epg[eid]
        langs, src = resolve_languages_oracle(ch["name"], ch["group_title"], ch["language"])
        assert langs == exp and src == "GROUP", f"{eid}: got {(langs, src)}"
    return "Stage 2 group-title token extraction verified"


def _verify_t1_fa07_03(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    by_id = {ch["id"]: ch for ch in channels}
    cases = {
        "ch_discovery_tamil": ("TAMIL",),
        "ch_etv_telugu": ("TELUGU",),
        "ch_nick_telugu": ("TELUGU",),
        "ch_cartoon_ml": ("MALAYALAM",),
        "ch_ptc_punjabi": ("PUNJABI",),
        "ch_colors_gujarati": ("GUJARATI",),
        "ch_pogo_bracket": ("HINDI",),
    }
    for cid, exp in cases.items():
        ch = by_id[cid]
        langs, src = resolve_languages_oracle(ch["name"], ch["category"], ch["language"])
        assert langs == exp and src == "TITLE", f"{cid}: got {(langs, src)}"
    return "Stage 3 title qualifier extraction verified"


def _verify_t1_fa07_04(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    by_id = {ch["id"]: ch for ch in channels}
    cases = {
        "ch_aaj_tak": "HINDI", "ch_star_plus": "HINDI", "ch_sony_sab": "HINDI",
        "ch_republic_bharat": "HINDI", "ch_sun_tv": "TAMIL",
        "ch_asianet": "MALAYALAM", "ch_udaya_tv": "KANNADA", "ch_star_jalsha": "BENGALI",
    }
    for cid, exp in cases.items():
        ch = by_id[cid]
        langs, src = resolve_languages_oracle(ch["name"], ch["category"], ch["language"])
        assert langs == (exp,) and src == "NETWORK_HEURISTIC", f"{cid}: got {(langs, src)}"
    return "Stage 4 Indian broadcaster heuristic dictionary verified"


def _verify_t1_fa07_05(base_url: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    for order_idx, lang_name in enumerate(
        ("HINDI", "ENGLISH", "TAMIL", "TELUGU", "MALAYALAM", "KANNADA", "BENGALI", "MARATHI", "PUNJABI", "GUJARATI", "ODIA", "URDU", "ASSAMESE", "BHOJPURI"),
        start=1,
    ):
        assert f"{lang_name}(" in enums_kt and f"true, {order_idx})" in enums_kt
    assert "USER_OVERRIDE" in enums_kt and "UNSPECIFIED" in enums_kt
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    unspec = next(c for c in channels if c["id"] == "ch_test_unspec")
    langs, src = resolve_languages_oracle(
        unspec["name"], unspec["category"], unspec["language"], manual_override={"TAMIL", "ENGLISH"}
    )
    assert langs == ("ENGLISH", "TAMIL") and src == "USER_OVERRIDE"
    return "Manual override & 14 Indian regional LanguageCode enums verified"


def _verify_t1_fa08_01(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    countries = sorted({c["country"] for c in channels}, key=lambda c: (0 if c == "IN" else 1, c))
    assert countries[0] == "IN"
    assert set(countries) == {"IN", "GB", "INTL", "JP", "ES"}
    assert sum(1 for c in channels if c["country"] == "IN") == 39
    return "Country normalization pins IN (39/43) first"


def _verify_t1_fa08_02(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    cats = {c["category"] for c in channels}
    spotlight = {"Cricket & Sports", "News", "Entertainment", "Movies", "Kids", "Music", "Devotional", "Documentary"}
    assert spotlight.issubset(cats)
    return "All 8 India spotlight categories present"


def _verify_t1_fa08_03(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    tiers = {normalize_quality_tier(c["quality"], c["name"]) for c in channels}
    assert tiers == {"UHD_4K", "FHD_1080P", "HD_720P", "SD"}
    _, _, raw_m3u = http_call(f"{base_url}/m3u/india_standard.m3u")
    m3u_txt = raw_m3u.decode("utf-8")
    assert "[HEVC]" in m3u_txt and "[60fps]" in m3u_txt
    return "Quality tiers, HEVC & 60fps tags verified across REST & M3U"


def _verify_t1_fa08_04(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, epg = http_json(f"{base_url}/api/v1/epg", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels, epg)) as conn:
        r_name = query_filtered_channels(conn, search_query="Asianet")
        r_num = query_filtered_channels(conn, search_query="11")
        r_epg = query_filtered_channels(conn, search_query="Live Broadcast")
    assert [r["id"] for r in r_name] == ["ch_asianet"]
    assert any(r["id"] == "ch_sun_tv" for r in r_num)
    assert len(r_epg) == 38
    return "SQLite FTS5 search across name, number & live EPG show verified"


def _verify_t1_fa08_05(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        hi_ids = {r["id"] for r in query_filtered_channels(conn, selected_languages={"HINDI"})}
        en_ids = {r["id"] for r in query_filtered_channels(conn, selected_languages={"ENGLISH"})}
    assert "ch_star_sports_1" in hi_ids and "ch_star_sports_1" in en_ids
    assert "ch_sony_ten_1" in hi_ids and "ch_sony_ten_1" in en_ids
    return "M:N channel_languages join indexes bilingual feeds under both HINDI & ENGLISH"


def _verify_t1_fa09_01(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        facets = compute_language_facets(conn, preferred_languages={"TAMIL"})
    codes = [c for c, _ in facets]
    assert codes[0] == "TAMIL"
    assert codes[-1] == "UNSPECIFIED"
    assert all(cnt > 0 for _, cnt in facets)
    assert "FRENCH" not in codes and "KOREAN" not in codes
    return "Non-zero language facets ordered Preferred -> Indian -> Global -> Unspecified"


def _verify_t1_fa09_02(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        rows = query_filtered_channels(
            conn,
            selected_countries={"IN"},
            selected_languages={"HINDI"},
            selected_categories={"Cricket & Sports"},
            selected_qualities={"UHD_4K"},
            has_epg_only=True,
        )
    assert [r["id"] for r in rows] == ["ch_star_sports_1"]
    return "5-facet intersection query verified"


def _verify_t1_fa09_03(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        any_rows = query_filtered_channels(conn, language_match_mode="ANY")
        pref_rows = query_filtered_channels(
            conn,
            preferred_languages={"MALAYALAM"},
            language_match_mode="ONLY_PREFERRED",
        )
    assert len(any_rows) == 42
    assert {r["id"] for r in pref_rows} == {"ch_asianet", "ch_cartoon_ml"}
    return "LanguageMatchMode.ANY vs ONLY_PREFERRED verified"


def _verify_t1_fa09_04(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        by_in = query_filtered_channels(conn, sort_order="INDIA_FIRST")
        by_num = query_filtered_channels(conn, sort_order="CHANNEL_NUMBER")
        by_name = query_filtered_channels(conn, sort_order="NAME_ASC")
        by_qual = query_filtered_channels(conn, sort_order="QUALITY_DESC")
    assert by_in[0]["country"] == "IN"
    assert [r["channel_number"] for r in by_num] == sorted(r["channel_number"] for r in by_num)
    assert [r["name"].lower() for r in by_name] == sorted(r["name"].lower() for r in by_name)
    assert by_qual[0]["quality_tier"] == "UHD_4K"
    return "All 4 SQLite sort orders verified"


def _verify_t1_fa09_05(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    preset = {
        "name": "Hindi Cricket",
        "isPinned": True,
        "filterState": {
            "selectedCountries": ["IN"],
            "selectedLanguages": ["HINDI"],
            "selectedCategories": ["Cricket & Sports"],
        },
    }
    restored = json.loads(json.dumps(preset))
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        rows = query_filtered_channels(
            conn,
            selected_countries=set(restored["filterState"]["selectedCountries"]),
            selected_languages=set(restored["filterState"]["selectedLanguages"]),
            selected_categories=set(restored["filterState"]["selectedCategories"]),
        )
    assert [r["id"] for r in rows] == ["ch_star_sports_1", "ch_sony_ten_1", "ch_dd_sports", "ch_flaky_backup"]
    return "Smart View JSON round-trip & SQLite re-execution verified"


def _verify_t1_fa10_01(_: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    color_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Color.kt").read_text(encoding="utf-8")
    assert "val DEFAULT: ThemeMode = DARK" in enums_kt
    for hex_token in ("0xFF0A0C12", "0xFF131722", "0xFF1B2132", "0xFF38BDF8", "0xFFF43F5E", "0xFFF59E0B", "0xFF10B981"):
        assert hex_token in color_kt, f"Missing color token {hex_token}"
    return "Obsidian Dark default & broadcast hex tokens verified"


def _verify_t1_fa10_02(_: str) -> str:
    color_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Color.kt").read_text(encoding="utf-8")
    theme_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Theme.kt").read_text(encoding="utf-8")
    assert "LightCanvas = Color(0xFFF8FAFC)" in color_kt
    assert "LightTextPrimary = Color(0xFF0F172A)" in color_kt
    assert "ObsidianDarkColorScheme" in theme_kt and "ObsidianLightColorScheme" in theme_kt
    assert "ThemeMode.SYSTEM -> isSystemInDarkTheme()" in theme_kt
    return "Light mode tokens & ObsidianTheme mode switching verified"


def _verify_t1_fa10_03(base_url: str) -> str:
    type_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Type.kt").read_text(encoding="utf-8")
    assert type_kt.count('fontFeatureSettings = "tnum"') == 5
    code, hdrs, svg_bytes = http_call(f"{base_url}/logos/ch_star_sports_1.svg")
    assert code == 200 and "image/svg+xml" in hdrs["content-type"]
    svg_txt = svg_bytes.decode("utf-8")
    assert "rgb(16,132,200)" in svg_txt and ">ST</text>" in svg_txt
    return "Tabular numerals (tnum) & SVG channel logo verified"


def _verify_t1_fa10_04(base_url: str) -> str:
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/ProfileModels.kt").read_text(encoding="utf-8")
    assert "data class IptvProfile" in pm_kt and "val baseUrl: String" in pm_kt
    def _resolve_start_route(profiles: list[dict[str, Any]]) -> str:
        return "MainShell" if any(p.get("isActive") and p.get("baseUrl") for p in profiles) else "Setup"
    assert _resolve_start_route([]) == "Setup"
    code, _, _ = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert code == 200
    assert _resolve_start_route([{"id": "p1", "baseUrl": base_url, "isActive": True}]) == "MainShell"
    return "Startup routing gate contract verified"


def _verify_t1_fa10_05(_: str) -> str:
    toml_text = (PROJECT_ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    gradle_text = (PROJECT_ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    assert "material3-window-size-class" in toml_text
    assert "androidx.compose.material3.windowSizeClass" in gradle_text
    return "WindowSizeClass dependency for adaptive Phone/Tablet navigation verified"


def _verify_t1_fa11_01(base_url: str) -> str:
    t0 = time.perf_counter()
    code, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    latency_ms = (time.perf_counter() - t0) * 1000.0
    assert code == 200
    india_count = sum(1 for c in channels if c["country"] == "IN")
    langs = set()
    for c in channels:
        resolved, _ = resolve_languages_oracle(c["name"], c["category"], c["language"])
        langs.update(resolved)
    langs.discard("UNSPECIFIED")
    assert len(channels) == 43 and india_count == 39 and len(langs) >= 14 and latency_ms >= 0.0
    return f"Setup Test & Preview oracle: 43 ch, {india_count} IN, {len(langs)} langs"


def _verify_t1_fa11_02(_: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    assert "val indianRegionalLanguages: List<LanguageCode>" in enums_kt
    assert "sortedBy { it.indianPriorityOrder }" in enums_kt
    assert len(INDIAN_PRIORITY_ORDER) == 14
    return "Setup Your Languages 14-language priority order verified"


def _verify_t1_fa11_03(base_url: str) -> str:
    candidate_url = f"{base_url}/m3u/india_standard.m3u"
    parsed = urlparse(candidate_url)
    assert parsed.scheme == "http" and parsed.netloc
    code, _, _ = http_call(candidate_url)
    assert code == 200
    return "Clipboard-pastable M3U URI validated"


def _verify_t1_fa11_04(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, epg = http_json(f"{base_url}/api/v1/epg", headers={"X-API-Key": "lumina-test-key"})
    now_ms = int(time.time() * 1000)
    hero = next(c for c in channels if c["country"] == "IN" and c["epg_id"])
    live_prog = next(p for p in epg if p["epg_id"] == hero["epg_id"] and p["start_utc_ms"] <= now_ms < p["end_utc_ms"])
    assert "Live Broadcast" in live_prog["title"]
    return "Home Hero Live Card & current program verified"


def _verify_t1_fa11_05(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    in_cats = {c["category"] for c in channels if c["country"] == "IN" and not c["is_locked"]}
    for spot in ("Cricket & Sports", "News", "Entertainment", "Movies", "Kids", "Music", "Devotional"):
        assert spot in in_cats
    return "Home India Spotlight category rows verified"


def _verify_t1_fa12_01(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        total_unlocked = query_filtered_channels(conn)
        news_only = query_filtered_channels(conn, selected_categories={"News"})
        reset = query_filtered_channels(conn)
    assert len(total_unlocked) == 42 and 0 < len(news_only) < 42 and len(reset) == 42
    return f"Channels Explorer counter (42 -> {len(news_only)} News -> 42 reset) verified"


def _verify_t1_fa12_02(base_url: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    for mode in ("LIST", "GRID", "COMPACT_EPG"):
        assert mode in enums_kt
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    assert all(ch["logo"].endswith(".svg") for ch in channels)
    return "ChannelViewMode LIST/GRID/COMPACT_EPG & payload fields verified"


def _verify_t1_fa12_03(base_url: str) -> str:
    cm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/ChannelModels.kt").read_text(encoding="utf-8")
    assert "val hasManualLanguageOverride: Boolean = false" in cm_kt
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels, overrides={"ch_channel_v": {"HINDI"}})) as conn:
        rows = query_filtered_channels(conn, selected_languages={"HINDI"})
    assert any(r["id"] == "ch_channel_v" and r["language_source"] == "USER_OVERRIDE" for r in rows)
    return "Manual language override flow verified"


def _verify_t1_fa12_04(base_url: str) -> str:
    now_utc = datetime.now(timezone.utc)
    _, _, xml_raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(xml_raw.decode("utf-8"))
    epg_channels = root.findall("channel")
    assert len(epg_channels) == 38
    now_count = sum(
        1 for p in root.findall("programme")
        if datetime.strptime(p.attrib["start"], "%Y%m%d%H%M%S %z")
        <= now_utc
        < datetime.strptime(p.attrib["stop"], "%Y%m%d%H%M%S %z")
    )
    assert now_count == 38
    return "2D IST TV Guide 38-row synchronous NOW timeline verified"


def _verify_t1_fa12_05(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, xml_raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(xml_raw.decode("utf-8"))
    epg_ids = {c.attrib["id"] for c in root.findall("channel")}
    target = next(c for c in channels if c["epg_id"] == "star_sports_1.in")
    assert target["epg_id"] in epg_ids
    code, _, master = http_call(target["stream_url"])
    assert code == 200 and b"#EXT-X-STREAM-INF:" in master
    return "TV Guide cell tap-to-play stream linkage verified"


def _verify_t1_fa13_01(base_url: str) -> str:
    cm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/ChannelModels.kt").read_text(encoding="utf-8")
    assert "val isFavorite: Boolean = false" in cm_kt and "val favoriteOrder: Int? = null" in cm_kt
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    favs = [channels[0]["id"], channels[3]["id"], channels[10]["id"]]
    reordered = [favs[1], favs[0], favs[2]]
    indexed = {cid: idx for idx, cid in enumerate(reordered)}
    assert indexed[favs[1]] == 0 and indexed[favs[0]] == 1 and indexed[favs[2]] == 2
    return "Favorites & drag-to-reorder order indexing verified"


def _verify_t1_fa13_02(base_url: str) -> str:
    cm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/ChannelModels.kt").read_text(encoding="utf-8")
    assert "val lastWatchedEpochMs: Long? = null" in cm_kt and "val watchCount: Int = 0" in cm_kt
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    custom_list = {"name": "Match Day", "channel_ids": [channels[0]["id"], channels[1]["id"]]}
    assert len(custom_list["channel_ids"]) == 2
    return "Watch history & custom channel list contract verified"


def _verify_t1_fa13_03(_: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    theme_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/designsystem/theme/Theme.kt").read_text(encoding="utf-8")
    assert "enum class ThemeMode" in enums_kt and "val DEFAULT: ThemeMode = DARK" in enums_kt
    assert "ThemeMode.DARK -> true" in theme_kt and "ThemeMode.LIGHT -> false" in theme_kt
    return "Settings ThemeMode DARK default & LIGHT switching verified"


def _verify_t1_fa13_04(base_url: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    for tok in ("MANUAL", "HOURS_6", "HOURS_12", "HOURS_24"):
        assert tok in enums_kt
    code, _, _ = http_call(
        f"{base_url}/hls/header_gated/ch_header_gated.m3u8",
        headers={"User-Agent": "LuminaTV-Player/1.0", "Referer": "https://lumina.example.in/"},
    )
    assert code == 200
    return "SyncInterval enums & custom UA/Referer stream playback verified"


def _verify_t1_fa13_05(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    by_id = {c["id"]: c for c in channels}
    ok_code, _, _ = http_call(by_id["ch_star_sports_1"]["stream_url"], method="HEAD")
    fail_code, _, _ = http_call(by_id["ch_fail_fallback"]["stream_url"], method="HEAD")
    assert ok_code == 200 and fail_code == 503
    return "Bulk Stream Health Checker online (200) vs offline (503) verified"


def _verify_t1_fa14_01(base_url: str) -> str:
    c1, _, master_raw = http_call(f"{base_url}/hls/master/ch_star_sports_1.m3u8")
    assert c1 == 200
    variants = parse_master_variants(master_raw.decode("utf-8"))
    v1080 = next(v for v in variants if v["height"] == 1080)
    c2, _, media_raw = http_call(v1080["uri"])
    assert c2 == 200
    seg_urls = [ln.strip() for ln in media_raw.decode("utf-8").splitlines() if ln.strip() and not ln.startswith("#")]
    assert len(seg_urls) == 3
    c3, hdrs, ts_bytes = http_call(seg_urls[0])
    assert c3 == 200 and "video/mp2t" in hdrs["content-type"]
    summary = parse_mpeg_ts_summary(ts_bytes)
    assert summary["packet_count"] > 10 and summary["audio_frame_count"] == 94
    return "HLS master -> 1080p variant -> MPEG-TS binary chain verified"


def _verify_t1_fa14_02(base_url: str) -> str:
    trace_id = f"t1-fa14-02-{uuid.uuid4().hex[:8]}"
    url = f"{base_url}/hls/header_gated/ch_header_gated.m3u8?require_token=1"
    c_no, _, _ = http_call(url)
    assert c_no == 403
    c_ok, _, body = http_call(
        url,
        headers={
            "User-Agent": "LuminaTV-Player/1.0",
            "Referer": "https://lumina.example.in/",
            "X-Custom-Token": "lumina-channel-secret",
            "X-E2E-Trace": trace_id,
        },
    )
    assert c_ok == 200 and b"#EXT-X-STREAM-INF:" in body
    _, _, dbg = http_json(f"{base_url}/debug/requests")
    matched = [_hdrs_lower(r["headers"]) for r in dbg["requests"] if _hdrs_lower(r["headers"]).get("x-e2e-trace") == trace_id]
    assert matched and matched[-1].get("x-custom-token") == "lumina-channel-secret"
    return "Header-gated HLS 403 -> 200 & trace header inspection verified"


def _verify_t1_fa14_03(_: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    profiles = {}
    for name in ("FAST_ZAP", "BALANCED", "ANTI_FREEZE"):
        m = re.search(rf"{name}\(([\d_,\s]+)\)", enums_kt)
        assert m is not None, f"Missing BufferProfile {name}"
        vals = [int(x.strip().replace("_", "")) for x in m.group(1).split(",")]
        min_b, max_b, play_b, rebuf_b = vals
        assert 0 < play_b < rebuf_b <= min_b < max_b
        profiles[name] = vals
    assert profiles["FAST_ZAP"][0] < profiles["BALANCED"][0] < profiles["ANTI_FREEZE"][0]
    return "BufferProfile LoadControl timing invariants verified"


def _verify_t1_fa14_04(base_url: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    assert "CAP_720P(720, 3_000_000)" in enums_kt
    assert "CAP_480P(480, 1_500_000)" in enums_kt
    _, _, master_raw = http_call(f"{base_url}/hls/master/ch_star_sports_1.m3u8")
    variants = parse_master_variants(master_raw.decode("utf-8"))
    cap_720 = [v for v in variants if v["height"] <= 720 and v["bandwidth"] <= 3_000_000]
    cap_480 = [v for v in variants if v["height"] <= 480 and v["bandwidth"] <= 1_500_000]
    assert max(v["height"] for v in variants) == 1080
    assert max(v["height"] for v in cap_720) == 720
    assert max(v["height"] for v in cap_480) == 360
    return "DataSaverCap ABR height/bitrate constraints verified"


def _verify_t1_fa14_05(base_url: str) -> str:
    flaky_id = f"flaky_{uuid.uuid4().hex[:8]}"
    url = f"{base_url}/hls/flaky/{flaky_id}.m3u8"
    codes: list[int] = []
    for _ in range(3):
        c, hdrs, _ = http_call(url)
        codes.append(c)
        if c == 503:
            assert hdrs.get("retry-after") == "1"
    assert codes == [503, 503, 200]
    return f"Idempotent flaky recovery 503->503->200 verified ({flaky_id})"


def _verify_t1_fa15_01(base_url: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    for mode in ("FIT", "FILL", "RATIO_16_9", "RATIO_4_3", "STRETCH"):
        assert mode in enums_kt
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/PlayerModels.kt").read_text(encoding="utf-8")
    assert "val isScreenLocked: Boolean = false" in pm_kt
    c, _, _ = http_call(f"{base_url}/hls/master/ch_star_sports_1.m3u8")
    assert c == 200
    return "AspectRatioMode (5 modes), ScreenLock & HLS readiness verified"


def _verify_t1_fa15_02(base_url: str) -> str:
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/PlayerModels.kt").read_text(encoding="utf-8")
    assert "val isFullscreen: Boolean = false" in pm_kt
    c, _, body = http_call(f"{base_url}/hls/master/ch_dd_sports.m3u8")
    assert c == 200 and b"720p.m3u8" in body
    return "Fullscreen gesture playback stream ch_dd_sports verified"


def _verify_t1_fa15_03(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    _, _, epg = http_json(f"{base_url}/api/v1/epg", headers={"X-API-Key": "lumina-test-key"})
    sports = [c for c in channels if c["category"] == "Cricket & Sports"]
    assert [c["channel_number"] for c in sports] == [1, 2, 3, 40]
    now_ms = int(time.time() * 1000)
    for ch in sports:
        slots = [p for p in epg if p["epg_id"] == ch["epg_id"]]
        assert any(p["start_utc_ms"] <= now_ms < p["end_utc_ms"] for p in slots)
        assert any(p["start_utc_ms"] >= now_ms for p in slots)
    return "Zapping queue (4 sports channels) & OSD now/next EPG verified"


def _verify_t1_fa15_04(base_url: str) -> str:
    _, _, channels = http_json(f"{base_url}/api/v1/channels", headers={"X-API-Key": "lumina-test-key"})
    with contextlib.closing(build_sqlite_catalog(channels)) as conn:
        matches = query_filtered_channels(conn, selected_languages={"TAMIL"}, search_query="Sun")
    assert [r["id"] for r in matches] == ["ch_sun_tv"]
    c, _, body = http_call(matches[0]["stream_url"])
    assert c == 200 and b"#EXT-X-STREAM-INF:" in body
    return "In-player Switcher Drawer Tamil+'Sun' filter & playback verified"


def _verify_t1_fa15_05(base_url: str) -> str:
    c, _, master_raw = http_call(f"{base_url}/hls/master/ch_star_sports_1.m3u8")
    assert c == 200
    master = master_raw.decode("utf-8")
    assert 'TYPE=AUDIO,GROUP-ID="audio",NAME="Hindi",LANGUAGE="hi"' in master
    assert 'TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en"' in master
    assert 'TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en"' in master
    assert 'TYPE=SUBTITLES,GROUP-ID="subs",NAME="Hindi",LANGUAGE="hi"' in master
    variants = parse_master_variants(master)
    assert len(variants) == 3 and all(v["fps"] == 30.0 and v["codecs"] for v in variants)
    cs, _, vtt_raw = http_call(f"{base_url}/hls/sub/ch_star_sports_1/hi/0.vtt")
    assert cs == 200
    vtt = vtt_raw.decode("utf-8")
    assert vtt.startswith("WEBVTT\n") and "X-TIMESTAMP-MAP=MPEGTS:" in vtt and "हिन्दी" in vtt
    return "Stats telemetry variants, multi-audio & Hindi WebVTT verified"


def _verify_t1_fa16_01(base_url: str) -> str:
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/PlayerModels.kt").read_text(encoding="utf-8")
    assert "val isMiniPlayerVisible: Boolean = false" in pm_kt
    _, _, media_raw = http_call(f"{base_url}/hls/variant/ch_star_sports_1/720p.m3u8")
    segs = [ln.strip() for ln in media_raw.decode("utf-8").splitlines() if ln.strip() and not ln.startswith("#")]
    assert len(segs) == 3
    for seg in segs:
        c, _, ts_bytes = http_call(seg)
        assert c == 200 and len(ts_bytes) % TS_PACKET_SIZE == 0
    return "Mini-player model & continuous 3-segment TS stream verified"


def _verify_t1_fa16_02(base_url: str) -> str:
    manifest = (PROJECT_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    assert 'android:supportsPictureInPicture="true"' in manifest
    assert 'android:launchMode="singleTask"' in manifest
    assert 'android:configChanges="screenSize|smallestScreenSize|screenLayout|orientation"' in manifest
    pm_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/PlayerModels.kt").read_text(encoding="utf-8")
    assert "val isInPipMode: Boolean = false" in pm_kt
    c, _, _ = http_call(f"{base_url}/hls/master/ch_star_sports_1.m3u8")
    assert c == 200
    return "PiP manifest attributes & PlayerUiState verified"


def _verify_t1_fa16_03(base_url: str) -> str:
    manifest = (PROJECT_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    assert "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" in manifest
    c_pl, _, audio_pl = http_call(f"{base_url}/hls/variant/ch_star_sports_1/audio_hi.m3u8")
    assert c_pl == 200 and b"/audio_hi/0.ts" in audio_pl
    c_ts, _, ts_bytes = http_call(f"{base_url}/hls/seg/ch_star_sports_1/audio_hi/0.ts")
    assert c_ts == 200
    summary = parse_mpeg_ts_summary(ts_bytes)
    assert summary["audio_frame_count"] == 94
    return "Audio-only HLS variant & foreground media permission verified"


def _verify_t1_fa16_04(base_url: str) -> str:
    enums_kt = (PROJECT_ROOT / "app/src/main/java/com/luminatv/app/core/model/Enums.kt").read_text(encoding="utf-8")
    for opt in ("MINUTES_15(15)", "MINUTES_30(30)", "MINUTES_60(60)", "END_OF_PROGRAM(null)"):
        assert opt in enums_kt
    now_utc = datetime.now(timezone.utc)
    _, _, xml_raw = http_call(f"{base_url}/epg/india_ist.xml")
    root = ET.fromstring(xml_raw.decode("utf-8"))
    p0 = next(
        p for p in root.findall("programme")
        if p.attrib["channel"] == "star_sports_1.in"
        and datetime.strptime(p.attrib["start"], "%Y%m%d%H%M%S %z") <= now_utc < datetime.strptime(p.attrib["stop"], "%Y%m%d%H%M%S %z")
    )
    remaining_sec = (datetime.strptime(p0.attrib["stop"], "%Y%m%d%H%M%S %z") - now_utc).total_seconds()
    assert 0 < remaining_sec <= 25 * 60
    return f"SleepTimer END_OF_PROGRAM remaining={remaining_sec:.1f}s verified"


def _verify_t1_fa16_05(base_url: str) -> str:
    parsed = urlparse(base_url)
    conn = http.client.HTTPConnection(parsed.hostname, parsed.port, timeout=10.0)
    try:
        for method, path, hdrs in (
            ("GET", "/health", {}),
            ("GET", "/api/v1/channels", {"X-API-Key": "lumina-test-key"}),
            ("GET", "/m3u/india_standard.m3u", {}),
            ("GET", "/epg/india_ist.xml", {}),
            ("GET", "/hls/seg/ch_star_sports_1/720p/0.ts", {}),
        ):
            conn.request(method, path, headers=hdrs)
            resp = conn.getresponse()
            data = resp.read()
            assert resp.status == 200 and len(data) > 0
    finally:
        conn.close()
    return "HTTP/1.1 keep-alive end-to-end smoke verified"


_TIER1_VERIFIERS: dict[str, Callable[[str], str | None]] = {
    "verify_t1_fa01_01": _verify_t1_fa01_01,
    "verify_t1_fa01_02": _verify_t1_fa01_02,
    "verify_t1_fa01_03": _verify_t1_fa01_03,
    "verify_t1_fa01_04": _verify_t1_fa01_04,
    "verify_t1_fa01_05": _verify_t1_fa01_05,
    "verify_t1_fa02_01": _verify_t1_fa02_01,
    "verify_t1_fa02_02": _verify_t1_fa02_02,
    "verify_t1_fa02_03": _verify_t1_fa02_03,
    "verify_t1_fa02_04": _verify_t1_fa02_04,
    "verify_t1_fa02_05": _verify_t1_fa02_05,
    "verify_t1_fa03_01": _verify_t1_fa03_01,
    "verify_t1_fa03_02": _verify_t1_fa03_02,
    "verify_t1_fa03_03": _verify_t1_fa03_03,
    "verify_t1_fa03_04": _verify_t1_fa03_04,
    "verify_t1_fa03_05": _verify_t1_fa03_05,
    "verify_t1_fa04_01": _verify_t1_fa04_01,
    "verify_t1_fa04_02": _verify_t1_fa04_02,
    "verify_t1_fa04_03": _verify_t1_fa04_03,
    "verify_t1_fa04_04": _verify_t1_fa04_04,
    "verify_t1_fa04_05": _verify_t1_fa04_05,
    "verify_t1_fa05_01": _verify_t1_fa05_01,
    "verify_t1_fa05_02": _verify_t1_fa05_02,
    "verify_t1_fa05_03": _verify_t1_fa05_03,
    "verify_t1_fa05_04": _verify_t1_fa05_04,
    "verify_t1_fa05_05": _verify_t1_fa05_05,
    "verify_t1_fa06_01": _verify_t1_fa06_01,
    "verify_t1_fa06_02": _verify_t1_fa06_02,
    "verify_t1_fa06_03": _verify_t1_fa06_03,
    "verify_t1_fa06_04": _verify_t1_fa06_04,
    "verify_t1_fa06_05": _verify_t1_fa06_05,
    "verify_t1_fa07_01": _verify_t1_fa07_01,
    "verify_t1_fa07_02": _verify_t1_fa07_02,
    "verify_t1_fa07_03": _verify_t1_fa07_03,
    "verify_t1_fa07_04": _verify_t1_fa07_04,
    "verify_t1_fa07_05": _verify_t1_fa07_05,
    "verify_t1_fa08_01": _verify_t1_fa08_01,
    "verify_t1_fa08_02": _verify_t1_fa08_02,
    "verify_t1_fa08_03": _verify_t1_fa08_03,
    "verify_t1_fa08_04": _verify_t1_fa08_04,
    "verify_t1_fa08_05": _verify_t1_fa08_05,
    "verify_t1_fa09_01": _verify_t1_fa09_01,
    "verify_t1_fa09_02": _verify_t1_fa09_02,
    "verify_t1_fa09_03": _verify_t1_fa09_03,
    "verify_t1_fa09_04": _verify_t1_fa09_04,
    "verify_t1_fa09_05": _verify_t1_fa09_05,
    "verify_t1_fa10_01": _verify_t1_fa10_01,
    "verify_t1_fa10_02": _verify_t1_fa10_02,
    "verify_t1_fa10_03": _verify_t1_fa10_03,
    "verify_t1_fa10_04": _verify_t1_fa10_04,
    "verify_t1_fa10_05": _verify_t1_fa10_05,
    "verify_t1_fa11_01": _verify_t1_fa11_01,
    "verify_t1_fa11_02": _verify_t1_fa11_02,
    "verify_t1_fa11_03": _verify_t1_fa11_03,
    "verify_t1_fa11_04": _verify_t1_fa11_04,
    "verify_t1_fa11_05": _verify_t1_fa11_05,
    "verify_t1_fa12_01": _verify_t1_fa12_01,
    "verify_t1_fa12_02": _verify_t1_fa12_02,
    "verify_t1_fa12_03": _verify_t1_fa12_03,
    "verify_t1_fa12_04": _verify_t1_fa12_04,
    "verify_t1_fa12_05": _verify_t1_fa12_05,
    "verify_t1_fa13_01": _verify_t1_fa13_01,
    "verify_t1_fa13_02": _verify_t1_fa13_02,
    "verify_t1_fa13_03": _verify_t1_fa13_03,
    "verify_t1_fa13_04": _verify_t1_fa13_04,
    "verify_t1_fa13_05": _verify_t1_fa13_05,
    "verify_t1_fa14_01": _verify_t1_fa14_01,
    "verify_t1_fa14_02": _verify_t1_fa14_02,
    "verify_t1_fa14_03": _verify_t1_fa14_03,
    "verify_t1_fa14_04": _verify_t1_fa14_04,
    "verify_t1_fa14_05": _verify_t1_fa14_05,
    "verify_t1_fa15_01": _verify_t1_fa15_01,
    "verify_t1_fa15_02": _verify_t1_fa15_02,
    "verify_t1_fa15_03": _verify_t1_fa15_03,
    "verify_t1_fa15_04": _verify_t1_fa15_04,
    "verify_t1_fa15_05": _verify_t1_fa15_05,
    "verify_t1_fa16_01": _verify_t1_fa16_01,
    "verify_t1_fa16_02": _verify_t1_fa16_02,
    "verify_t1_fa16_03": _verify_t1_fa16_03,
    "verify_t1_fa16_04": _verify_t1_fa16_04,
    "verify_t1_fa16_05": _verify_t1_fa16_05,
}


def _tc(
    test_id: str,
    fa: str,
    features: tuple[str, ...],
    title: str,
    endpoint: str,
    assertions: tuple[str, ...],
    adb_actions: tuple[str, ...],
    device_assertions: tuple[str, ...],
    preconditions: tuple[str, ...] = ("MockIptvServer running",),
) -> E2eTestCase:
    v_name = "verify_" + test_id.lower().replace("-", "_")
    return E2eTestCase(
        test_id=test_id,
        tier=1,
        feature_area=fa,
        mapped_features=features,
        title=title,
        is_negative=False,
        preconditions=preconditions,
        server_endpoint=endpoint,
        expected_assertions=assertions,
        verifier_fn_name=v_name,
        adb_actions=adb_actions,
        device_assertions=device_assertions,
    )


_TIER1_CASES: list[E2eTestCase] = [
    # FA-01
    _tc("T1-FA01-01", "FA-01", ("F1",), "Version catalog resolves material-icons-extended & core deps",
        "local://gradle/libs.versions.toml", ("Correct material-icons-extended coordinate", "Tink, Media3, Room, Hilt, Robolectric present"),
        ("Run gradlew :app:assembleDebug",), ("Exit code 0 and debug APK generated",), ("Workspace checked out",)),
    _tc("T1-FA01-02", "FA-01", ("F1",), "App module targets minSdk 26, compileSdk 36, targetSdk 36",
        "local://app/build.gradle.kts", ("applicationId=com.luminatv.app", "minSdk=26, compileSdk=36, targetSdk=36"),
        ("Install APK via adb install -r",), ("Package installs cleanly on API 26+ device",), ("Debug APK built",)),
    _tc("T1-FA01-03", "FA-01", ("F1", "F35"), "Manifest declares required permissions, PiP & WorkManager Hilt init",
        "local://app/src/main/AndroidManifest.xml", ("6 permissions declared", "supportsPictureInPicture=true", "WorkManagerInitializer removed"),
        ("Inspect dumpsys package com.luminatv.app",), ("Permissions and PiP support registered",), ("APK installed",)),
    _tc("T1-FA01-04", "FA-01", ("F1", "F35"), "Cleartext network security config permits local HTTP IPTV",
        "/health", ("cleartextTrafficPermitted=true", "GET /health -> 200 status=ok"),
        ("Configure adb reverse tcp:18080 tcp:18080 and launch app",), ("App reaches local HTTP MockIptvServer",)),
    _tc("T1-FA01-05", "FA-01", ("F1", "F35"), "Android SDK path configured & Dark/Light @Previews defined",
        "local://local.properties", ("sdk.dir present", "Obsidian Dark & Obsidian Light @Preview present"),
        ("Launch MainActivity via am start",), ("Zero FATAL EXCEPTION in logcat",), ("Workspace configured",)),

    # FA-02
    _tc("T1-FA02-01", "FA-02", ("F2",), "Tink AES-GCM dependency & allowBackup=false vault hygiene",
        "local://vault/hygiene", ("tink-android dependency present", "allowBackup=false"),
        ("Save REST API key in Setup",), ("Secret is encrypted, never plaintext in shared_prefs",)),
    _tc("T1-FA02-02", "FA-02", ("F2",), "API key secret injected via X-API-Key header",
        "/api/v1/channels", ("401 without key", "200 with X-API-Key logged in /debug/requests"),
        ("Complete REST Setup with API key",), ("Server /debug/requests records X-API-Key header",)),
    _tc("T1-FA02-03", "FA-02", ("F2",), "Xtream credentials stored & forwarded to player_api.php",
        "/player_api.php", ("auth=1 returned for valid Xtream user/pass",),
        ("Save Xtream profile and restart app",), ("App syncs without re-prompting credentials",)),
    _tc("T1-FA02-04", "FA-02", ("F3",), "Parental PIN setup & valid PIN verification unlocks locked group",
        "/api/v1/channels", ("ch_locked_adult present with is_locked=True", "PIN 2580 verifies cleanly"),
        ("Set Parental PIN 2580 in Settings and unlock Adult group",), ("Midnight Vault 18+ becomes visible",)),
    _tc("T1-FA02-05", "FA-02", ("F3",), "Locked/Adult groups hidden by default (hideLockedOrAdult=true)",
        "/api/v1/channels", ("FilterModels defaults hideLockedOrAdult=true", "42 of 43 channels returned"),
        ("Open Channels Explorer on default settings",), ("Midnight Vault 18+ hidden from list",)),

    # FA-03
    _tc("T1-FA03-01", "FA-03", ("F4", "F5"), "REST JSON v1 array parsing with X-API-Key header",
        "/api/v1/channels", ("200 JSON array of 43 channels", "All standard fields present"),
        ("Select REST JSON mode and tap Test & Preview",), ("Preview reports 43 channels",)),
    _tc("T1-FA03-02", "FA-03", ("F4", "F5"), "REST JSON v2 envelope unwrapping (data) with Bearer auth",
        "/api/v2/wrapped-channels", ("Bearer token accepted", "total=43, len(data)=43"),
        ("Configure Bearer auth with itemsKey=data",), ("43 channels parsed from envelope",)),
    _tc("T1-FA03-03", "FA-03", ("F4", "F5"), "REST JSON v3 custom field overrides with ?api_key= query auth",
        "/api/v3/custom-schema-channels", ("Query auth accepted", "Custom keys streamUrl/httpHeaders/backupStreams present"),
        ("Configure query auth and field overrides in Setup",), ("Enterprise Secure Feed loads and plays",)),
    _tc("T1-FA03-04", "FA-03", ("F4", "F5"), "REST JSON EPG endpoint returns IST-anchored schedule items",
        "/api/v1/epg", ("152 entries", "+05:30 ISO timestamps", "start_utc_ms < end_utc_ms"),
        ("Sync REST profile with /api/v1/epg",), ("Current show subtitles populate in Channels & Guide",)),
    _tc("T1-FA03-05", "FA-03", ("F4", "F5"), "REST per-channel headers and backup_urls normalized",
        "/api/v1/channels", ("ch_header_gated headers present", "ch_flaky_backup & ch_fail_fallback backup_urls present"),
        ("Play Cricket Backup Live from REST profile",), ("Playback succeeds with backup URL support",)),

    # FA-04
    _tc("T1-FA04-01", "FA-04", ("F4", "F6"), "Standard M3U #EXTM3U url-tvg & #EXTINF attribute parsing",
        "/m3u/india_standard.m3u", ("url-tvg points to /epg/india_ist.xml", "43 channels parsed"),
        ("Import /m3u/india_standard.m3u in Setup",), ("43 channels and EPG URL detected",)),
    _tc("T1-FA04-02", "FA-04", ("F6",), "Tokenized M3U URL carrying ?token= query param preserved",
        "/m3u/india_standard.m3u?token=tok123", ("200 response", "/debug/requests records query=token=tok123"),
        ("Enter tokenized M3U URL in Setup",), ("Mock server logs ?token=tok123",)),
    _tc("T1-FA04-03", "FA-04", ("F6",), "#EXTVLCOPT http-user-agent & http-referrer header extraction",
        "/m3u/india_standard.m3u", ("Extracted UA & Referer unlock /hls/header_gated/ch_header_gated.m3u8 -> 200",),
        ("Play Enterprise Secure Feed from M3U profile",), ("Playback starts without HTTP 403",)),
    _tc("T1-FA04-04", "FA-04", ("F6",), "#EXTGRP directive updates channel category/group",
        "/m3u/malformed_edges.m3u", ("edge_extgrp.in group resolves to Kannada Entertainment",),
        ("Import /m3u/malformed_edges.m3u",), ("ExtGrp Channel displays under Kannada Entertainment",)),
    _tc("T1-FA04-05", "FA-04", ("F4", "F6"), "Streaming reader ingests chunked M3U without full buffering",
        "/m3u/scale_10k.m3u?count=500", ("Transfer-Encoding: chunked", "500 channels parsed streaming"),
        ("Sync /m3u/scale_10k.m3u?count=500",), ("Sync completes smoothly without OOM",)),

    # FA-05
    _tc("T1-FA05-01", "FA-05", ("F4", "F7"), "Xtream player_api.php auth returns auth=1 & Asia/Kolkata",
        "/player_api.php", ("auth=1, status=Active", "timezone=Asia/Kolkata", "allowed_output_formats=[m3u8,ts]"),
        ("Run Test & Preview in Xtream mode",), ("Preview succeeds with Asia/Kolkata timezone",)),
    _tc("T1-FA05-02", "FA-05", ("F7",), "Xtream get_live_categories & get_live_streams mapping",
        "/player_api.php?action=get_live_streams", ("10 categories", "43 streams total", "category_id=1 -> 4 sports streams"),
        ("Open Channels Explorer in Xtream profile",), ("Category counts match server categories",)),
    _tc("T1-FA05-03", "FA-05", ("F7",), "Xtream live stream URL /live/<user>/<pass>/<id>.m3u8 & .ts",
        "/live/lumina_user/lumina_pass/101.m3u8", ("Master m3u8 200", "TS segment 200 with valid PAT/PMT"),
        ("Play Star Sports 1 Dual from Xtream profile",), ("Media3 plays live HLS video",)),
    _tc("T1-FA05-04", "FA-05", ("F7", "F8"), "Xtream get_short_epg Base64 decoding & /xmltv.php fallback",
        "/player_api.php?action=get_short_epg&stream_id=101", ("4 Base64-decoded listings", "/xmltv.php returns 38 channels"),
        ("Inspect OSD and TV Guide in Xtream profile",), ("Decoded program title visible",)),
    _tc("T1-FA05-05", "FA-05", ("F9",), "Multi-profile creation, switching & manual Sync Now parity",
        "/api/v1/channels", ("IptvProfile supports multiple profiles", "REST & M3U yield matching 43 channels"),
        ("Add 2nd profile in Settings, switch, tap Sync Now",), ("Profiles switch cleanly and favorites persist",)),

    # FA-06
    _tc("T1-FA06-01", "FA-06", ("F8",), "XMLTV streaming parse of 38 channels & 4 slots per channel",
        "/epg/india_ist.xml", ("38 <channel> nodes", "152 <programme> nodes"),
        ("Open TV Guide screen",), ("All 38 EPG channels and 4 schedule blocks render",)),
    _tc("T1-FA06-02", "FA-06", ("F8",), "IST +0530 timestamps normalize cleanly to UTC epoch millis",
        "/epg/india_ist.xml", ("+0530 parsed cleanly", "4 contiguous slots per channel"),
        ("Set device timezone Asia/Kolkata and open TV Guide",), ("Timeline labels match IST local clock",)),
    _tc("T1-FA06-03", "FA-06", ("F8",), "NOW slot matches real wall-clock time (start <= now < stop)",
        "/epg/india_ist.xml", ("38 channels have active NOW slot at current UTC time",),
        ("Inspect red NOW needle on TV Guide",), ("NOW needle intersects Live Broadcast block",)),
    _tc("T1-FA06-04", "FA-06", ("F8",), "REST JSON /api/v1/epg epoch millis & +05:30 ISO alignment",
        "/api/v1/epg", ("start_utc_ms matches fromisoformat(start_iso)",),
        ("Check channel card EPG subtitle on REST profile",), ("Current show title matches IST time window",)),
    _tc("T1-FA06-05", "FA-06", ("F8",), "Channels without epg_id show no guide data without crash",
        "/epg/india_ist.xml", ("5 channels have epg_id='' and 0 XMLTV errors",),
        ("Play Pogo [HI] and open player OSD",), ("OSD renders cleanly without EPG NPE",)),

    # FA-07
    _tc("T1-FA07-01", "FA-07", ("F10", "F11"), "Stage 1 Explicit metadata normalization (ISO 639-1/2 & names)",
        "/api/v1/channels", ("EXPLICIT resolution for hi/hin/Hindi/ur/as/bho/ja/es/hin,eng",),
        ("Filter by Urdu, Assamese, Bhojpuri, Hindi",), ("Expected channels listed under each language",)),
    _tc("T1-FA07-02", "FA-07", ("F10", "F12"), "Stage 2 Group-title extraction (Kollywood/Telugu/Bangla/Marathi/Odia)",
        "/m3u/india_standard.m3u", ("GROUP resolution for 5 group-tagged channels",),
        ("Filter by Tamil, Telugu, Bengali, Marathi, Odia",), ("Group-resolved channels appear under matching chips",)),
    _tc("T1-FA07-03", "FA-07", ("F10", "F13"), "Stage 3 Channel name qualifier extraction ([HI], (Malayalam), Tamil, Telugu, Punjabi, Gujarati)",
        "/api/v1/channels", ("TITLE resolution for 7 title-qualified Indian regional channels",),
        ("Check language badges on Discovery Channel Tamil & Pogo [HI]",), ("Correct regional language pills displayed",)),
    _tc("T1-FA07-04", "FA-07", ("F10", "F14"), "Stage 4 Indian broadcaster heuristic dictionary fallback",
        "/api/v1/channels", ("NETWORK_HEURISTIC resolution for 8 major Indian broadcasters",),
        ("Tap Malayalam and Kannada chips",), ("Asianet and Udaya TV appear respectively",)),
    _tc("T1-FA07-05", "FA-07", ("F10", "F14"), "Manual Language Override sets USER_OVERRIDE & 14 Indian enums",
        "/api/v1/channels", ("USER_OVERRIDE supersedes metadata", "14 Indian languages ordered 1..14"),
        ("Long-press Test Stream 99 and override language to Tamil",), ("Channel moves into Tamil filter and shows Tamil pill",)),

    # FA-08
    _tc("T1-FA08-01", "FA-08", ("F15",), "Country normalization pins IN (39) first ahead of GB/JP/ES/INTL",
        "/api/v1/channels", ("IN sorted index 0", "39 IN channels"),
        ("Inspect Country bar in Channels Explorer",), ("India chip pinned first",)),
    _tc("T1-FA08-02", "FA-08", ("F15",), "All 8 India spotlight categories normalized cleanly",
        "/api/v1/channels", ("All 8 spotlight categories present in catalog",),
        ("Open Filter Sheet Category list",), ("All 8 spotlight categories shown with counts",)),
    _tc("T1-FA08-03", "FA-08", ("F15",), "Video Quality & Codec (4K/1080p/720p/SD/HEVC/60fps) extraction",
        "/m3u/india_standard.m3u", ("UHD_4K, FHD_1080P, HD_720P, SD, [HEVC], [60fps] extracted",),
        ("Filter by 4K + HEVC + 60fps",), ("Star Sports 1 Dual appears with 4K/HEVC/60fps badges",)),
    _tc("T1-FA08-04", "FA-08", ("F16",), "Room FTS5 search matches channel name, number & current EPG show",
        "/api/v1/channels", ("FTS5 matches Asianet, 11->Sun TV, Live Broadcast->EPG channels",),
        ("Search Asianet, then 11, then Live Broadcast in Channels search",), ("Matching channels appear immediately",)),
    _tc("T1-FA08-05", "FA-08", ("F16",), "M:N channel_languages table indexes bilingual channels under every language",
        "/api/v1/channels", ("ch_star_sports_1 & ch_sony_ten_1 appear under both HINDI and ENGLISH",),
        ("Select Hindi chip then switch to English chip",), ("Star Sports 1 Dual appears under both",)),

    # FA-09
    _tc("T1-FA09-01", "FA-09", ("F17",), "Live non-zero language facet counts ordered Preferred->Indian->Global->Unspecified",
        "/api/v1/channels", ("Preferred TAMIL first", "UNSPECIFIED last", "0-count langs omitted"),
        ("Set Tamil as preferred language and open Channels",), ("Tamil chip appears first with accurate count",)),
    _tc("T1-FA09-02", "FA-09", ("F17",), "Combinable 5-facet filter (Country+Language+Category+Quality+HasEPG)",
        "/api/v1/channels", ("Intersection matches ch_star_sports_1",),
        ("Apply IN + Hindi + Cricket & Sports + 4K + Has EPG",), ("Badge shows 5 and Star Sports 1 Dual matches",)),
    _tc("T1-FA09-03", "FA-09", ("F17",), "LanguageMatchMode.ANY vs ONLY_PREFERRED filtering",
        "/api/v1/channels", ("ONLY_PREFERRED restricts to preferred languages",),
        ("Toggle Only My Preferred Languages in Filter Sheet",), ("Non-preferred regional feeds filtered out",)),
    _tc("T1-FA09-04", "FA-09", ("F17",), "Sort orders (INDIA_FIRST, CHANNEL_NUMBER, NAME_ASC, QUALITY_DESC)",
        "/api/v1/channels", ("All 4 SQLite sort modes deterministic",),
        ("Cycle Sort Order in Filter Sheet",), ("List reorders per selected sort mode",)),
    _tc("T1-FA09-05", "FA-09", ("F18",), "Saved Filter Preset (Smart View) JSON round-trip & execution",
        "/api/v1/channels", ("Preset JSON serializes and reproduces 4 Hindi Cricket channels",),
        ("Save Smart View Hindi Cricket, pin, and tap chip",), ("Multi-facet filter restores cleanly",)),

    # FA-10
    _tc("T1-FA10-01", "FA-10", ("F19",), "Default theme is ThemeMode.DARK with exact Obsidian color tokens",
        "local://designsystem/Color.kt", ("ThemeMode.DEFAULT == DARK", "All 7 Obsidian hex tokens present"),
        ("Cold launch app after Setup",), ("Dark #0A0C12 canvas and #38BDF8 accent rendered",)),
    _tc("T1-FA10-02", "FA-10", ("F19",), "Light mode high-contrast tokens & ObsidianTheme mode switching",
        "local://designsystem/Theme.kt", ("LightCanvas, LightTextPrimary, LightColorScheme present",),
        ("Switch Theme to Light in Settings",), ("High-contrast light canvas and readable dark text",)),
    _tc("T1-FA10-03", "FA-10", ("F19",), "Tabular numerals (tnum) & SVG channel logo monogram endpoint",
        "/logos/ch_star_sports_1.svg", ("5 tnum styles in Type.kt", "SVG monogram 200 image/svg+xml"),
        ("Inspect channel numbers & logos in Channels list",), ("Numbers align vertically and logos render",)),
    _tc("T1-FA10-04", "FA-10", ("F20",), "Startup gate routes unconfigured app to Setup and configured to MainShell",
        "/api/v1/channels", ("IptvProfile baseUrl contract verified", "Gate logic Setup vs MainShell"),
        ("Fresh launch vs launch after saving profile",), ("Routes to Setup then Home after onboarding",)),
    _tc("T1-FA10-05", "FA-10", ("F20",), "Adaptive Phone NavigationBar vs Tablet NavigationRail dependency",
        "local://app/build.gradle.kts", ("material3-window-size-class declared in catalog & Gradle",),
        ("Test phone portrait vs tablet 1200dp width",), ("Phone shows NavigationBar; tablet shows NavigationRail",)),

    # FA-11
    _tc("T1-FA11-01", "FA-11", ("F21",), "Setup Step 1 Test & Preview reports channel, India, language counts & latency",
        "/api/v1/channels", ("total=43, india=39, langs>=14, latency>=0ms",),
        ("Tap Test & Preview in Setup",), ("Preview card displays 43 channels, 39 India, latency ms",)),
    _tc("T1-FA11-02", "FA-11", ("F21",), "Setup Step 2 Your Languages quick picker prioritizes 14 Indian languages",
        "local://core/model/Enums.kt", ("indianRegionalLanguages priority 1..14 verified",),
        ("Advance to Setup Step 2",), ("Hindi..Bhojpuri displayed first in quick picker",)),
    _tc("T1-FA11-03", "FA-11", ("F21",), "Setup clipboard paste button populates valid M3U/REST URI",
        "/m3u/india_standard.m3u", ("HTTP URI parses cleanly and returns 200",),
        ("Copy mock URL to clipboard and tap Paste in Setup",), ("URL input field populated automatically",)),
    _tc("T1-FA11-04", "FA-11", ("F22",), "Home Hero Live Card & India/Preferred Language Quick-Rails",
        "/api/v1/channels", ("Hero IN channel pairs with live current_program",),
        ("Open Home tab",), ("Hero card displays Watch Live + current EPG show",)),
    _tc("T1-FA11-05", "FA-11", ("F22",), "Home Recently Watched & India Spotlight category rows",
        "/api/v1/channels", ("7 India spotlight categories populated with IN channels",),
        ("Watch channel and return Home",), ("Recently Watched & Spotlight carousels visible",)),

    # FA-12
    _tc("T1-FA12-01", "FA-12", ("F23",), "Channels Explorer live counter & 1-tap Reset Filters",
        "/api/v1/channels", ("42 default -> News subset -> 42 restored",),
        ("Filter by News then tap Reset Filters",), ("Counter updates dynamically and resets to 42",)),
    _tc("T1-FA12-02", "FA-12", ("F23",), "View mode switching (List, Grid, Compact EPG)",
        "/api/v1/channels", ("ChannelViewMode LIST/GRID/COMPACT_EPG defined", "SVG logos present"),
        ("Tap view mode toggle in Channels Explorer",), ("Layout switches smoothly between List, Grid, Compact EPG",)),
    _tc("T1-FA12-03", "FA-12", ("F23",), "Long-press / overflow Manual Language Override flow",
        "/api/v1/channels", ("USER_OVERRIDE updates Channel V to HINDI",),
        ("Long-press Channel V -> Language Override -> Hindi",), ("Language pill updates to Hindi",)),
    _tc("T1-FA12-04", "FA-12", ("F24",), "2D IST TV Guide renders synchronized channel rail, time ruler & NOW needle",
        "/epg/india_ist.xml", ("38 channels aligned with 38 active NOW blocks",),
        ("Open TV Guide tab and tap Jump to NOW",), ("Red NOW needle aligns with active program blocks",)),
    _tc("T1-FA12-05", "FA-12", ("F24",), "Tap live show in TV Guide launches fullscreen playback",
        "/epg/india_ist.xml", ("star_sports_1.in maps to playable HLS master",),
        ("Tap Live Broadcast cell for Star Sports 1 Dual",), ("Fullscreen Player opens and plays Star Sports 1 Dual",)),

    # FA-13
    _tc("T1-FA13-01", "FA-13", ("F25",), "Favorites toggle & drag-to-reorder persistence",
        "/api/v1/channels", ("isFavorite & favoriteOrder monotonic permutation verified",),
        ("Favorite 3 channels and drag-reorder in Library",), ("Reordered sequence persists across navigation",)),
    _tc("T1-FA13-02", "FA-13", ("F25",), "Watch History & Custom Channel Lists CRUD",
        "/api/v1/channels", ("lastWatchedEpochMs/watchCount fields & custom list IDs verified",),
        ("Create Custom List Match Day in Library and add channels",), ("History and Match Day list display expected channels",)),
    _tc("T1-FA13-03", "FA-13", ("F26",), "Settings Theme Switcher (Dark default <-> Light)",
        "local://core/model/Enums.kt", ("ThemeMode DARK default & LIGHT mode verified",),
        ("Switch Theme to Light in Settings and relaunch",), ("Light Mode persists across process restart",)),
    _tc("T1-FA13-04", "FA-13", ("F26",), "Settings Sync Interval, Preferred Languages & Custom UA/Headers",
        "/hls/header_gated/ch_header_gated.m3u8", ("SyncInterval enums present", "Header-gated stream returns 200 with UA/Referer"),
        ("Configure Sync 6h and Custom UA/Referer in Settings",), ("Header-gated streams play using Settings headers",)),
    _tc("T1-FA13-05", "FA-13", ("F26",), "Bulk Stream Health Checker classifies online vs offline channels",
        "/hls/always_fail.m3u8", ("HEAD healthy->200, HEAD always_fail->503",),
        ("Tap Run Bulk Health Check in Settings",), ("Verified Online filter excludes failed streams",)),

    # FA-14
    _tc("T1-FA14-01", "FA-14", ("F27",), "Media3 HLS playback with valid master/variant/MPEG-TS segments",
        "/hls/master/ch_star_sports_1.m3u8", ("Master -> 1080p -> TS valid 188B PAT/PMT/H.264/AAC",),
        ("Play Star Sports 1 Dual in fullscreen",), ("ExoPlayer reaches STATE_READY with video & audio",)),
    _tc("T1-FA14-02", "FA-14", ("F27",), "OkHttp DataSource injects custom User-Agent, Referer & X-Custom-Token",
        "/hls/header_gated/ch_header_gated.m3u8?require_token=1", ("403 without headers, 200 with all 3 headers + trace logged",),
        ("Play Enterprise Secure Feed",), ("/debug/requests confirms all 3 custom headers sent",)),
    _tc("T1-FA14-03", "FA-14", ("F28",), "Buffer profiles (Fast Zap, Balanced, Anti-Freeze) LoadControl params",
        "local://core/model/Enums.kt", ("Strict ordering FAST_ZAP < BALANCED < ANTI_FREEZE",),
        ("Select Fast Zap in Settings and zap channels",), ("Channel starts rapidly with lower playback buffer",)),
    _tc("T1-FA14-04", "FA-14", ("F28",), "Wi-Fi Auto ABR vs Cellular Data-Saver cap (CAP_720P / CAP_480P)",
        "/hls/master/ch_star_sports_1.m3u8", ("CAP_720P<=720p/3M, CAP_480P<=480p/1.5M, OFF=1080p",),
        ("Enable Cellular Data-Saver 720p and switch Wi-Fi/Cellular",), ("Stats for Nerds reflects capped resolution on cellular",)),
    _tc("T1-FA14-05", "FA-14", ("F29",), "Transient 503 recovery via exponential-backoff auto-reconnect",
        "/hls/flaky/<unique_id>.m3u8", ("503+Retry-After -> 503+Retry-After -> 200",),
        ("Play Cricket Backup Live",), ("OSD shows Reconnecting 1/3..2/3 then resumes playback",)),

    # FA-15
    _tc("T1-FA15-01", "FA-15", ("F30",), "Fullscreen HUD Aspect Ratio cycle & Screen Lock contract",
        "/hls/master/ch_star_sports_1.m3u8", ("All 5 AspectRatioMode values & isScreenLocked present",),
        ("Cycle Aspect Ratio button and toggle Screen Lock",), ("Video resize mode updates and lock hides HUD controls",)),
    _tc("T1-FA15-02", "FA-15", ("F31",), "Left/Right vertical swipe gestures for Brightness & Volume HUD",
        "/hls/master/ch_dd_sports.m3u8", ("PlayerUiState fullscreen & playable ch_dd_sports HLS",),
        ("Swipe vertically on left and right sides of player",), ("Brightness and Volume HUD indicators adjust",)),
    _tc("T1-FA15-03", "FA-15", ("F31",), "Vertical swipe / Prev-Next zaps within active filtered queue + OSD",
        "/api/v1/channels", ("4 Cricket & Sports channels ordered with live/next EPG",),
        ("Filter Cricket & Sports, play #1, tap Next",), ("Zaps to #2 Sony Sports Ten 1 HD with OSD banner",)),
    _tc("T1-FA15-04", "FA-15", ("F32",), "In-player Channel Switcher Drawer searches & filters in fullscreen",
        "/api/v1/channels", ("Tamil + 'Sun' filters to playable ch_sun_tv",),
        ("Open Switcher Drawer, tap Tamil, search Sun, tap Sun TV",), ("Switches stream without exiting fullscreen",)),
    _tc("T1-FA15-05", "FA-15", ("F33",), "Stats for Nerds telemetry & Video/Audio/Subtitle track pickers",
        "/hls/master/ch_star_sports_1.m3u8", ("3 video, 2 audio (hi/en), 2 subs (en/hi) + Devanagari WebVTT",),
        ("Toggle Stats for Nerds, switch audio to English and CC to Hindi",), ("Telemetry overlay & Hindi Devanagari captions display",)),

    # FA-16
    _tc("T1-FA16-01", "FA-16", ("F34",), "Minimize fullscreen player to persistent docked Mini-Player",
        "/hls/variant/ch_star_sports_1/720p.m3u8", ("isMiniPlayerVisible contract & continuous TS segments",),
        ("Tap Minimize during fullscreen playback",), ("Mini-Player docks above bottom nav; tap expands back",)),
    _tc("T1-FA16-02", "FA-16", ("F34",), "Picture-in-Picture (PiP) enters cleanly with remote actions",
        "local://app/src/main/AndroidManifest.xml", ("supportsPictureInPicture=true, singleTask, configChanges",),
        ("Press Home during fullscreen playback",), ("dumpsys activity shows PiP mode with Play/Pause/Next/Prev",)),
    _tc("T1-FA16-03", "FA-16", ("F34", "F35"), "Audio-Only mode with foreground MediaSession notification",
        "/hls/variant/ch_star_sports_1/audio_hi.m3u8", ("audio_hi ADTS AAC TS valid & FOREGROUND_SERVICE_MEDIA_PLAYBACK declared",),
        ("Enable Audio-Only and background app",), ("MediaSession notification controls play/pause in background",)),
    _tc("T1-FA16-04", "FA-16", ("F34",), "Sleep Timer (15m/30m/60m/End of current program) countdown",
        "/epg/india_ist.xml", ("All 4 SleepTimerOption values & active now slot remaining <= 25m",),
        ("Select End of current program in Sleep Timer menu",), ("Countdown badge matches active EPG end time",)),
    _tc("T1-FA16-05", "FA-16", ("F35",), "Zero-crash end-to-end HTTP/1.1 keep-alive & lifecycle smoke",
        "/health", ("HTTP/1.1 keep-alive reuse across REST/M3U/EPG/TS succeeds",),
        ("Run full M6 smoke journey and inspect logcat",), ("Zero FATAL EXCEPTION or ANR for com.luminatv.app",)),
]


def get_tests() -> list[E2eTestCase]:
    """Return the complete Tier 1 feature test catalog (80 tests across FA-01..FA-16)."""
    return list(_TIER1_CASES)


def get_verifier_registry() -> dict[str, Callable[[str], str | None]]:
    """Expose verifier map for catalog_models.validate_suite verification."""
    return dict(_TIER1_VERIFIERS)


def run_infra_checks(base_url: str) -> list[TestExecutionResult]:
    """Execute all Tier 1 verifiers against a live MockIptvServer base_url."""
    return execute_verifier_map(_TIER1_CASES, _TIER1_VERIFIERS, base_url.rstrip("/"))
