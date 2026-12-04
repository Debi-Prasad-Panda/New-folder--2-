"""Deterministic Indian + Global IPTV catalog, M3U/XMLTV, REST JSON, and Xtream fixtures."""

from __future__ import annotations

import base64
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Any, Iterable
from xml.sax.saxutils import escape as xml_escape

IST = timezone(timedelta(hours=5, minutes=30))


@dataclass(frozen=True)
class ChannelFixture:
    id: str
    stream_id: int
    channel_number: int
    name: str
    stream_path: str
    backup_paths: tuple[str, ...] = ()
    logo_path: str = ""
    category: str = "Entertainment"
    group_title: str = "India | Entertainment"
    country: str = "IN"
    language: str = ""
    quality: str = "1080p FHD"
    is_hevc: bool = False
    is_60fps: bool = False
    epg_id: str = ""
    headers: tuple[tuple[str, str], ...] = ()
    is_locked: bool = False
    is_hd_default: bool = True
    color_rgb: tuple[int, int, int] = (16, 132, 200)

    @property
    def headers_dict(self) -> dict[str, str]:
        return dict(self.headers)


STANDARD_CHANNELS: tuple[ChannelFixture, ...] = (
    ChannelFixture(
        id="ch_star_sports_1",
        stream_id=101,
        channel_number=1,
        name="Star Sports 1 Dual",
        stream_path="/hls/master/ch_star_sports_1.m3u8",
        logo_path="/logos/ch_star_sports_1.svg",
        category="Cricket & Sports",
        group_title="India - Cricket & Sports",
        country="IN",
        language="hin,eng",
        quality="4K UHD",
        is_hevc=True,
        is_60fps=True,
        epg_id="star_sports_1.in",
        color_rgb=(16, 132, 200),
    ),
    ChannelFixture(
        id="ch_sony_ten_1",
        stream_id=102,
        channel_number=2,
        name="Sony Sports Ten 1 HD",
        stream_path="/hls/master/ch_sony_ten_1.m3u8",
        logo_path="/logos/ch_sony_ten_1.svg",
        category="Cricket & Sports",
        group_title="India - Cricket & Sports",
        country="IN",
        language="Hindi / English",
        quality="1080p FHD",
        is_60fps=True,
        epg_id="sony_ten_1.in",
        color_rgb=(24, 96, 180),
    ),
    ChannelFixture(
        id="ch_dd_sports",
        stream_id=103,
        channel_number=3,
        name="DD Sports",
        stream_path="/hls/master/ch_dd_sports.m3u8",
        logo_path="/logos/ch_dd_sports.svg",
        category="Cricket & Sports",
        group_title="India - Cricket & Sports",
        country="IN",
        language="hi",
        quality="720p HD",
        epg_id="dd_sports.in",
        color_rgb=(20, 120, 90),
    ),
    ChannelFixture(
        id="ch_aaj_tak",
        stream_id=104,
        channel_number=4,
        name="Aaj Tak",
        stream_path="/hls/master/ch_aaj_tak.m3u8",
        logo_path="/logos/ch_aaj_tak.svg",
        category="News",
        group_title="India News",
        country="IN",
        language="",
        quality="1080p FHD",
        epg_id="aaj_tak.in",
        color_rgb=(200, 32, 48),
    ),
    ChannelFixture(
        id="ch_star_plus",
        stream_id=105,
        channel_number=5,
        name="Star Plus",
        stream_path="/hls/master/ch_star_plus.m3u8",
        logo_path="/logos/ch_star_plus.svg",
        category="Entertainment",
        group_title="India Entertainment",
        country="IN",
        language="",
        quality="1080p FHD",
        epg_id="star_plus.in",
        color_rgb=(190, 48, 84),
    ),
    ChannelFixture(
        id="ch_sony_sab",
        stream_id=106,
        channel_number=6,
        name="Sony Sab",
        stream_path="/hls/master/ch_sony_sab.m3u8",
        logo_path="/logos/ch_sony_sab.svg",
        category="Entertainment",
        group_title="India Entertainment",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="sony_sab.in",
        color_rgb=(210, 140, 20),
    ),
    ChannelFixture(
        id="ch_republic_bharat",
        stream_id=107,
        channel_number=7,
        name="Republic Bharat",
        stream_path="/hls/master/ch_republic_bharat.m3u8",
        logo_path="/logos/ch_republic_bharat.svg",
        category="News",
        group_title="India News",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="republic_bharat.in",
        color_rgb=(176, 28, 36),
    ),
    ChannelFixture(
        id="ch_star_plus_1",
        stream_id=108,
        channel_number=8,
        name="Star+1",
        stream_path="/hls/master/ch_star_plus_1.m3u8",
        logo_path="/logos/ch_star_plus_1.svg",
        category="Entertainment",
        group_title="India Entertainment",
        country="IN",
        language="hi",
        quality="720p HD",
        epg_id="star_plus_1.in",
        color_rgb=(180, 60, 110),
    ),
    ChannelFixture(
        id="ch_news_hd_parens",
        stream_id=109,
        channel_number=9,
        name="News (HD)",
        stream_path="/hls/master/ch_news_hd_parens.m3u8",
        logo_path="/logos/ch_news_hd_parens.svg",
        category="News",
        group_title="India News",
        country="IN",
        language="en",
        quality="720p HD",
        epg_id="news_hd.in",
        color_rgb=(40, 100, 180),
    ),
    ChannelFixture(
        id="ch_ab_colon",
        stream_id=110,
        channel_number=10,
        name="A:B Live",
        stream_path="/hls/master/ch_ab_colon.m3u8",
        logo_path="/logos/ch_ab_colon.svg",
        category="News",
        group_title="News",
        country="IN",
        language="en",
        quality="SD",
        is_hd_default=False,
        epg_id="ab_live.in",
        color_rgb=(50, 70, 110),
    ),
    ChannelFixture(
        id="ch_sun_tv",
        stream_id=111,
        channel_number=11,
        name="Sun TV",
        stream_path="/hls/master/ch_sun_tv.m3u8",
        logo_path="/logos/ch_sun_tv.svg",
        category="Entertainment",
        group_title="India General",
        country="IN",
        language="",
        quality="1080p FHD",
        epg_id="sun_tv.in",
        color_rgb=(220, 110, 20),
    ),
    ChannelFixture(
        id="ch_discovery_tamil",
        stream_id=112,
        channel_number=12,
        name="Discovery Channel Tamil",
        stream_path="/hls/master/ch_discovery_tamil.m3u8",
        logo_path="/logos/ch_discovery_tamil.svg",
        category="Documentary",
        group_title="Documentary",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="discovery_ta.in",
        color_rgb=(28, 130, 160),
    ),
    ChannelFixture(
        id="ch_kollywood_gold",
        stream_id=113,
        channel_number=13,
        name="Kollywood Gold",
        stream_path="/hls/master/ch_kollywood_gold.m3u8",
        logo_path="/logos/ch_kollywood_gold.svg",
        category="Movies",
        group_title="Kollywood Movies",
        country="IN",
        language="",
        quality="1080p FHD",
        epg_id="kollywood.in",
        color_rgb=(196, 152, 24),
    ),
    ChannelFixture(
        id="ch_etv_telugu",
        stream_id=114,
        channel_number=14,
        name="ETV Telugu",
        stream_path="/hls/master/ch_etv_telugu.m3u8",
        logo_path="/logos/ch_etv_telugu.svg",
        category="Entertainment",
        group_title="India General",
        country="IN",
        language="",
        quality="1080p FHD",
        epg_id="etv_telugu.in",
        color_rgb=(200, 80, 40),
    ),
    ChannelFixture(
        id="ch_nick_telugu",
        stream_id=115,
        channel_number=15,
        name="Nickelodeon Telugu",
        stream_path="/hls/master/ch_nick_telugu.m3u8",
        logo_path="/logos/ch_nick_telugu.svg",
        category="Kids",
        group_title="Kids",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="nick_te.in",
        color_rgb=(230, 118, 24),
    ),
    ChannelFixture(
        id="ch_tollywood_hits",
        stream_id=116,
        channel_number=16,
        name="Tollywood Hits",
        stream_path="/hls/master/ch_tollywood_hits.m3u8",
        logo_path="/logos/ch_tollywood_hits.svg",
        category="Movies",
        group_title="IN: Telugu",
        country="IN",
        language="",
        quality="SD",
        is_hd_default=False,
        epg_id="tollywood.in",
        color_rgb=(140, 60, 170),
    ),
    ChannelFixture(
        id="ch_asianet",
        stream_id=117,
        channel_number=17,
        name="Asianet",
        stream_path="/hls/master/ch_asianet.m3u8",
        logo_path="/logos/ch_asianet.svg",
        category="Entertainment",
        group_title="India General",
        country="IN",
        language="",
        quality="1080p FHD",
        epg_id="asianet.in",
        color_rgb=(36, 92, 180),
    ),
    ChannelFixture(
        id="ch_cartoon_ml",
        stream_id=118,
        channel_number=18,
        name="Cartoon Network (Malayalam)",
        stream_path="/hls/master/ch_cartoon_ml.m3u8",
        logo_path="/logos/ch_cartoon_ml.svg",
        category="Kids",
        group_title="Kids",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="cn_ml.in",
        color_rgb=(40, 160, 210),
    ),
    ChannelFixture(
        id="ch_udaya_tv",
        stream_id=119,
        channel_number=19,
        name="Udaya TV",
        stream_path="/hls/master/ch_udaya_tv.m3u8",
        logo_path="/logos/ch_udaya_tv.svg",
        category="Entertainment",
        group_title="India General",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="udaya_tv.in",
        color_rgb=(210, 90, 30),
    ),
    ChannelFixture(
        id="ch_sandalwood_cinema",
        stream_id=120,
        channel_number=20,
        name="Sandalwood Cinema",
        stream_path="/hls/master/ch_sandalwood_cinema.m3u8",
        logo_path="/logos/ch_sandalwood_cinema.svg",
        category="Movies",
        group_title="Kannada Movies",
        country="IN",
        language="kn",
        quality="1080p FHD",
        epg_id="sandalwood.in",
        color_rgb=(170, 120, 40),
    ),
    ChannelFixture(
        id="ch_star_jalsha",
        stream_id=121,
        channel_number=21,
        name="Star Jalsha",
        stream_path="/hls/master/ch_star_jalsha.m3u8",
        logo_path="/logos/ch_star_jalsha.svg",
        category="Entertainment",
        group_title="India General",
        country="IN",
        language="",
        quality="1080p FHD",
        epg_id="star_jalsha.in",
        color_rgb=(190, 40, 100),
    ),
    ChannelFixture(
        id="ch_abp_ananda",
        stream_id=122,
        channel_number=22,
        name="ABP Ananda",
        stream_path="/hls/master/ch_abp_ananda.m3u8",
        logo_path="/logos/ch_abp_ananda.svg",
        category="News",
        group_title="Bangla News",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="abp_ananda.in",
        color_rgb=(184, 28, 42),
    ),
    ChannelFixture(
        id="ch_zee_marathi",
        stream_id=123,
        channel_number=23,
        name="Zee Marathi",
        stream_path="/hls/master/ch_zee_marathi.m3u8",
        logo_path="/logos/ch_zee_marathi.svg",
        category="Movies",
        group_title="Marathi Movies",
        country="IN",
        language="",
        quality="1080p FHD",
        epg_id="zee_marathi.in",
        color_rgb=(130, 50, 160),
    ),
    ChannelFixture(
        id="ch_ptc_punjabi",
        stream_id=124,
        channel_number=24,
        name="PTC Punjabi",
        stream_path="/hls/master/ch_ptc_punjabi.m3u8",
        logo_path="/logos/ch_ptc_punjabi.svg",
        category="Music",
        group_title="India Music",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="ptc_punjabi.in",
        color_rgb=(215, 130, 20),
    ),
    ChannelFixture(
        id="ch_colors_gujarati",
        stream_id=125,
        channel_number=25,
        name="Colors Gujarati",
        stream_path="/hls/master/ch_colors_gujarati.m3u8",
        logo_path="/logos/ch_colors_gujarati.svg",
        category="Entertainment",
        group_title="India Entertainment",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="colors_gu.in",
        color_rgb=(210, 60, 120),
    ),
    ChannelFixture(
        id="ch_tarang",
        stream_id=126,
        channel_number=26,
        name="Tarang",
        stream_path="/hls/master/ch_tarang.m3u8",
        logo_path="/logos/ch_tarang.svg",
        category="Entertainment",
        group_title="Odia Entertainment",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="tarang.in",
        color_rgb=(30, 140, 180),
    ),
    ChannelFixture(
        id="ch_dd_kashir",
        stream_id=127,
        channel_number=27,
        name="DD Kashir Urdu",
        stream_path="/hls/master/ch_dd_kashir.m3u8",
        logo_path="/logos/ch_dd_kashir.svg",
        category="News",
        group_title="India News",
        country="IN",
        language="ur",
        quality="SD",
        is_hd_default=False,
        epg_id="dd_kashir.in",
        color_rgb=(36, 124, 72),
    ),
    ChannelFixture(
        id="ch_prag_news",
        stream_id=128,
        channel_number=28,
        name="Prag News Assamese",
        stream_path="/hls/master/ch_prag_news.m3u8",
        logo_path="/logos/ch_prag_news.svg",
        category="News",
        group_title="Assamese News",
        country="IN",
        language="as",
        quality="720p HD",
        epg_id="prag_news.in",
        color_rgb=(26, 108, 172),
    ),
    ChannelFixture(
        id="ch_bhojpuri_cinema",
        stream_id=129,
        channel_number=29,
        name="Bhojpuri Cinema",
        stream_path="/hls/master/ch_bhojpuri_cinema.m3u8",
        logo_path="/logos/ch_bhojpuri_cinema.svg",
        category="Movies",
        group_title="Bhojpuri Movies",
        country="IN",
        language="bho",
        quality="SD",
        is_hd_default=False,
        epg_id="bhojpuri_cinema.in",
        color_rgb=(188, 72, 24),
    ),
    ChannelFixture(
        id="ch_sanskar_tv",
        stream_id=130,
        channel_number=30,
        name="Sanskar TV",
        stream_path="/hls/master/ch_sanskar_tv.m3u8",
        logo_path="/logos/ch_sanskar_tv.svg",
        category="Devotional",
        group_title="Devotional",
        country="IN",
        language="Hindi",
        quality="720p HD",
        epg_id="sanskar.in",
        color_rgb=(220, 148, 32),
    ),
    ChannelFixture(
        id="ch_9xm_music",
        stream_id=131,
        channel_number=31,
        name="9XM Music",
        stream_path="/hls/master/ch_9xm_music.m3u8",
        logo_path="/logos/ch_9xm_music.svg",
        category="Music",
        group_title="Music",
        country="IN",
        language="hin",
        quality="1080p FHD",
        epg_id="9xm.in",
        color_rgb=(160, 36, 180),
    ),
    ChannelFixture(
        id="ch_pogo_bracket",
        stream_id=132,
        channel_number=32,
        name="Pogo [HI]",
        stream_path="/hls/master/ch_pogo_bracket.m3u8",
        logo_path="/logos/ch_pogo_bracket.svg",
        category="Kids",
        group_title="Kids",
        country="IN",
        language="",
        quality="720p HD",
        epg_id="",
        color_rgb=(210, 48, 120),
    ),
    ChannelFixture(
        id="ch_history_tv18",
        stream_id=133,
        channel_number=33,
        name="History TV18",
        stream_path="/hls/master/ch_history_tv18.m3u8",
        logo_path="/logos/ch_history_tv18.svg",
        category="Documentary",
        group_title="Documentary",
        country="IN",
        language="",
        quality="1080p FHD",
        epg_id="history_tv18.in",
        color_rgb=(164, 124, 32),
    ),
    ChannelFixture(
        id="ch_discovery_sci",
        stream_id=134,
        channel_number=34,
        name="Discovery Science",
        stream_path="/hls/master/ch_discovery_sci.m3u8",
        logo_path="/logos/ch_discovery_sci.svg",
        category="Documentary",
        group_title="Documentary",
        country="IN",
        language="",
        quality="1080p FHD",
        epg_id="discovery_sci.in",
        color_rgb=(42, 118, 190),
    ),
    ChannelFixture(
        id="ch_channel_v",
        stream_id=135,
        channel_number=35,
        name="Channel V",
        stream_path="/hls/master/ch_channel_v.m3u8",
        logo_path="/logos/ch_channel_v.svg",
        category="Music",
        group_title="Music",
        country="IN",
        language="",
        quality="SD",
        is_hd_default=False,
        epg_id="",
        color_rgb=(210, 40, 72),
    ),
    ChannelFixture(
        id="ch_test_unspec",
        stream_id=136,
        channel_number=36,
        name="Test Stream 99",
        stream_path="/hls/master/ch_test_unspec.m3u8",
        logo_path="/logos/ch_test_unspec.svg",
        category="General",
        group_title="Misc",
        country="INTL",
        language="",
        quality="SD",
        is_hd_default=False,
        epg_id="",
        color_rgb=(100, 110, 128),
    ),
    ChannelFixture(
        id="ch_nhk_world",
        stream_id=137,
        channel_number=37,
        name="NHK World Japan",
        stream_path="/hls/master/ch_nhk_world.m3u8",
        logo_path="/logos/ch_nhk_world.svg",
        category="Documentary",
        group_title="Global Documentary",
        country="JP",
        language="ja",
        quality="1080p FHD",
        epg_id="nhk_world.jp",
        color_rgb=(30, 88, 168),
    ),
    ChannelFixture(
        id="ch_tve_es",
        stream_id=138,
        channel_number=38,
        name="TVE Internacional",
        stream_path="/hls/master/ch_tve_es.m3u8",
        logo_path="/logos/ch_tve_es.svg",
        category="News",
        group_title="Global News",
        country="ES",
        language="es",
        quality="720p HD",
        epg_id="tve_intl.es",
        color_rgb=(32, 116, 198),
    ),
    ChannelFixture(
        id="ch_bbc_world",
        stream_id=139,
        channel_number=39,
        name="BBC World News",
        stream_path="/hls/master/ch_bbc_world.m3u8",
        logo_path="/logos/ch_bbc_world.svg",
        category="News",
        group_title="Global News",
        country="GB",
        language="en",
        quality="1080p FHD",
        epg_id="bbc_world.uk",
        color_rgb=(172, 24, 24),
    ),
    ChannelFixture(
        id="ch_flaky_backup",
        stream_id=140,
        channel_number=40,
        name="Cricket Backup Live",
        stream_path="/hls/flaky/ch_flaky_backup.m3u8",
        backup_paths=("/hls/master/ch_flaky_backup.m3u8",),
        logo_path="/logos/ch_flaky_backup.svg",
        category="Cricket & Sports",
        group_title="India - Cricket & Sports",
        country="IN",
        language="hin,eng",
        quality="1080p FHD",
        epg_id="cricket_backup.in",
        color_rgb=(24, 148, 120),
    ),
    ChannelFixture(
        id="ch_fail_fallback",
        stream_id=141,
        channel_number=41,
        name="Primary Failover Feed",
        stream_path="/hls/always_fail.m3u8",
        backup_paths=("/hls/master/ch_fail_fallback.m3u8",),
        logo_path="/logos/ch_fail_fallback.svg",
        category="News",
        group_title="India News",
        country="IN",
        language="en",
        quality="720p HD",
        epg_id="",
        color_rgb=(160, 50, 50),
    ),
    ChannelFixture(
        id="ch_header_gated",
        stream_id=142,
        channel_number=42,
        name="Enterprise Secure Feed",
        stream_path="/hls/header_gated/ch_header_gated.m3u8",
        logo_path="/logos/ch_header_gated.svg",
        category="Entertainment",
        group_title="India Entertainment",
        country="IN",
        language="en",
        quality="1080p FHD",
        is_hevc=True,
        epg_id="enterprise_feed.in",
        headers=(
            ("User-Agent", "LuminaTV-Player/1.0"),
            ("Referer", "https://lumina.example.in/"),
            ("X-Custom-Token", "lumina-channel-secret"),
        ),
        color_rgb=(56, 189, 248),
    ),
    ChannelFixture(
        id="ch_locked_adult",
        stream_id=143,
        channel_number=43,
        name="Midnight Vault 18+",
        stream_path="/hls/master/ch_locked_adult.m3u8",
        logo_path="/logos/ch_locked_adult.svg",
        category="Adult",
        group_title="Locked / Adult 18+",
        country="IN",
        language="en",
        quality="1080p FHD",
        epg_id="",
        is_locked=True,
        color_rgb=(120, 28, 72),
    ),
)

