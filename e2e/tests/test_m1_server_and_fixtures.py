"""Comprehensive E2E-M1 verification suite for fixtures, media synthesis, and MockIptvServer."""

from __future__ import annotations

import base64
from datetime import datetime, timezone
import http.client
import inspect
import json
import socket
import struct
import time
import unittest
from urllib.error import HTTPError
from urllib.request import Request, urlopen
import xml.etree.ElementTree as ET

from e2e.fixtures.catalog_data import (
    IST,
    STANDARD_CHANNELS,
    generate_ist_xmltv,
    generate_scale_m3u,
)
from e2e.fixtures.hls_synth import (
    ADTS_SILENT_FRAME,
    AUDIO_PID,
    PAT_PID,
    PMT_PID,
    TS_PACKET_SIZE,
    TS_SYNC_BYTE,
    VIDEO_PID,
    _rgb_to_limited_ycbcr,
    build_master_playlist,
    build_media_playlist,
    build_mpeg_ts_segment,
    build_webvtt_segment,
    crc32_mpeg2,
)
from e2e.server.mock_iptv_server import MockIptvServer


def _http_call(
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


def _decode_pes_pts(five_bytes: bytes) -> int:
    b0, b1, b2, b3, b4 = five_bytes
    return (
        (((b0 >> 1) & 0x07) << 30)
        | (b1 << 22)
        | (((b2 >> 1) & 0x7F) << 15)
        | (b3 << 7)
        | ((b4 >> 1) & 0x7F)
    )


def _parse_ts_segment(ts_bytes: bytes) -> dict[str, object]:
    if len(ts_bytes) == 0 or len(ts_bytes) % TS_PACKET_SIZE != 0:
        raise AssertionError(f"Invalid TS length: {len(ts_bytes)}")

    pid_ccs: dict[int, list[int]] = {}
    pat_sections: list[bytes] = []
    pmt_sections: list[bytes] = []
    video_pes_chunks: list[bytes] = []
    audio_pes_chunks: list[bytes] = []
    pcr_count = 0

    for offset in range(0, len(ts_bytes), TS_PACKET_SIZE):
        pkt = ts_bytes[offset : offset + TS_PACKET_SIZE]
        if pkt[0] != TS_SYNC_BYTE:
            raise AssertionError(f"Missing 0x47 sync byte at packet offset {offset}")

        pusi = bool(pkt[1] & 0x40)
        pid = ((pkt[1] & 0x1F) << 8) | pkt[2]
        afc = (pkt[3] >> 4) & 0x03
        cc = pkt[3] & 0x0F
        pid_ccs.setdefault(pid, []).append(cc)

        pos = 4
        if afc in (2, 3):
            af_len = pkt[pos]
            pos += 1
            if af_len > 0:
                af_flags = pkt[pos]
                if af_flags & 0x10:
                    pcr_count += 1
            pos += af_len

        payload = pkt[pos:] if afc in (1, 3) else b""
        if pid == PAT_PID and pusi:
            pointer = payload[0]
            pat_sections.append(payload[1 + pointer :])
        elif pid == PMT_PID and pusi:
            pointer = payload[0]
            pmt_sections.append(payload[1 + pointer :])
        elif pid == VIDEO_PID:
            if pusi:
                video_pes_chunks.append(payload)
            elif video_pes_chunks:
                video_pes_chunks[-1] += payload
        elif pid == AUDIO_PID:
            if pusi:
                audio_pes_chunks.append(payload)
            elif audio_pes_chunks:
                audio_pes_chunks[-1] += payload

    return {
        "pid_ccs": pid_ccs,
        "pat_sections": pat_sections,
        "pmt_sections": pmt_sections,
        "video_pes": video_pes_chunks,
        "audio_pes": audio_pes_chunks,
        "pcr_count": pcr_count,
    }


def _split_annex_b_nals(es: bytes) -> list[bytes]:
    nals: list[bytes] = []
    starts: list[int] = []
    i = 0
    n = len(es)
    while i < n - 3:
        if es[i] == 0 and es[i + 1] == 0:
            if es[i + 2] == 1:
                starts.append(i + 3)
                i += 3
                continue
            if i + 3 < n and es[i + 2] == 0 and es[i + 3] == 1:
                starts.append(i + 4)
                i += 4
                continue
        i += 1
    for idx, s in enumerate(starts):
        end = starts[idx + 1] - 4 if idx + 1 < len(starts) else n
        while end > s and es[end - 1] == 0 and idx + 1 < len(starts):
            # trim 3-byte vs 4-byte start code prefix cleanly
            if es[end - 3 : end] == b"\x00\x00\x01" or es[end - 4 : end] == b"\x00\x00\x00\x01":
                break
            end -= 1
        # recompute exact boundary using next start code search
        if idx + 1 < len(starts):
            next_sc = starts[idx + 1] - 4
            if next_sc >= s and es[next_sc : next_sc + 4] == b"\x00\x00\x00\x01":
                end = next_sc
            else:
                end = starts[idx + 1] - 3
        nals.append(es[s:end])
    return nals


class _BitReader:
    """MSB-first H.264 RBSP bit reader for strict CAVLC/Exp-Golomb validation."""

    def __init__(self, rbsp: bytes) -> None:
        self._data = rbsp
        self._byte_pos = 0
        self._bit_pos = 0

    def bits_remaining(self) -> int:
        return (len(self._data) - self._byte_pos) * 8 - self._bit_pos

    def read_bit(self) -> int:
        if self._byte_pos >= len(self._data):
            raise AssertionError("Unexpected end of H.264 RBSP bitstream")
        bit = (self._data[self._byte_pos] >> (7 - self._bit_pos)) & 1
        self._bit_pos += 1
        if self._bit_pos == 8:
            self._bit_pos = 0
            self._byte_pos += 1
        return bit

    def read_bits(self, n: int) -> int:
        val = 0
        for _ in range(n):
            val = (val << 1) | self.read_bit()
        return val

    def read_ue(self) -> int:
        zeros = 0
        while self.read_bit() == 0:
            zeros += 1
            if zeros > 31:
                raise AssertionError("Exp-Golomb ue(v) exceeded 31 leading zeros")
        if zeros == 0:
            return 0
        return (1 << zeros) - 1 + self.read_bits(zeros)

    def read_se(self) -> int:
        code_num = self.read_ue()
        if code_num == 0:
            return 0
        if code_num & 1:
            return (code_num + 1) >> 1
        return -(code_num >> 1)

    def consume_rbsp_trailing_bits(self) -> None:
        stop_bit = self.read_bit()
        if stop_bit != 1:
            raise AssertionError(f"Expected rbsp_stop_one_bit=1, got {stop_bit}")
        while self._bit_pos != 0:
            pad_bit = self.read_bit()
            if pad_bit != 0:
                raise AssertionError(f"Expected rbsp_alignment_zero_bit=0, got {pad_bit}")
        if self.bits_remaining() != 0:
            raise AssertionError(f"Expected exact RBSP end, {self.bits_remaining()} bits left over")


def _unescape_nal_to_rbsp(nal: bytes) -> bytes:
    """Validate Annex-B NAL payload has no forbidden start-code patterns and strip 0x03 escaping."""
    if not nal:
        raise AssertionError("Empty NAL unit")
    payload = nal[1:]
    rbsp = bytearray()
    zero_count = 0
    i = 0
    while i < len(payload):
        b = payload[i]
        if zero_count >= 2 and b < 0x03:
            raise AssertionError(f"Unescaped 0x00 0x00 0x{b:02x} in NAL payload at offset {i}")
        if zero_count == 2 and b == 0x03:
            if i + 1 < len(payload) and payload[i + 1] > 0x03:
                raise AssertionError(f"Invalid emulation_prevention_three_byte before 0x{payload[i + 1]:02x}")
            zero_count = 0
            i += 1
            continue
        rbsp.append(b)
        zero_count = zero_count + 1 if b == 0x00 else 0
        i += 1
    return bytes(rbsp)


def _decode_coeff_token(br: _BitReader, n_c: int) -> tuple[int, int]:
    """Decode CAVLC coeff_token per ITU-T H.264 Table 9-5 for nC=-1 (ChromaDC) or 0<=nC<2."""
    if n_c == -1:
        if br.read_bit() == 1:
            return 1, 1
        if br.read_bit() == 1:
            return 0, 0
        if br.read_bit() == 1:
            return 2, 2
        b3 = br.read_bits(3)
        if b3 >= 4:
            table = {0b111: (1, 0), 0b110: (2, 1), 0b101: (3, 3), 0b100: (4, 3)}
            return table[b3]
        if b3 >= 2:
            return (2, 0) if b3 == 0b011 else (3, 2)
        if b3 == 1:
            return (3, 1) if br.read_bit() == 1 else (4, 2)
        b2 = br.read_bits(2)
        if b2 == 0b11:
            return 3, 0
        if b2 == 0b10:
            return 4, 1
        if b2 == 0b01:
            return 4, 0
        raise AssertionError("Invalid ChromaDC coeff_token=0b00000000")

    if 0 <= n_c < 2:
        if br.read_bit() == 1:
            return 0, 0
        if br.read_bit() == 1:
            return 1, 1
        if br.read_bit() == 1:
            return 2, 2
        if br.read_bit() == 1:
            if br.read_bit() == 1:
                return 3, 3
            return (1, 0) if br.read_bit() == 1 else (2, 1)
        if br.read_bit() == 1:
            if br.read_bit() == 1:
                return 4, 4
            return (2, 0) if br.read_bit() == 1 else (3, 2)
        raise AssertionError("Unexpected high-TotalCoeff coeff_token in solid-color IDR slice")

    raise AssertionError(f"Unsupported nC={n_c}")


def _decode_total_zeros(br: _BitReader, total_coeff: int, max_num_coeff: int, n_c: int) -> int:
    """Decode CAVLC total_zeros per ITU-T H.264 Table 9-7 / 9-9(a)."""
    if total_coeff == max_num_coeff:
        return 0
    if total_coeff != 1:
        raise AssertionError(f"Unexpected total_coeff={total_coeff} for single-DC block")
    if n_c == -1:
        # Table 9-9(a) for max_num_coeff=4, TotalCoeff=1
        zeros = 0
        while zeros < 3 and br.read_bit() == 0:
            zeros += 1
        return zeros
    # Table 9-7 for TotalCoeff=1
    if br.read_bit() == 1:
        return 0
    for tz in range(1, 16, 2):
        if tz >= max_num_coeff - 1:
            return max_num_coeff - 1
        if br.read_bit() == 1:
            b = br.read_bit()
            return tz if b == 1 else tz + 1
        if tz + 1 >= max_num_coeff - 1:
            return max_num_coeff - 1
    raise AssertionError("Invalid total_zeros VLC")


def _decode_cavlc_block(br: _BitReader, max_num_coeff: int, n_c: int) -> list[int]:
    """Strictly decode a CAVLC residual_block per ITU-T H.264 §9.2."""
    total_coeff, trailing_ones = _decode_coeff_token(br, n_c)
    if total_coeff == 0:
        return [0] * max_num_coeff

    levels: list[int] = []
    for _ in range(trailing_ones):
        levels.append(-1 if br.read_bit() else 1)

    suffix_length = 1 if (total_coeff > 10 and trailing_ones < 3) else 0
    for idx in range(trailing_ones, total_coeff):
        level_prefix = 0
        while br.read_bit() == 0:
            level_prefix += 1
            if level_prefix > 16:
                raise AssertionError(f"Invalid CAVLC level_prefix={level_prefix}")
        if level_prefix == 14 and suffix_length == 0:
            level_suffix_size = 4
        elif level_prefix >= 15:
            level_suffix_size = level_prefix - 3
        else:
            level_suffix_size = suffix_length
        level_suffix = br.read_bits(level_suffix_size) if level_suffix_size > 0 else 0
        level_code = (min(15, level_prefix) << suffix_length) + level_suffix
        if level_prefix >= 15 and suffix_length == 0:
            level_code += 15
        if idx == trailing_ones and trailing_ones < 3:
            level_code += 2
        if level_code & 1:
            level = (-level_code - 1) >> 1
        else:
            level = (level_code + 2) >> 1
        levels.append(level)
        if suffix_length == 0:
            suffix_length = 1
        if abs(level) > (3 << (suffix_length - 1)) and suffix_length < 6:
            suffix_length += 1

    zeros_left = _decode_total_zeros(br, total_coeff, max_num_coeff, n_c)
    runs: list[int] = []
    for _ in range(total_coeff - 1):
        if zeros_left == 0:
            runs.append(0)
        else:
            raise AssertionError(f"Unexpected non-zero zeros_left={zeros_left} with TotalCoeff={total_coeff}")
    runs.append(zeros_left)

    coeffs = [0] * max_num_coeff
    coeff_num = total_coeff + zeros_left - 1
    for level, run in zip(levels, runs):
        coeffs[coeff_num] = level
        coeff_num -= 1 + run
    return coeffs


def _validate_idr_cavlc_rbsp(ts_bytes: bytes, expected_rgb: tuple[int, int, int]) -> None:
    """Parse SPS, PPS, and every MB in the IDR slice RBSP to rbsp_trailing_bits()."""
    parsed = _parse_ts_segment(ts_bytes)
    v_pes_list: list[bytes] = parsed["video_pes"]  # type: ignore[assignment]
    idr_nals = _split_annex_b_nals(v_pes_list[0][14:])
    if [nal[0] & 0x1F for nal in idr_nals] != [9, 7, 8, 5]:
        raise AssertionError(f"Unexpected IDR AU NAL types: {[nal[0] & 0x1F for nal in idr_nals]}")

    # 1. SPS validation
    sps_br = _BitReader(_unescape_nal_to_rbsp(idr_nals[1]))
    profile_idc = sps_br.read_bits(8)
    _constraint_flags = sps_br.read_bits(8)
    _level_idc = sps_br.read_bits(8)
    if profile_idc != 66:
        raise AssertionError(f"Expected profile_idc=66, got {profile_idc}")
    _sps_id = sps_br.read_ue()
    log2_max_frame_num_minus4 = sps_br.read_ue()
    _poc_type = sps_br.read_ue()
    _max_ref = sps_br.read_ue()
    _gaps = sps_br.read_bit()
    mb_w = sps_br.read_ue() + 1
    mb_h = sps_br.read_ue() + 1
    total_mbs = mb_w * mb_h

    # 2. PPS validation
    pps_br = _BitReader(_unescape_nal_to_rbsp(idr_nals[2]))
    _pps_id = pps_br.read_ue()
    _sps_id_pps = pps_br.read_ue()
    entropy_coding_mode_flag = pps_br.read_bit()
    if entropy_coding_mode_flag != 0:
        raise AssertionError("Expected CAVLC entropy_coding_mode_flag=0")

    # 3. Strict IDR slice RBSP + all total_mbs CAVLC macroblocks
    idr_br = _BitReader(_unescape_nal_to_rbsp(idr_nals[3]))
    first_mb_in_slice = idr_br.read_ue()
    slice_type = idr_br.read_ue()
    pic_parameter_set_id = idr_br.read_ue()
    frame_num = idr_br.read_bits(log2_max_frame_num_minus4 + 4)
    _idr_pic_id = idr_br.read_ue()
    _no_output = idr_br.read_bit()
    _long_term = idr_br.read_bit()
    slice_qp_delta = idr_br.read_se()

    if first_mb_in_slice != 0 or slice_type not in (2, 7) or pic_parameter_set_id != 0 or frame_num != 0 or slice_qp_delta != 0:
        raise AssertionError("Unexpected IDR slice header fields")

    decoded_luma_dc = 0
    decoded_cb_dc = 0
    decoded_cr_dc = 0

    for mb_idx in range(total_mbs):
        mb_type = idr_br.read_ue()
        if not (1 <= mb_type <= 24):
            raise AssertionError(f"Expected I_16x16 mb_type in 1..24 at mb {mb_idx}, got {mb_type}")
        cbp_chroma = ((mb_type - 1) // 4) % 3
        cbp_luma = 0 if mb_type <= 12 else 15
        intra_chroma_pred_mode = idr_br.read_ue()
        mb_qp_delta = idr_br.read_se()
        if intra_chroma_pred_mode != 0 or mb_qp_delta != 0:
            raise AssertionError(f"Unexpected chroma_pred={intra_chroma_pred_mode} or qp_delta={mb_qp_delta} at mb {mb_idx}")

        luma_dc = _decode_cavlc_block(idr_br, 16, n_c=0)
        if cbp_luma != 0:
            for _ in range(16):
                ac_blk = _decode_cavlc_block(idr_br, 15, n_c=0)
                if any(ac_blk):
                    raise AssertionError(f"Expected zero Luma AC at mb {mb_idx}")
        if cbp_chroma != 0:
            cb_dc = _decode_cavlc_block(idr_br, 4, n_c=-1)
            cr_dc = _decode_cavlc_block(idr_br, 4, n_c=-1)
            if cbp_chroma == 2:
                for _ in range(8):
                    ch_ac = _decode_cavlc_block(idr_br, 15, n_c=0)
                    if any(ch_ac):
                        raise AssertionError(f"Expected zero Chroma AC at mb {mb_idx}")
        else:
            cb_dc = [0, 0, 0, 0]
            cr_dc = [0, 0, 0, 0]

        if mb_idx == 0:
            if mb_type != 23:
                raise AssertionError(f"Expected mb 0 mb_type=23 (I_16x16_2_2_1), got {mb_type}")
            decoded_luma_dc = luma_dc[0]
            decoded_cb_dc = cb_dc[0]
            decoded_cr_dc = cr_dc[0]
        else:
            if mb_type != 3:
                raise AssertionError(f"Expected mb {mb_idx} mb_type=3 (I_16x16_2_0_0), got {mb_type}")
            if any(luma_dc):
                raise AssertionError(f"Expected zero Intra16x16DCLevel at mb {mb_idx}, got {luma_dc}")

    idr_br.consume_rbsp_trailing_bits()

    exp_y, exp_cb, exp_cr = _rgb_to_limited_ycbcr(expected_rgb)
    if (128 + decoded_luma_dc, 128 + decoded_cb_dc, 128 + decoded_cr_dc) != (exp_y, exp_cb, exp_cr):
        raise AssertionError(
            f"Decoded DC ({128 + decoded_luma_dc}, {128 + decoded_cb_dc}, {128 + decoded_cr_dc}) "
            f"!= expected ({exp_y}, {exp_cb}, {exp_cr}) for rgb={expected_rgb}"
        )


class TestM1ServerAndFixtures(unittest.TestCase):
    server: MockIptvServer
    base_url: str

    @classmethod
    def setUpClass(cls) -> None:
        cls.server = MockIptvServer(host="127.0.0.1", port=0, slow_default_delay=0.2, quiet=True)
        _, port = cls.server.start()
        cls.base_url = cls.server.base_url
        assert port > 0

    @classmethod
    def tearDownClass(cls) -> None:
        cls.server.stop()

    def setUp(self) -> None:
        self.server.reset_state()

    def test_catalog_covers_languages_traps_facets_and_special_chars(self) -> None:
        explicit_langs = {ch.language for ch in STANDARD_CHANNELS}
        # All 14 Indian languages represented via explicit, group, title, or broadcaster fixture
        expected_ids = {
            "ch_star_sports_1",   # hin,eng, 4K, HEVC, 60fps
            "ch_sony_ten_1",      # Hindi / English
            "ch_dd_sports",       # hi
            "ch_aaj_tak",         # broadcaster -> hi
            "ch_sun_tv",          # broadcaster -> ta
            "ch_etv_telugu",      # te
            "ch_asianet",         # broadcaster -> ml
            "ch_udaya_tv",        # broadcaster -> kn
            "ch_sandalwood_cinema",  # kn
            "ch_star_jalsha",     # broadcaster -> bn
            "ch_zee_marathi",     # mr
            "ch_ptc_punjabi",     # pa
            "ch_colors_gujarati", # gu
            "ch_tarang",          # or
            "ch_dd_kashir",       # ur
            "ch_prag_news",       # as
            "ch_bhojpuri_cinema", # bho
            "ch_nhk_world",       # ja
            "ch_tve_es",          # es
            "ch_bbc_world",       # en, GB
            "ch_test_unspec",     # UNSPECIFIED
            "ch_history_tv18",    # brand trap
            "ch_discovery_sci",   # brand trap
            "ch_channel_v",       # brand trap
            "ch_star_plus_1",     # Star+1 FTS
            "ch_news_hd_parens",  # News (HD) FTS
            "ch_ab_colon",        # A:B Live FTS
            "ch_locked_adult",    # is_locked=True
            "ch_flaky_backup",    # backup_paths
            "ch_header_gated",    # custom headers
        }
        actual_ids = {ch.id for ch in STANDARD_CHANNELS}
        self.assertTrue(expected_ids.issubset(actual_ids))
        self.assertIn("hin,eng", explicit_langs)
        self.assertIn("Hindi / English", explicit_langs)
        self.assertIn("ur", explicit_langs)
        self.assertIn("as", explicit_langs)
        self.assertIn("bho", explicit_langs)
        self.assertIn("ja", explicit_langs)
        self.assertIn("es", explicit_langs)

        qualities = {ch.quality for ch in STANDARD_CHANNELS}
        self.assertEqual(qualities, {"4K UHD", "1080p FHD", "720p HD", "SD"})
        self.assertTrue(any(ch.is_hevc for ch in STANDARD_CHANNELS))
        self.assertTrue(any(ch.is_60fps for ch in STANDARD_CHANNELS))
        self.assertTrue(any(ch.is_locked for ch in STANDARD_CHANNELS))
        self.assertTrue(any(ch.backup_paths for ch in STANDARD_CHANNELS))
        self.assertTrue(any(ch.headers for ch in STANDARD_CHANNELS))

        categories = {ch.category for ch in STANDARD_CHANNELS}
        for spotlight in ("Cricket & Sports", "News", "Entertainment", "Movies", "Kids", "Music", "Devotional", "Documentary"):
            self.assertIn(spotlight, categories)

    def test_rest_json_auth_and_schemas(self) -> None:
        # Missing auth -> 401
        code, _, body = _http_call(f"{self.base_url}/api/v1/channels")
        self.assertEqual(code, 401)
        self.assertEqual(json.loads(body)["error"], "missing_api_key")

        # Wrong key -> 403
        code, _, body = _http_call(f"{self.base_url}/api/v1/channels", headers={"X-API-Key": "wrong-key"})
        self.assertEqual(code, 403)
        self.assertEqual(json.loads(body)["error"], "invalid_api_key")

        # 1) X-API-Key
        code, _, body = _http_call(
            f"{self.base_url}/api/v1/channels",
            headers={"X-API-Key": self.server.api_key},
        )
        self.assertEqual(code, 200)
        channels = json.loads(body)
        self.assertEqual(len(channels), len(STANDARD_CHANNELS))
        self.assertTrue(channels[0]["stream_url"].startswith(self.base_url))

        # 2) Bearer token -> v2 wrapped
        code, _, body = _http_call(
            f"{self.base_url}/api/v2/wrapped-channels",
            headers={"Authorization": f"Bearer {self.server.api_key}"},
        )
        self.assertEqual(code, 200)
        wrapped = json.loads(body)
        self.assertEqual(wrapped["total"], len(STANDARD_CHANNELS))
        self.assertEqual(len(wrapped["data"]), len(STANDARD_CHANNELS))

        # 3) Query param -> v3 custom schema
        code, _, body = _http_call(
            f"{self.base_url}/api/v3/custom-schema-channels?api_key={self.server.api_key}",
        )
        self.assertEqual(code, 200)
        custom = json.loads(body)
        self.assertEqual(len(custom), len(STANDARD_CHANNELS))
        sample = next(item for item in custom if item["channelId"] == "ch_header_gated")
        self.assertIn("streamUrl", sample)
        self.assertIn("httpHeaders", sample)
        self.assertIn("backupStreams", sample)
        self.assertEqual(sample["httpHeaders"]["User-Agent"], "LuminaTV-Player/1.0")

        # EPG JSON
        code, _, body = _http_call(
            f"{self.base_url}/api/v1/epg",
            headers={"X-API-Key": self.server.api_key},
        )
        self.assertEqual(code, 200)
        epg_items = json.loads(body)
        self.assertGreater(len(epg_items), 100)
        self.assertIn("+05:30", epg_items[0]["start_iso"])
        self.assertLess(epg_items[0]["start_utc_ms"], epg_items[0]["end_utc_ms"])

    def test_m3u_standard_scale_streaming_malformed_and_no_epg(self) -> None:
        # Generator contract check
        gen = generate_scale_m3u(count=10, base_url=self.base_url)
        self.assertTrue(inspect.isgenerator(gen))
        chunks = list(gen)
        self.assertEqual(len(chunks), 11)

        # Standard M3U
        code, _, body = _http_call(f"{self.base_url}/m3u/india_standard.m3u")
        self.assertEqual(code, 200)
        text = body.decode("utf-8")
        self.assertIn(f'url-tvg="{self.base_url}/epg/india_ist.xml"', text)
        self.assertEqual(text.count("#EXTINF:"), len(STANDARD_CHANNELS))
        self.assertIn("#EXTVLCOPT:http-user-agent=LuminaTV-Player/1.0", text)
        self.assertIn("#EXTVLCOPT:http-referrer=https://lumina.example.in/", text)

        # No-EPG M3U
        code, _, body = _http_call(f"{self.base_url}/m3u/no_epg.m3u")
        self.assertEqual(code, 200)
        no_epg_text = body.decode("utf-8")
        self.assertNotIn("url-tvg", no_epg_text)
        self.assertNotIn("x-tvg-url", no_epg_text)
        self.assertEqual(no_epg_text.count('tvg-id=""'), len(STANDARD_CHANNELS))

        # Scale 10.5k streaming M3U
        code, hdrs, body = _http_call(f"{self.base_url}/m3u/scale_10k.m3u", timeout=20.0)
        self.assertEqual(code, 200)
        self.assertEqual(hdrs.get("transfer-encoding", "").lower(), "chunked")
        scale_text = body.decode("utf-8")
        self.assertTrue(scale_text.startswith("#EXTM3U "))
        self.assertEqual(scale_text.count("#EXTINF:"), 10500)
        self.assertIn("Star+1", scale_text)
        self.assertIn("#EXTVLCOPT:http-user-agent=ScaleAgent/1.0", scale_text)

        # Malformed edges M3U
        code, _, body = _http_call(f"{self.base_url}/m3u/malformed_edges.m3u")
        self.assertEqual(code, 200)
        raw_str = body.decode("utf-8")
        self.assertIn("\r\n", raw_str)
        self.assertIn('tvg-name="News, 24x7 Hindi"', raw_str)
        self.assertIn('tvg-id="edge_orphan"', raw_str)
        self.assertIn("#EXTGRP:Kannada Entertainment", raw_str)
        self.assertIn("#EXTVLCOPT:http-user-agent=ScopedAgent/1.0", raw_str)

    def test_xmltv_ist_utc_and_empty_epg(self) -> None:
        now_utc = datetime.now(timezone.utc)
        code, _, body = _http_call(f"{self.base_url}/epg/india_ist.xml")
        self.assertEqual(code, 200)
        xml_text = body.decode("utf-8")
        self.assertIn("+0530", xml_text)
        self.assertIn("+0000", xml_text)

        root = ET.fromstring(xml_text)
        channels = root.findall("channel")
        programmes = root.findall("programme")
        self.assertGreater(len(channels), 30)
        self.assertEqual(len(programmes), len(channels) * 4)

        now_matches = 0
        for prog in programmes:
            start_dt = datetime.strptime(prog.attrib["start"], "%Y%m%d%H%M%S %z")
            stop_dt = datetime.strptime(prog.attrib["stop"], "%Y%m%d%H%M%S %z")
            self.assertLess(start_dt, stop_dt)
            if start_dt <= now_utc < stop_dt:
                now_matches += 1
        self.assertEqual(now_matches, len(channels))

        # Empty XMLTV
        code, _, body = _http_call(f"{self.base_url}/epg/empty.xml")
        self.assertEqual(code, 200)
        empty_root = ET.fromstring(body.decode("utf-8"))
        self.assertEqual(empty_root.tag, "tv")
        self.assertEqual(len(empty_root.findall("channel")), 0)
        self.assertEqual(len(empty_root.findall("programme")), 0)

    def test_xtream_codes_endpoints(self) -> None:
        u = self.server.xtream_user
        p = self.server.xtream_pass

        # Invalid auth -> auth=0
        code, _, body = _http_call(f"{self.base_url}/player_api.php?username={u}&password=bad")
        self.assertEqual(code, 200)
        self.assertEqual(json.loads(body)["user_info"]["auth"], 0)

        # Valid auth -> auth=1 + Asia/Kolkata
        code, _, body = _http_call(f"{self.base_url}/player_api.php?username={u}&password={p}")
        self.assertEqual(code, 200)
        auth_json = json.loads(body)
        self.assertEqual(auth_json["user_info"]["auth"], 1)
        self.assertEqual(auth_json["server_info"]["timezone"], "Asia/Kolkata")

        # Categories
        code, _, body = _http_call(f"{self.base_url}/player_api.php?username={u}&password={p}&action=get_live_categories")
        self.assertEqual(code, 200)
        cats = json.loads(body)
        self.assertGreaterEqual(len(cats), 8)

        # Streams
        code, _, body = _http_call(f"{self.base_url}/player_api.php?username={u}&password={p}&action=get_live_streams")
        self.assertEqual(code, 200)
        streams = json.loads(body)
        self.assertEqual(len(streams), len(STANDARD_CHANNELS))

        # Short EPG (Base64 decode)
        code, _, body = _http_call(f"{self.base_url}/player_api.php?username={u}&password={p}&action=get_short_epg&stream_id=101")
        self.assertEqual(code, 200)
        epg_listings = json.loads(body)["epg_listings"]
        self.assertEqual(len(epg_listings), 4)
        decoded_title = base64.b64decode(epg_listings[0]["title"]).decode("utf-8")
        self.assertIn("Star Sports 1 Dual", decoded_title)

        # xmltv.php
        code, _, _ = _http_call(f"{self.base_url}/xmltv.php?username={u}&password=bad")
        self.assertEqual(code, 403)
        code, _, body = _http_call(f"{self.base_url}/xmltv.php?username={u}&password={p}")
        self.assertEqual(code, 200)
        self.assertIn("<programme ", body.decode("utf-8"))

        # /live/<user>/<pass>/<id>.m3u8
        code, _, _ = _http_call(f"{self.base_url}/live/{u}/bad/101.m3u8")
        self.assertEqual(code, 403)
        code, _, body = _http_call(f"{self.base_url}/live/{u}/{p}/101.m3u8")
        self.assertEqual(code, 200)
        self.assertIn("#EXT-X-STREAM-INF:", body.decode("utf-8"))

    def test_hls_playlists_webvtt_and_mpeg_ts_binary_integrity(self) -> None:
        # Master playlist
        code, _, body = _http_call(f"{self.base_url}/hls/master/ch_star_sports_1.m3u8")
        self.assertEqual(code, 200)
        master = body.decode("utf-8")
        self.assertIn("#EXT-X-VERSION:3", master)
        self.assertIn("#EXT-X-INDEPENDENT-SEGMENTS", master)
        self.assertIn('TYPE=AUDIO,GROUP-ID="audio",NAME="Hindi",LANGUAGE="hi"', master)
        self.assertIn('TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en"', master)
        self.assertIn('TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en"', master)
        self.assertIn('TYPE=SUBTITLES,GROUP-ID="subs",NAME="Hindi",LANGUAGE="hi"', master)
        self.assertIn("RESOLUTION=1920x1080", master)
        self.assertIn("RESOLUTION=1280x720", master)
        self.assertIn("RESOLUTION=640x360", master)

        # Live vs VOD media playlists
        live_pl = build_media_playlist("ch_star_sports_1", "1080p", seq_start=5, count=3, is_live=True)
        self.assertIn("#EXT-X-MEDIA-SEQUENCE:5", live_pl)
        self.assertNotIn("#EXT-X-ENDLIST", live_pl)

        code, _, body = _http_call(f"{self.base_url}/hls/variant/ch_star_sports_1/720p.m3u8?vod=1&seq_start=2&count=2")
        self.assertEqual(code, 200)
        vod_pl = body.decode("utf-8")
        self.assertIn("#EXT-X-PLAYLIST-TYPE:VOD", vod_pl)
        self.assertIn("#EXT-X-ENDLIST", vod_pl)

        # Subtitle playlist + WebVTT segment
        code, _, body = _http_call(f"{self.base_url}/hls/variant/ch_star_sports_1/sub_hi.m3u8")
        self.assertEqual(code, 200)
        self.assertIn("/hls/sub/ch_star_sports_1/hi/0.vtt", body.decode("utf-8"))

        code, _, body = _http_call(f"{self.base_url}/hls/sub/ch_star_sports_1/hi/1.vtt")
        self.assertEqual(code, 200)
        vtt = body.decode("utf-8")
        self.assertTrue(vtt.startswith("WEBVTT\n"))
        self.assertIn("X-TIMESTAMP-MAP=MPEGTS:270000,LOCAL:00:00:00.000", vtt)
        self.assertIn("हिन्दी", vtt)

        # Verify MPEG-TS segments across seq=0,1,2 and multiple resolutions
        pts_per_seq: list[int] = []
        for seq in (0, 1, 2):
            code, hdrs, ts_bytes = _http_call(f"{self.base_url}/hls/seg/ch_star_sports_1/1080p/{seq}.ts")
            self.assertEqual(code, 200)
            self.assertIn("video/mp2t", hdrs["content-type"])
            parsed = _parse_ts_segment(ts_bytes)
            self.assertGreaterEqual(parsed["pcr_count"], 10)  # type: ignore[arg-type]

            # PAT CRC-32
            pat_sec = parsed["pat_sections"][0][:16]  # type: ignore[index]
            self.assertEqual(pat_sec[0], 0x00)
            self.assertEqual(
                crc32_mpeg2(pat_sec[:12]),
                struct.unpack(">I", pat_sec[12:16])[0],
            )

            # PMT CRC-32 & ES descriptors
            pmt_sec = parsed["pmt_sections"][0][:26]  # type: ignore[index]
            self.assertEqual(pmt_sec[0], 0x02)
            self.assertEqual(
                crc32_mpeg2(pmt_sec[:22]),
                struct.unpack(">I", pmt_sec[22:26])[0],
            )
            self.assertIn(b"\x1b\xe1\x00\xf0\x00", pmt_sec)  # H.264 on PID 0x0100
            self.assertIn(b"\x0f\xe1\x01\xf0\x00", pmt_sec)  # ADTS AAC on PID 0x0101

            # Continuity counter monotonicity per PID
            for pid, ccs in parsed["pid_ccs"].items():  # type: ignore[attr-defined]
                for idx in range(1, len(ccs)):
                    self.assertEqual(ccs[idx], (ccs[idx - 1] + 1) & 0x0F, f"CC discontinuity on PID {pid:#x}")

            # Video PES PTS & H.264 NAL inspection
            v_pes_list: list[bytes] = parsed["video_pes"]  # type: ignore[assignment]
            self.assertEqual(len(v_pes_list), 60)  # 2.0s @ 30fps
            v_pts_values = [_decode_pes_pts(pes[9:14]) for pes in v_pes_list]
            pts_per_seq.append(v_pts_values[0])
            for idx in range(1, len(v_pts_values)):
                self.assertEqual(v_pts_values[idx] - v_pts_values[idx - 1], 3000)

            idr_nals = _split_annex_b_nals(v_pes_list[0][14:])
            nal_types = [nal[0] & 0x1F for nal in idr_nals]
            self.assertEqual(nal_types, [9, 7, 8, 5])  # AUD, SPS, PPS, IDR
            sps = idr_nals[1]
            self.assertEqual(sps[1], 66)      # Constrained Baseline
            self.assertEqual(sps[2], 0xE0)
            self.assertEqual(sps[3], 40)      # Level 4.0 for 1080p

            p_nals = _split_annex_b_nals(v_pes_list[1][14:])
            self.assertEqual([nal[0] & 0x1F for nal in p_nals], [9, 1])

            # Audio PES ADTS AAC verification
            a_pes_list: list[bytes] = parsed["audio_pes"]  # type: ignore[assignment]
            audio_es = b"".join(pes[14:] for pes in a_pes_list)
            self.assertEqual(len(audio_es), 94 * len(ADTS_SILENT_FRAME))
            pos = 0
            while pos < len(audio_es):
                self.assertEqual(audio_es[pos : pos + 2], b"\xff\xf1")
                frame_len = ((audio_es[pos + 3] & 0x03) << 11) | (audio_es[pos + 4] << 3) | ((audio_es[pos + 5] >> 5) & 0x07)
                self.assertEqual(frame_len, 13)
                pos += frame_len
            self.assertEqual(pos, len(audio_es))

        # Monotonic PTS across segments (+180000 ticks per 2s segment)
        self.assertEqual(pts_per_seq[1] - pts_per_seq[0], 180000)
        self.assertEqual(pts_per_seq[2] - pts_per_seq[1], 180000)

        # Direct synth call with non-default dimensions and color_rgb
        ts_360 = build_mpeg_ts_segment(640, 360, duration_sec=1.0, seq=0, color_rgb=(220, 48, 32))
        self.assertEqual(len(ts_360) % TS_PACKET_SIZE, 0)
        with self.assertRaises(ValueError):
            build_mpeg_ts_segment(641, 360)

        # Audio-only HLS profile segment
        code, _, ts_audio = _http_call(f"{self.base_url}/hls/seg/ch_star_sports_1/audio_hi/0.ts")
        self.assertEqual(code, 200)
        self.assertEqual(len(ts_audio) % TS_PACKET_SIZE, 0)

        # Direct WebVTT + master helper checks + 5-arg SCOPE.md signature
        self.assertIn("BANDWIDTH=4500000", build_master_playlist("ch_test"))
        self.assertIn("Live Segment #4", build_webvtt_segment("ch_test", "en", 4))
        self.assertIn("/hls/seg/ch_test/720p/0.ts", build_media_playlist("ch_test", "720p", 0, 3, True))

        # Verify 4k / 720p / 480p / 360p routes
        for prof in ("4k", "720p", "480p", "360p"):
            code, _, ts_prof = _http_call(f"{self.base_url}/hls/seg/ch_star_sports_1/{prof}/0.ts")
            self.assertEqual(code, 200)
            self.assertEqual(len(ts_prof) % TS_PACKET_SIZE, 0)

        # Verify SCOPE.md 1-arg / 0-arg fixture helpers
        self.assertTrue(inspect.isgenerator(generate_scale_m3u(10)))
        self.assertIn("<tv ", generate_ist_xmltv(datetime.now(timezone.utc)))

    def test_h264_idr_cavlc_macroblocks_strict_rbsp_and_dc_values(self) -> None:
        # Exercise all CAVLC DC encoding branches:
        #   dc=0 ((0,0,0) Cb/Cr), |dc|>=2 across small/medium/large level_code,
        #   plus |dc|==1 via (129, 128, 128) -> Y=127 (dc=-1).
        test_cases = (
            (1920, 1080, (16, 132, 200)),
            (1280, 720, (255, 255, 255)),
            (640, 360, (255, 0, 0)),
            (640, 360, (0, 0, 0)),
            (640, 360, (129, 128, 128)),
        )
        for width, height, rgb in test_cases:
            with self.subTest(width=width, height=height, rgb=rgb):
                ts_bytes = build_mpeg_ts_segment(width, height, duration_sec=0.5, seq=0, color_rgb=rgb)
                _validate_idr_cavlc_rbsp(ts_bytes, rgb)

    def test_hls_variant_invalid_query_params_return_400_json(self) -> None:
        for bad_query in ("seq_start=abc", "seq_start=-1", "count=0", "count=xyz"):
            with self.subTest(query=bad_query):
                code, hdrs, body = _http_call(
                    f"{self.base_url}/hls/variant/ch_star_sports_1/720p.m3u8?{bad_query}"
                )
                self.assertEqual(code, 400)
                self.assertIn("application/json", hdrs.get("content-type", ""))
                payload = json.loads(body)
                self.assertEqual(payload["error"], "invalid_playlist_params")
                self.assertIn("detail", payload)

    def test_fault_injection_head_logos_health_and_debug_requests(self) -> None:
        # Flaky endpoint: 503 x2 -> 200 -> reset_state -> 503
        for expected in (503, 503, 200):
            code, hdrs, _ = _http_call(f"{self.base_url}/hls/flaky/ch_flaky_backup.m3u8")
            self.assertEqual(code, expected)
            if expected == 503:
                self.assertEqual(hdrs.get("retry-after"), "1")

        self.server.reset_state()
        code, _, _ = _http_call(f"{self.base_url}/hls/flaky/ch_flaky_backup.m3u8")
        self.assertEqual(code, 503)

        # Header-gated endpoint
        code, _, _ = _http_call(f"{self.base_url}/hls/header_gated/ch_header_gated.m3u8")
        self.assertEqual(code, 403)

        code, _, _ = _http_call(
            f"{self.base_url}/hls/header_gated/ch_header_gated.m3u8",
            headers={"User-Agent": "LuminaTV-Player/1.0", "Referer": "https://lumina.example.in/"},
        )
        self.assertEqual(code, 200)

        code, _, _ = _http_call(
            f"{self.base_url}/hls/header_gated/ch_header_gated.m3u8?require_token=1",
            headers={"User-Agent": "LuminaTV-Player/1.0", "Referer": "https://lumina.example.in/"},
        )
        self.assertEqual(code, 403)

        code, _, _ = _http_call(
            f"{self.base_url}/hls/header_gated/ch_header_gated.m3u8?require_token=1",
            headers={
                "User-Agent": "LuminaTV-Player/1.0",
                "Referer": "https://lumina.example.in/",
                "X-Custom-Token": "lumina-channel-secret",
            },
        )
        self.assertEqual(code, 200)

        # Always fail
        code, _, _ = _http_call(f"{self.base_url}/hls/always_fail.m3u8")
        self.assertEqual(code, 503)
        code, _, _ = _http_call(f"{self.base_url}/hls/always_fail.m3u8?code=500")
        self.assertEqual(code, 500)

        # Slow endpoint timing + clean client disconnect
        t0 = time.monotonic()
        code, _, _ = _http_call(f"{self.base_url}/hls/slow.m3u8?delay=0.15")
        elapsed = time.monotonic() - t0
        self.assertEqual(code, 200)
        self.assertGreaterEqual(elapsed, 0.13)

        with self.assertRaises((TimeoutError, socket.timeout, OSError)):
            _http_call(f"{self.base_url}/hls/slow.m3u8?delay=1.0", timeout=0.05)

        # Logo SVG
        code, hdrs, body = _http_call(f"{self.base_url}/logos/ch_star_sports_1.svg")
        self.assertEqual(code, 200)
        self.assertIn("image/svg+xml", hdrs["content-type"])
        self.assertIn("<svg", body.decode("utf-8"))

        # HEAD support across routes
        for head_url in (
            f"{self.base_url}/api/v1/channels?api_key={self.server.api_key}",
            f"{self.base_url}/m3u/india_standard.m3u",
            f"{self.base_url}/m3u/scale_10k.m3u",
            f"{self.base_url}/hls/seg/ch_star_sports_1/720p/0.ts",
        ):
            code, _, body = _http_call(head_url, method="HEAD")
            self.assertEqual(code, 200)
            self.assertEqual(body, b"")

        # /health & /debug/requests (GET + DELETE)
        code, _, body = _http_call(f"{self.base_url}/health")
        self.assertEqual(code, 200)
        self.assertEqual(json.loads(body)["status"], "ok")

        code, _, body = _http_call(f"{self.base_url}/debug/requests")
        self.assertEqual(code, 200)
        dbg = json.loads(body)
        self.assertGreater(dbg["count"], 0)
        paths = [r["path"] for r in dbg["requests"]]
        self.assertNotIn("/health", paths)
        self.assertNotIn("/debug/requests", paths)

        code, _, body = _http_call(f"{self.base_url}/debug/requests", method="DELETE")
        self.assertEqual(code, 200)
        self.assertTrue(json.loads(body)["cleared"])

        code, _, body = _http_call(f"{self.base_url}/debug/requests")
        self.assertEqual(json.loads(body)["count"], 0)

    def test_http11_keep_alive_connection_reuse(self) -> None:
        conn = http.client.HTTPConnection(self.server.host, self.server.port, timeout=10.0)
        try:
            for method, path, hdrs in (
                ("GET", "/health", {}),
                ("GET", "/api/v1/channels", {"X-API-Key": self.server.api_key}),
                ("GET", "/m3u/scale_10k.m3u?count=25", {}),
                ("HEAD", "/m3u/scale_10k.m3u", {}),
                ("GET", "/hls/seg/ch_star_sports_1/720p/0.ts", {}),
                ("GET", "/health", {}),
            ):
                conn.request(method, path, headers=hdrs)
                resp = conn.getresponse()
                data = resp.read()
                self.assertEqual(resp.status, 200)
                if method == "HEAD":
                    self.assertEqual(data, b"")
                else:
                    self.assertGreater(len(data), 0)
        finally:
            conn.close()


if __name__ == "__main__":
    unittest.main()