CHANNEL_BY_ID: dict[str, ChannelFixture] = {ch.id: ch for ch in STANDARD_CHANNELS}
CHANNEL_BY_STREAM_ID: dict[int, ChannelFixture] = {ch.stream_id: ch for ch in STANDARD_CHANNELS}

_XTREAM_CATEGORIES: tuple[tuple[str, str], ...] = (
    ("1", "Cricket & Sports"),
    ("2", "News"),
    ("3", "Entertainment"),
    ("4", "Movies"),
    ("5", "Kids"),
    ("6", "Music"),
    ("7", "Devotional"),
    ("8", "Documentary"),
    ("9", "General"),
    ("10", "Adult"),
)
_CATEGORY_NAME_TO_ID: dict[str, str] = {name: cid for cid, name in _XTREAM_CATEGORIES}


def resolve_url(base_url: str, path: str) -> str:
    """Prefix relative fixture path with base_url if provided."""
    if not path:
        return ""
    if path.startswith(("http://", "https://")):
        return path
    prefix = base_url.rstrip("/")
    return f"{prefix}{path}" if prefix else path


def build_rest_v1_channels(base_url: str = "") -> list[dict[str, Any]]:
    """Build standard REST JSON v1 channel payload."""
    items: list[dict[str, Any]] = []
    for ch in STANDARD_CHANNELS:
        items.append({
            "id": ch.id,
            "channel_number": ch.channel_number,
            "name": ch.name,
            "stream_url": resolve_url(base_url, ch.stream_path),
            "backup_urls": [resolve_url(base_url, p) for p in ch.backup_paths],
            "logo": resolve_url(base_url, ch.logo_path),
            "category": ch.category,
            "country": ch.country,
            "language": ch.language,
            "quality": ch.quality,
            "is_hevc": ch.is_hevc,
            "is_60fps": ch.is_60fps,
            "epg_id": ch.epg_id,
            "headers": ch.headers_dict,
            "is_locked": ch.is_locked,
        })
    return items


def build_rest_v2_wrapped(base_url: str = "") -> dict[str, Any]:
    """Build wrapped REST JSON v2 envelope payload."""
    channels = build_rest_v1_channels(base_url)
    return {
        "data": channels,
        "total": len(channels),
        "page": 1,
    }


def build_rest_v3_custom_schema(base_url: str = "") -> list[dict[str, Any]]:
    """Build REST JSON v3 payload exercising custom field-mapping overrides."""
    items: list[dict[str, Any]] = []
    for ch in STANDARD_CHANNELS:
        items.append({
            "channelId": ch.id,
            "channelNumber": ch.channel_number,
            "title": ch.name,
            "streamUrl": resolve_url(base_url, ch.stream_path),
            "backupStreams": [resolve_url(base_url, p) for p in ch.backup_paths],
            "img": resolve_url(base_url, ch.logo_path),
            "grp": ch.category,
            "nation": ch.country,
            "lang": ch.language,
            "res": ch.quality,
            "isHevc": ch.is_hevc,
            "is60Fps": ch.is_60fps,
            "epgChannelId": ch.epg_id,
            "httpHeaders": ch.headers_dict,
            "isLocked": ch.is_locked,
        })
    return items


def _epg_slots(now_utc: datetime | None = None) -> list[tuple[str, datetime, datetime, str]]:
    ref = (now_utc or datetime.now(timezone.utc)).astimezone(timezone.utc)
    return [
        ("past", ref - timedelta(minutes=45), ref - timedelta(minutes=10), "Morning Replay"),
        ("now", ref - timedelta(minutes=10), ref + timedelta(minutes=20), "Live Broadcast"),
        ("next", ref + timedelta(minutes=20), ref + timedelta(minutes=50), "Prime Bulletin"),
        ("upcoming", ref + timedelta(minutes=50), ref + timedelta(minutes=110), "Special Feature"),
    ]


def build_rest_epg(now_utc: datetime | None = None) -> list[dict[str, Any]]:
    """Build JSON EPG list anchored around now_utc for all channels with an epg_id."""
    slots = _epg_slots(now_utc)
    programs: list[dict[str, Any]] = []
    for ch in STANDARD_CHANNELS:
        if not ch.epg_id:
            continue
        for slot_tag, start_dt, end_dt, label in slots:
            programs.append({
                "epg_id": ch.epg_id,
                "channel_id": ch.id,
                "title": f"{ch.name}: {label}",
                "description": f"Deterministic {slot_tag} schedule entry for {ch.name} ({ch.category}).",
                "category": ch.category,
                "start_iso": start_dt.astimezone(IST).isoformat(),
                "end_iso": end_dt.astimezone(IST).isoformat(),
                "start_utc_ms": int(start_dt.timestamp() * 1000),
                "end_utc_ms": int(end_dt.timestamp() * 1000),
            })
    return programs


def generate_standard_m3u(base_url: str = "", include_epg_header: bool = True) -> str:
    """Generate the standard Indian + Global M3U8 playlist."""
    lines: list[str] = []
    if include_epg_header:
        epg_url = resolve_url(base_url, "/epg/india_ist.xml")
        lines.append(f'#EXTM3U url-tvg="{epg_url}"')
    else:
        lines.append("#EXTM3U")

    for ch in STANDARD_CHANNELS:
        quality_suffix = ""
        if ch.is_hevc and "HEVC" not in ch.name:
            quality_suffix += " [HEVC]"
        if ch.is_60fps and "60fps" not in ch.name:
            quality_suffix += " [60fps]"
        display_name = f"{ch.name}{quality_suffix}"
        tvg_id = ch.epg_id if include_epg_header else ""
        logo = resolve_url(base_url, ch.logo_path)
        attrs = (
            f'tvg-id="{tvg_id}" '
            f'tvg-name="{ch.name}" '
            f'tvg-logo="{logo}" '
            f'tvg-country="{ch.country}" '
            f'tvg-language="{ch.language}" '
            f'tvg-chno="{ch.channel_number}" '
            f'group-title="{ch.group_title}"'
        )
        lines.append(f"#EXTINF:-1 {attrs},{display_name}")
        hdrs = ch.headers_dict
        if "User-Agent" in hdrs:
            lines.append(f'#EXTVLCOPT:http-user-agent={hdrs["User-Agent"]}')
        if "Referer" in hdrs:
            lines.append(f'#EXTVLCOPT:http-referrer={hdrs["Referer"]}')
        lines.append(resolve_url(base_url, ch.stream_path))

    return "\n".join(lines) + "\n"


_SCALE_LANGS: tuple[str, ...] = (
    "hi", "en", "ta", "te", "ml", "kn", "bn", "mr",
    "pa", "gu", "or", "ur", "as", "bho", "hin,eng", "",
)
_SCALE_CATEGORIES: tuple[str, ...] = (
    "Cricket & Sports",
    "News",
    "Entertainment",
    "Movies",
    "Kids",
    "Music",
    "Devotional",
    "Documentary",
)
_SCALE_QUALITIES: tuple[str, ...] = (
    "4K UHD HEVC 60fps",
    "1080p FHD",
    "720p HD",
    "SD",
)


def generate_scale_m3u(count: int = 10500, base_url: str = "") -> Iterable[str]:
    """Stream-generate a high-scale M3U playlist with O(1) memory footprint."""
    if count <= 0:
        raise ValueError(f"count must be > 0, got {count}")

    epg_url = resolve_url(base_url, "/epg/india_ist.xml")
    yield f'#EXTM3U url-tvg="{epg_url}"\n'

    for idx in range(count):
        if idx == 42:
            # Deterministic FTS special-character target inside 10.5k feed
            ch_id = "ch_star_plus_1"
            name = "Star+1"
            tvg_id = "star_plus_1.in"
            lang = "hi"
            cat = "Entertainment"
            qual = "720p HD"
        else:
            lang = _SCALE_LANGS[idx % len(_SCALE_LANGS)]
            cat = _SCALE_CATEGORIES[idx % len(_SCALE_CATEGORIES)]
            qual = _SCALE_QUALITIES[idx % len(_SCALE_QUALITIES)]
            ch_id = f"scale_{idx:05d}"
            name = f"Lumina {cat} {idx:05d} ({qual})"
            tvg_id = f"{ch_id}.in"

        logo = resolve_url(base_url, f"/logos/{ch_id}.svg")
        stream = resolve_url(base_url, f"/hls/master/{ch_id}.m3u8")
        vlc_opt = ""
        if idx % 100 == 0:
            vlc_opt = (
                "#EXTVLCOPT:http-user-agent=ScaleAgent/1.0\n"
                "#EXTVLCOPT:http-referrer=https://scale.lumina.in/\n"
            )
        yield (
            f'#EXTINF:-1 tvg-id="{tvg_id}" tvg-name="{name}" tvg-logo="{logo}" '
            f'tvg-country="IN" tvg-language="{lang}" tvg-chno="{idx + 1}" '
            f'group-title="India - {cat}",{name}\n'
            f"{vlc_opt}"
            f"{stream}\n"
        )


def generate_malformed_edges_m3u(base_url: str = "") -> str:
    """Generate an M3U playlist with intentional parser edge cases & CRLF/LF mix."""
    u = lambda path: resolve_url(base_url, path)
    parts = [
        "#EXTM3U\r\n",
        "# Comment line ignored by parser\n",
        "\n",
        (
            f'#EXTINF:-1 tvg-id="edge_comma.in" tvg-name="News, 24x7 Hindi" '
            f'tvg-language="hi" tvg-country="IN" group-title="India, News",News, 24x7 Hindi\r\n'
            f'{u("/hls/master/edge_comma.m3u8")}\r\n'
        ),
        '#EXTINF:-1 tvg-id="edge_orphan" tvg-name="Orphan No URL",Orphan No URL\n',
        (
            f'#EXTINF:-1 tvg-id="edge_after_orphan.in" tvg-language="ta" '
            f'tvg-country="IN" group-title="Tamil",After Orphan Tamil\n'
            f'{u("/hls/master/edge_after_orphan.m3u8")}\n'
        ),
        (
            f'#EXTINF:-1 tvg-id="edge_scoped_a.in" tvg-language="te" '
            f'tvg-country="IN",Scoped Headers A\n'
            f"#EXTVLCOPT:http-user-agent=ScopedAgent/1.0\n"
            f"#EXTVLCOPT:http-referrer=https://scoped.lumina.in/\n"
            f'{u("/hls/header_gated/edge_scoped_a.m3u8")}\n'
        ),
        (
            f'#EXTINF:-1 tvg-id="edge_unscoped_b.in" tvg-language="ml" '
            f'tvg-country="IN",Unscoped Clean B\n'
            f'{u("/hls/master/edge_unscoped_b.m3u8")}\n'
        ),
        (
            f'#EXTINF:-1 tvg-id="edge_extgrp.in" tvg-language="kn" tvg-country="IN",ExtGrp Channel\n'
            f"#EXTGRP:Kannada Entertainment\n"
            f'{u("/hls/master/edge_extgrp.m3u8")}\n'
        ),
        "#EXTINF:-1 tvg-id=\"edge_eof_orphan\",Trailing Orphan EOF\n",
        "#EXTVLCOPT:http-user-agent=TrailingOrphan/1.0\n",
    ]
    return "".join(parts)


def generate_ist_xmltv(now_utc: datetime | None = None, base_url: str = "") -> str:
    """Generate XMLTV EPG anchored around now_utc with +0530 IST and +0000 UTC offsets."""
    slots = _epg_slots(now_utc)
    lines: list[str] = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        '<tv generator-info-name="LuminaTV-MockEPG">',
    ]
    epg_channels = [ch for ch in STANDARD_CHANNELS if ch.epg_id]
    for ch in epg_channels:
        cid = xml_escape(ch.epg_id, {'"': "&quot;"})
        cname = xml_escape(ch.name)
        lines.append(f'  <channel id="{cid}">')
        lines.append(f"    <display-name>{cname}</display-name>")
        if ch.logo_path:
            lines.append(f'    <icon src="{xml_escape(resolve_url(base_url, ch.logo_path), {chr(34): "&quot;"})}" />')
        lines.append("  </channel>")

    for ch in epg_channels:
        cid = xml_escape(ch.epg_id, {'"': "&quot;"})
        # Emit UTC (+0000) for non-IN channels AND dual-offset Indian channel sony_ten_1.in
        use_utc_offset = (ch.country != "IN") or (ch.epg_id == "sony_ten_1.in")
        tz = timezone.utc if use_utc_offset else IST
        for slot_tag, start_dt, end_dt, label in slots:
            start_str = start_dt.astimezone(tz).strftime("%Y%m%d%H%M%S %z")
            end_str = end_dt.astimezone(tz).strftime("%Y%m%d%H%M%S %z")
            title = xml_escape(f"{ch.name}: {label}")
            desc = xml_escape(f"{slot_tag.upper()} EPG slot for {ch.name} ({ch.category}).")
            cat = xml_escape(ch.category)
            lines.append(f'  <programme start="{start_str}" stop="{end_str}" channel="{cid}">')
            lines.append(f'    <title lang="en">{title}</title>')
            lines.append(f'    <desc lang="en">{desc}</desc>')
            lines.append(f'    <category lang="en">{cat}</category>')
            lines.append("  </programme>")

    lines.append("</tv>")
    return "\n".join(lines) + "\n"


def generate_empty_xmltv() -> str:
    """Return a valid empty XMLTV document for TV Guide auto-hide testing."""
    return '<?xml version="1.0" encoding="UTF-8"?>\n<tv></tv>\n'


def build_xtream_auth_info(
    username: str,
    password: str,
    host: str,
    port: int,
    valid: bool = True,
    now_utc: datetime | None = None,
) -> dict[str, Any]:
    """Build Xtream player_api.php authentication + server_info payload."""
    ref = (now_utc or datetime.now(timezone.utc)).astimezone(IST)
    exp = ref + timedelta(days=365)
    server_info = {
        "url": host,
        "port": str(port),
        "https_port": str(port),
        "server_protocol": "http",
        "rtmp_port": "1935",
        "timezone": "Asia/Kolkata",
        "timestamp_now": int(ref.timestamp()),
        "time_now": ref.strftime("%Y-%m-%d %H:%M:%S"),
    }
    if not valid:
        return {
            "user_info": {
                "username": username,
                "password": password,
                "auth": 0,
                "status": "Disabled",
                "message": "Invalid credentials",
            },
            "server_info": server_info,
        }
    return {
        "user_info": {
            "username": username,
            "password": password,
            "message": "Authenticated",
            "auth": 1,
            "status": "Active",
            "exp_date": str(int(exp.timestamp())),
            "is_trial": "0",
            "active_cons": "1",
            "created_at": str(int((ref - timedelta(days=30)).timestamp())),
            "max_connections": "5",
            "allowed_output_formats": ["m3u8", "ts"],
        },
        "server_info": server_info,
    }


def build_xtream_live_categories() -> list[dict[str, Any]]:
    """Build Xtream get_live_categories response."""
    return [
        {"category_id": cid, "category_name": cname, "parent_id": 0}
        for cid, cname in _XTREAM_CATEGORIES
    ]


def build_xtream_live_streams(
    category_id: str | None = None,
    base_url: str = "",
) -> list[dict[str, Any]]:
    """Build Xtream get_live_streams response."""
    out: list[dict[str, Any]] = []
    for ch in STANDARD_CHANNELS:
        cid = _CATEGORY_NAME_TO_ID.get(ch.category, "9")
        if category_id and category_id != cid:
            continue
        out.append({
            "num": ch.channel_number,
            "name": ch.name,
            "stream_type": "live",
            "stream_id": ch.stream_id,
            "stream_icon": resolve_url(base_url, ch.logo_path),
            "epg_channel_id": ch.epg_id,
            "added": "1700000000",
            "category_id": cid,
            "custom_sid": "",
            "tv_archive": 0,
            "direct_source": "",
            "tv_archive_duration": 0,
        })
    return out


def build_xtream_short_epg(
    stream_id: int,
    now_utc: datetime | None = None,
) -> dict[str, Any]:
    """Build Xtream get_short_epg response with Base64-encoded UTF-8 titles/descriptions."""
    ch = CHANNEL_BY_STREAM_ID.get(stream_id)
    if ch is None:
        return {"epg_listings": []}

    slots = _epg_slots(now_utc)
    listings: list[dict[str, Any]] = []
    for idx, (slot_tag, start_dt, end_dt, label) in enumerate(slots, start=1):
        title_raw = f"{ch.name}: {label}".encode("utf-8")
        desc_raw = f"Xtream {slot_tag} program for {ch.name}".encode("utf-8")
        listings.append({
            "id": str(stream_id * 10 + idx),
            "epg_id": ch.epg_id or ch.id,
            "title": base64.b64encode(title_raw).decode("ascii"),
            "lang": "en",
            "start": start_dt.astimezone(IST).strftime("%Y-%m-%d %H:%M:%S"),
            "end": end_dt.astimezone(IST).strftime("%Y-%m-%d %H:%M:%S"),
            "description": base64.b64encode(desc_raw).decode("ascii"),
            "channel_id": ch.epg_id or ch.id,
            "start_timestamp": str(int(start_dt.timestamp())),
            "stop_timestamp": str(int(end_dt.timestamp())),
        })
    return {"epg_listings": listings}
