"""Pure-Python 3.13 stdlib MPEG-TS, H.264, ADTS AAC-LC, HLS, and WebVTT synthesizer.

Produces valid 188-byte aligned MPEG-TS segments with PAT, PMT (MPEG-2 CRC-32),
PCR, monotonic 90 kHz PTS, Constrained Baseline H.264 video (CAVLC I_16x16 IDR
with exact solid color_rgb + P_Skip cadence), 48 kHz stereo ADTS AAC-LC silent
audio, RFC 8216 HLS master/media playlists, and X-TIMESTAMP-MAP WebVTT cues.
"""

from __future__ import annotations

from functools import lru_cache
import struct

TS_PACKET_SIZE = 188
TS_SYNC_BYTE = 0x47

PAT_PID = 0x0000
PMT_PID = 0x1000
VIDEO_PID = 0x0100
AUDIO_PID = 0x0101

VIDEO_STREAM_TYPE_H264 = 0x1B
AUDIO_STREAM_TYPE_ADTS_AAC = 0x0F

VIDEO_STREAM_ID = 0xE0
AUDIO_STREAM_ID = 0xC0

CLOCK_90KHZ = 90_000
VIDEO_FPS = 30
VIDEO_TICKS_PER_FRAME = CLOCK_90KHZ // VIDEO_FPS  # 3000 ticks (33.333 ms)
AUDIO_SAMPLE_RATE = 48_000
AUDIO_SAMPLES_PER_FRAME = 1024
AUDIO_TICKS_PER_FRAME = (AUDIO_SAMPLES_PER_FRAME * CLOCK_90KHZ) // AUDIO_SAMPLE_RATE  # 1920 ticks exact
AUDIO_FRAMES_PER_PES_BATCH = 8  # 8 * 1920 = 15360 ticks = 170.667 ms

# 48 kHz stereo ADTS AAC-LC silent frame (13 bytes total: 7B ADTS header + 6B CPE payload)
_ADTS_HEADER_48K_STEREO_13B = bytes.fromhex("fff14c8001bffc")
_AAC_SILENT_STEREO_PAYLOAD = bytes.fromhex("211004608c1c")
ADTS_SILENT_FRAME = _ADTS_HEADER_48K_STEREO_13B + _AAC_SILENT_STEREO_PAYLOAD

PROFILE_SPECS: dict[str, dict[str, object]] = {
    "4k": {
        "width": 3840,
        "height": 2160,
        "bandwidth": 12_000_000,
        "average_bandwidth": 10_500_000,
        "codecs": "avc1.42e033,mp4a.40.2",
    },
    "1080p": {
        "width": 1920,
        "height": 1080,
        "bandwidth": 4_500_000,
        "average_bandwidth": 4_000_000,
        "codecs": "avc1.42e028,mp4a.40.2",
    },
    "720p": {
        "width": 1280,
        "height": 720,
        "bandwidth": 2_500_000,
        "average_bandwidth": 2_200_000,
        "codecs": "avc1.42e01f,mp4a.40.2",
    },
    "480p": {
        "width": 854,
        "height": 480,
        "bandwidth": 1_200_000,
        "average_bandwidth": 1_000_000,
        "codecs": "avc1.42e01e,mp4a.40.2",
    },
    "360p": {
        "width": 640,
        "height": 360,
        "bandwidth": 800_000,
        "average_bandwidth": 700_000,
        "codecs": "avc1.42e01e,mp4a.40.2",
    },
    "audio_hi": {
        "width": 320,
        "height": 180,
        "bandwidth": 128_000,
        "average_bandwidth": 128_000,
        "codecs": "mp4a.40.2",
    },
    "audio_en": {
        "width": 320,
        "height": 180,
        "bandwidth": 128_000,
        "average_bandwidth": 128_000,
        "codecs": "mp4a.40.2",
    },
}


def crc32_mpeg2(data: bytes) -> int:
    """Compute ISO/IEC 13818-1 MPEG-2 PSI CRC-32 (poly=0x04C11DB7, MSB-first, no final XOR)."""
    crc = 0xFFFFFFFF
    for byte in data:
        crc ^= byte << 24
        for _ in range(8):
            if crc & 0x80000000:
                crc = ((crc << 1) ^ 0x04C11DB7) & 0xFFFFFFFF
            else:
                crc = (crc << 1) & 0xFFFFFFFF
    return crc


class _BitWriter:
    """MSB-first bitstream accumulator for H.264 RBSP generation."""

    __slots__ = ("_buf", "_acc", "_bits")

    def __init__(self) -> None:
        self._buf = bytearray()
        self._acc = 0
        self._bits = 0

    def write_bits(self, value: int, nbits: int) -> None:
        if nbits == 0:
            return
        mask = (1 << nbits) - 1
        self._acc = (self._acc << nbits) | (value & mask)
        self._bits += nbits
        while self._bits >= 8:
            shift = self._bits - 8
            self._buf.append((self._acc >> shift) & 0xFF)
            self._acc &= (1 << shift) - 1
            self._bits = shift

    def write_ue(self, value: int) -> None:
        if value == 0:
            self.write_bits(1, 1)
            return
        code_num = value + 1
        bit_len = code_num.bit_length()
        self.write_bits(0, bit_len - 1)
        self.write_bits(code_num, bit_len)

    def write_se(self, value: int) -> None:
        if value == 0:
            self.write_ue(0)
        elif value > 0:
            self.write_ue(2 * value - 1)
        else:
            self.write_ue(-2 * value)

    def write_rbsp_trailing_bits(self) -> None:
        self.write_bits(1, 1)
        if self._bits > 0:
            self.write_bits(0, 8 - self._bits)

    def to_bytes(self) -> bytes:
        if self._bits > 0:
            self._buf.append((self._acc << (8 - self._bits)) & 0xFF)
            self._acc = 0
            self._bits = 0
        return bytes(self._buf)


def _rbsp_to_nal(nal_header: int, rbsp: bytes) -> bytes:
    """Wrap NAL header + RBSP with ISO/IEC 14496-10 emulation-prevention bytes (0x03)."""
    out = bytearray((0x00, 0x00, 0x00, 0x01, nal_header & 0xFF))
    zero_count = 0
    for byte in rbsp:
        if zero_count == 2 and byte <= 0x03:
            out.append(0x03)
            zero_count = 0
        out.append(byte)
        if byte == 0x00:
            zero_count += 1
        else:
            zero_count = 0
    return bytes(out)


def _rgb_to_limited_ycbcr(color_rgb: tuple[int, int, int]) -> tuple[int, int, int]:
    r, g, b = color_rgb
    if not (0 <= r <= 255 and 0 <= g <= 255 and 0 <= b <= 255):
        raise ValueError(f"RGB components must be in 0..255, got {color_rgb!r}")
    y = max(16, min(235, round(0.257 * r + 0.504 * g + 0.098 * b + 16)))
    cb = max(16, min(240, round(-0.148 * r - 0.291 * g + 0.439 * b + 128)))
    cr = max(16, min(240, round(0.439 * r - 0.368 * g - 0.071 * b + 128)))
    return y, cb, cr


def _choose_level_idc(mb_w: int, mb_h: int) -> int:
    total_mbs = mb_w * mb_h
    if total_mbs <= 1620:
        return 30  # Level 3.0
    if total_mbs <= 3600:
        return 31  # Level 3.1
    if total_mbs <= 8192:
        return 40  # Level 4.0
    return 51      # Level 5.1


@lru_cache(maxsize=64)
def _build_sps_nal(width: int, height: int) -> bytes:
    mb_w = (width + 15) // 16
    mb_h = (height + 15) // 16
    crop_right = (mb_w * 16 - width) // 2
    crop_bottom = (mb_h * 16 - height) // 2
    level_idc = _choose_level_idc(mb_w, mb_h)

    bw = _BitWriter()
    bw.write_bits(66, 8)         # profile_idc = Constrained Baseline
    bw.write_bits(0xE0, 8)       # constraint_set0..2_flag = 1
    bw.write_bits(level_idc, 8)
    bw.write_ue(0)               # seq_parameter_set_id
    bw.write_ue(4)               # log2_max_frame_num_minus4 -> MaxFrameNum = 256
    bw.write_ue(2)               # pic_order_cnt_type = 2
    bw.write_ue(1)               # max_num_ref_frames = 1
    bw.write_bits(0, 1)          # gaps_in_frame_num_value_allowed_flag
    bw.write_ue(mb_w - 1)        # pic_width_in_mbs_minus1
    bw.write_ue(mb_h - 1)        # pic_height_in_map_units_minus1
    bw.write_bits(1, 1)          # frame_mbs_only_flag
    bw.write_bits(1, 1)          # direct_8x8_inference_flag
    if crop_right > 0 or crop_bottom > 0:
        bw.write_bits(1, 1)      # frame_cropping_flag
        bw.write_ue(0)
        bw.write_ue(crop_right)
        bw.write_ue(0)
        bw.write_ue(crop_bottom)
    else:
        bw.write_bits(0, 1)
    # VUI parameters with explicit 30 fps timing info
    bw.write_bits(1, 1)          # vui_parameters_present_flag
    bw.write_bits(1, 1)          # aspect_ratio_info_present_flag
    bw.write_bits(1, 8)          # aspect_ratio_idc = 1 (1:1)
    bw.write_bits(0, 1)          # overscan_info_present_flag
    bw.write_bits(0, 1)          # video_signal_type_present_flag
    bw.write_bits(0, 1)          # chroma_loc_info_present_flag
    bw.write_bits(1, 1)          # timing_info_present_flag
    bw.write_bits(1000, 32)      # num_units_in_tick
    bw.write_bits(60000, 32)     # time_scale (60000 / (2 * 1000) = 30 fps)
    bw.write_bits(1, 1)          # fixed_frame_rate_flag
    bw.write_bits(0, 1)          # nal_hrd_parameters_present_flag
    bw.write_bits(0, 1)          # vcl_hrd_parameters_present_flag
    bw.write_bits(0, 1)          # pic_struct_present_flag
    bw.write_bits(0, 1)          # bitstream_restriction_flag
    bw.write_rbsp_trailing_bits()
    return _rbsp_to_nal(0x67, bw.to_bytes())


@lru_cache(maxsize=1)
def _build_pps_nal() -> bytes:
    bw = _BitWriter()
    bw.write_ue(0)               # pic_parameter_set_id
    bw.write_ue(0)               # seq_parameter_set_id
    bw.write_bits(0, 1)          # entropy_coding_mode_flag = CAVLC
    bw.write_bits(0, 1)          # bottom_field_pic_order_in_frame_present_flag
    bw.write_ue(0)               # num_slice_groups_minus1
    bw.write_ue(0)               # num_ref_idx_l0_default_active_minus1
    bw.write_ue(0)               # num_ref_idx_l1_default_active_minus1
    bw.write_bits(0, 1)          # weighted_pred_flag
    bw.write_bits(0, 2)          # weighted_bipred_idc
    bw.write_se(2)               # pic_init_qp_minus26 = +2 -> QPy = 28
    bw.write_se(0)               # pic_init_qs_minus26
    bw.write_se(-6)              # chroma_qp_index_offset = -6 -> QPc = 22
    bw.write_bits(0, 1)          # deblocking_filter_control_present_flag
    bw.write_bits(0, 1)          # constrained_intra_pred_flag
    bw.write_bits(0, 1)          # redundant_pic_cnt_present_flag
    bw.write_rbsp_trailing_bits()
    return _rbsp_to_nal(0x68, bw.to_bytes())


_AUD_NAL = b"\x00\x00\x00\x01\x09\xf0"


def _write_cavlc_single_dc_level(bw: _BitWriter, dc: int, is_chroma: bool) -> None:
    """Encode a single DC coefficient at position 0 (with 0 trailing AC coefficients)."""
    if dc == 0:
        if is_chroma:
            bw.write_bits(0b01, 2)   # Table 9-5 (nC=-1): TotalCoeff=0, T1=0
        else:
            bw.write_bits(0b1, 1)    # Table 9-5 (nC=0): TotalCoeff=0, T1=0
        return

    sign = 1 if dc < 0 else 0
    abs_dc = abs(dc)
    if abs_dc == 1:
        if is_chroma:
            bw.write_bits(0b1, 1)    # Table 9-5 (nC=-1): TotalCoeff=1, T1=1
        else:
            bw.write_bits(0b01, 2)   # Table 9-5 (nC=0): TotalCoeff=1, T1=1
        bw.write_bits(sign, 1)       # trailing_ones_sign_flag
        bw.write_bits(0b1, 1)        # total_zeros = 0 (Table 9-7 / 9-9(a))
        return

    # |dc| >= 2 -> TotalCoeff = 1, T1 = 0
    if is_chroma:
        bw.write_bits(0b000111, 6)   # Table 9-5 (nC=-1): TotalCoeff=1, T1=0
    else:
        bw.write_bits(0b000101, 6)   # Table 9-5 (nC=0): TotalCoeff=1, T1=0

    # suffixLength = 0 level encoding (ITU-T H.264 §9.2.2)
    # Note: abs_dc >= 2 here and T1 == 0 < 3, so decoder adds 2 to levelCode; subtract 2 on encode.
    level_code = (abs_dc - 2) * 2 + sign
    if level_code <= 13:
        bw.write_bits(0, level_code)
        bw.write_bits(1, 1)
    elif level_code <= 29:
        bw.write_bits(0, 14)
        bw.write_bits(1, 1)
        bw.write_bits(level_code - 14, 4)
    else:
        bw.write_bits(0, 15)
        bw.write_bits(1, 1)
        bw.write_bits(level_code - 30, 12)

    bw.write_bits(0b1, 1)            # total_zeros = 0 (no run_before when zerosLeft == 0)


@lru_cache(maxsize=64)
def _build_idr_au_bytes(
    width: int,
    height: int,
    color_rgb: tuple[int, int, int],
    idr_pic_id: int,
) -> bytes:
    mb_w = (width + 15) // 16
    mb_h = (height + 15) // 16
    total_mbs = mb_w * mb_h
    y0, cb0, cr0 = _rgb_to_limited_ycbcr(color_rgb)

    bw = _BitWriter()
    # Slice header (I slice)
    bw.write_ue(0)                   # first_mb_in_slice
    bw.write_ue(7)                   # slice_type = I (all slices I)
    bw.write_ue(0)                   # pic_parameter_set_id
    bw.write_bits(0, 8)              # frame_num = 0
    bw.write_ue(idr_pic_id)          # idr_pic_id
    bw.write_bits(0, 1)              # no_output_of_prior_pics_flag
    bw.write_bits(0, 1)              # long_term_reference_flag
    bw.write_se(0)                   # slice_qp_delta = 0 -> QPy=28, QPc=22

    # MB 0: I_16x16_2_2_1 (mb_type=23 -> DC pred, CbpChroma=2, CbpLuma=15)
    bw.write_ue(23)
    bw.write_ue(0)                   # intra_chroma_pred_mode = 0 (DC)
    bw.write_se(0)                   # mb_qp_delta = 0

    # Residual for MB 0: Luma DC, 16 Luma AC (all 0), Cb DC, Cr DC, 8 Chroma AC (all 0)
    _write_cavlc_single_dc_level(bw, y0 - 128, is_chroma=False)
    bw.write_bits(0xFFFF, 16)        # 16 Intra16x16AC blocks, TotalCoeff=0 ('1' each)
    _write_cavlc_single_dc_level(bw, cb0 - 128, is_chroma=True)
    _write_cavlc_single_dc_level(bw, cr0 - 128, is_chroma=True)
    bw.write_bits(0xFF, 8)           # 8 ChromaAC blocks, TotalCoeff=0 ('1' each)

    # MBs 1 .. total_mbs - 1: I_16x16_2_0_0 (mb_type=3='00100', chroma=0='1', qp=0='1',
    # Intra16x16DCLevel coeff_token=0='1') -> 0b00100111 (8 bits = 0x27)
    remaining = total_mbs - 1
    if remaining > 0:
        mb_pattern = 0b00100111
        batch_8 = 0x2727272727272727
        while remaining >= 8:
            bw.write_bits(batch_8, 64)
            remaining -= 8
        while remaining > 0:
            bw.write_bits(mb_pattern, 8)
            remaining -= 1

    bw.write_rbsp_trailing_bits()
    idr_nal = _rbsp_to_nal(0x65, bw.to_bytes())
    return _AUD_NAL + _build_sps_nal(width, height) + _build_pps_nal() + idr_nal


@lru_cache(maxsize=256)
def _build_p_skip_au_bytes(width: int, height: int, frame_num: int) -> bytes:
    mb_w = (width + 15) // 16
    mb_h = (height + 15) // 16
    total_mbs = mb_w * mb_h

    bw = _BitWriter()
    bw.write_ue(0)                   # first_mb_in_slice
    bw.write_ue(0)                   # slice_type = P
    bw.write_ue(0)                   # pic_parameter_set_id
    bw.write_bits(frame_num & 0xFF, 8)
    bw.write_bits(0, 1)              # num_ref_idx_active_override_flag
    bw.write_bits(0, 1)              # ref_pic_list_modification_flag_l0
    bw.write_bits(0, 1)              # adaptive_ref_pic_marking_mode_flag
    bw.write_se(0)                   # slice_qp_delta
    bw.write_ue(total_mbs)           # mb_skip_run = all MBs skipped (0 MV, ref 0)
    bw.write_rbsp_trailing_bits()
    return _AUD_NAL + _rbsp_to_nal(0x41, bw.to_bytes())


def _encode_pts(pts: int, prefix: int = 0x20) -> bytes:
    pts &= 0x1FFFFFFFF
    return bytes((
        prefix | (((pts >> 30) & 0x07) << 1) | 0x01,
        (pts >> 22) & 0xFF,
        (((pts >> 15) & 0x7F) << 1) | 0x01,
        (pts >> 7) & 0xFF,
        ((pts & 0x7F) << 1) | 0x01,
    ))


def _encode_pcr(pcr_base: int, pcr_ext: int = 0) -> bytes:
    pcr_base &= 0x1FFFFFFFF
    pcr_ext &= 0x1FF
    return bytes((
        (pcr_base >> 25) & 0xFF,
        (pcr_base >> 17) & 0xFF,
        (pcr_base >> 9) & 0xFF,
        (pcr_base >> 1) & 0xFF,
        ((pcr_base & 1) << 7) | 0x7E | ((pcr_ext >> 8) & 1),
        pcr_ext & 0xFF,
    ))


def _build_pat_packet(cc: int) -> bytes:
    section_body = bytes((
        0x00,        # table_id = PAT
        0xB0, 0x0D,  # section_syntax_indicator=1, section_length=13
        0x00, 0x01,  # transport_stream_id = 1
        0xC1,        # version=0, current_next=1
        0x00, 0x00,  # section_number, last_section_number
        0x00, 0x01,  # program_number = 1
        0xF0, 0x00,  # reserved(111) + program_map_PID = 0x1000
    ))
    crc = struct.pack(">I", crc32_mpeg2(section_body))
    header = bytes((TS_SYNC_BYTE, 0x40, 0x00, 0x10 | (cc & 0x0F), 0x00))
    pkt = header + section_body + crc
    return pkt + (b"\xFF" * (TS_PACKET_SIZE - len(pkt)))


def _build_pmt_packet(cc: int) -> bytes:
    section_body = bytes((
        0x02,        # table_id = PMT
        0xB0, 0x17,  # section_syntax_indicator=1, section_length=23
        0x00, 0x01,  # program_number = 1
        0xC1,        # version=0, current_next=1
        0x00, 0x00,  # section_number, last_section_number
        0xE1, 0x00,  # reserved(111) + PCR_PID = 0x0100
        0xF0, 0x00,  # program_info_length = 0
        VIDEO_STREAM_TYPE_H264, 0xE1, 0x00, 0xF0, 0x00,
        AUDIO_STREAM_TYPE_ADTS_AAC, 0xE1, 0x01, 0xF0, 0x00,
    ))
    crc = struct.pack(">I", crc32_mpeg2(section_body))
    header = bytes((TS_SYNC_BYTE, 0x50, 0x00, 0x10 | (cc & 0x0F), 0x00))
    pkt = header + section_body + crc
    return pkt + (b"\xFF" * (TS_PACKET_SIZE - len(pkt)))


def _packetize_pes(
    pid: int,
    pes_data: bytes,
    cc: int,
    pcr_base: int | None = None,
    random_access: bool = False,
) -> tuple[list[bytes], int]:
    packets: list[bytes] = []
    offset = 0
    total = len(pes_data)
    first = True

    while offset < total:
        remaining = total - offset
        want_pcr = first and pcr_base is not None
        want_rai = first and random_access
        pusi_flag = 0x40 if first else 0x00
        pid_hi = pusi_flag | ((pid >> 8) & 0x1F)
        pid_lo = pid & 0xFF

        if remaining >= 184 and not want_pcr and not want_rai:
            header = bytes((TS_SYNC_BYTE, pid_hi, pid_lo, 0x10 | (cc & 0x0F)))
            packets.append(header + pes_data[offset : offset + 184])
            offset += 184
        else:
            min_af_payload = (1 + (6 if want_pcr else 0)) if (want_pcr or want_rai) else 0
            max_chunk = 183 - min_af_payload
            chunk_len = min(remaining, max_chunk)
            af_len = 183 - chunk_len

            header = bytes((TS_SYNC_BYTE, pid_hi, pid_lo, 0x30 | (cc & 0x0F)))
            if af_len == 0:
                af = b"\x00"
            else:
                flags = (0x40 if want_rai else 0x00) | (0x10 if want_pcr else 0x00)
                pcr_bytes = _encode_pcr(pcr_base) if want_pcr and pcr_base is not None else b""
                stuff_len = af_len - 1 - len(pcr_bytes)
                af = bytes((af_len, flags)) + pcr_bytes + (b"\xFF" * stuff_len)

            packets.append(header + af + pes_data[offset : offset + chunk_len])
            offset += chunk_len

        cc = (cc + 1) & 0x0F
        first = False

    return packets, cc


def build_mpeg_ts_segment(
    width: int,
    height: int,
    duration_sec: float = 2.0,
    seq: int = 0,
    color_rgb: tuple[int, int, int] = (16, 132, 200),
) -> bytes:
    """Synthesize a valid 188-byte aligned MPEG-TS segment with H.264 video & ADTS AAC audio."""
    if width < 16 or height < 16 or width % 2 != 0 or height % 2 != 0:
        raise ValueError(f"Width and height must be even integers >= 16, got {width}x{height}")
    if duration_sec <= 0:
        raise ValueError(f"duration_sec must be > 0, got {duration_sec}")
    if seq < 0:
        raise ValueError(f"seq must be >= 0, got {seq}")

    start_pts = (CLOCK_90KHZ + round(seq * duration_sec * CLOCK_90KHZ)) & 0x1FFFFFFFF
    num_video_frames = max(1, round(duration_sec * VIDEO_FPS))
    num_audio_frames = max(1, round(duration_sec * AUDIO_SAMPLE_RATE / AUDIO_SAMPLES_PER_FRAME))

    # Build chronological event timeline: (pts, kind, payload_index)
    events: list[tuple[int, int, int]] = []
    for frame_idx in range(num_video_frames):
        pts = (start_pts + frame_idx * VIDEO_TICKS_PER_FRAME) & 0x1FFFFFFFF
        events.append((pts, 0, frame_idx))

    audio_batches: list[tuple[int, int]] = []
    for a_idx in range(0, num_audio_frames, AUDIO_FRAMES_PER_PES_BATCH):
        batch_count = min(AUDIO_FRAMES_PER_PES_BATCH, num_audio_frames - a_idx)
        pts = (start_pts + a_idx * AUDIO_TICKS_PER_FRAME) & 0x1FFFFFFFF
        batch_idx = len(audio_batches)
        audio_batches.append((pts, batch_count))
        events.append((pts, 1, batch_idx))

    events.sort(key=lambda item: (item[0], item[1], item[2]))

    out_packets: list[bytes] = [_build_pat_packet(0), _build_pmt_packet(0)]
    video_cc = 0
    audio_cc = 0
    idr_pic_id = seq & 0xFFFF

    for pts, kind, idx in events:
        if kind == 0:
            if idx == 0:
                au = _build_idr_au_bytes(width, height, color_rgb, idr_pic_id)
            else:
                au = _build_p_skip_au_bytes(width, height, idx & 0xFF)
            pes = b"\x00\x00\x01\xE0\x00\x00\x80\x80\x05" + _encode_pts(pts) + au
            include_pcr = (idx % 3 == 0)
            pcr_base = (pts - 1800) & 0x1FFFFFFFF if include_pcr else None
            pkts, video_cc = _packetize_pes(
                VIDEO_PID,
                pes,
                video_cc,
                pcr_base=pcr_base,
                random_access=(idx == 0),
            )
            out_packets.extend(pkts)
        else:
            _, batch_count = audio_batches[idx]
            payload = ADTS_SILENT_FRAME * batch_count
            pes_len = 8 + len(payload)
            pes = (
                b"\x00\x00\x01\xC0"
                + struct.pack(">H", pes_len)
                + b"\x80\x80\x05"
                + _encode_pts(pts)
                + payload
            )
            pkts, audio_cc = _packetize_pes(AUDIO_PID, pes, audio_cc)
            out_packets.extend(pkts)

    return b"".join(out_packets)


def build_master_playlist(channel_id: str, base_url: str = "") -> str:
    """Build an RFC 8216 HLS master playlist with 1080p/720p/360p, audio, and subtitles."""
    prefix = base_url.rstrip("/")
    lines = [
        "#EXTM3U",
        "#EXT-X-VERSION:3",
        "#EXT-X-INDEPENDENT-SEGMENTS",
        (
            f'#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Hindi",LANGUAGE="hi",'
            f'DEFAULT=YES,AUTOSELECT=YES,URI="{prefix}/hls/variant/{channel_id}/audio_hi.m3u8"'
        ),
        (
            f'#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en",'
            f'DEFAULT=NO,AUTOSELECT=YES,URI="{prefix}/hls/variant/{channel_id}/audio_en.m3u8"'
        ),
        (
            f'#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en",'
            f'DEFAULT=YES,AUTOSELECT=YES,FORCED=NO,URI="{prefix}/hls/variant/{channel_id}/sub_en.m3u8"'
        ),
        (
            f'#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Hindi",LANGUAGE="hi",'
            f'DEFAULT=NO,AUTOSELECT=YES,FORCED=NO,URI="{prefix}/hls/variant/{channel_id}/sub_hi.m3u8"'
        ),
    ]
    for profile in ("1080p", "720p", "360p"):
        spec = PROFILE_SPECS[profile]
        lines.append(
            f'#EXT-X-STREAM-INF:BANDWIDTH={spec["bandwidth"]},'
            f'AVERAGE-BANDWIDTH={spec["average_bandwidth"]},'
            f'RESOLUTION={spec["width"]}x{spec["height"]},'
            f'FRAME-RATE=30.000,CODECS="{spec["codecs"]}",'
            f'AUDIO="audio",SUBTITLES="subs"'
        )
        lines.append(f"{prefix}/hls/variant/{channel_id}/{profile}.m3u8")
    return "\n".join(lines) + "\n"


def build_media_playlist(
    channel_id: str,
    profile: str,
    seq_start: int = 0,
    count: int = 3,
    is_live: bool = True,
    base_url: str = "",
) -> str:
    """Build an HLS media playlist for a video, audio, or subtitle profile."""
    if seq_start < 0 or count <= 0:
        raise ValueError(f"Invalid seq_start={seq_start}, count={count}")

    prefix = base_url.rstrip("/")
    lines = [
        "#EXTM3U",
        "#EXT-X-VERSION:3",
        "#EXT-X-TARGETDURATION:2",
        f"#EXT-X-MEDIA-SEQUENCE:{seq_start}",
    ]
    if not is_live:
        lines.append("#EXT-X-PLAYLIST-TYPE:VOD")

    is_sub = profile.startswith("sub_")
    lang = profile.split("_", 1)[1] if is_sub and "_" in profile else "en"

    for offset in range(count):
        seq = seq_start + offset
        lines.append("#EXTINF:2.000,")
        if is_sub:
            lines.append(f"{prefix}/hls/sub/{channel_id}/{lang}/{seq}.vtt")
        else:
            lines.append(f"{prefix}/hls/seg/{channel_id}/{profile}/{seq}.ts")

    if not is_live:
        lines.append("#EXT-X-ENDLIST")

    return "\n".join(lines) + "\n"


def build_webvtt_segment(channel_id: str, lang: str, seq: int) -> str:
    """Build a WebVTT subtitle segment with X-TIMESTAMP-MAP aligned to MPEG-TS 90 kHz PTS."""
    if seq < 0:
        raise ValueError(f"seq must be >= 0, got {seq}")
    pts_start = (CLOCK_90KHZ + seq * 2 * CLOCK_90KHZ) & 0x1FFFFFFFF
    lang_norm = lang.strip().lower()
    if lang_norm == "hi":
        cue_text = f"[LuminaTV] {channel_id} (हिन्दी) - लाइव सेगमेंट #{seq}"
    else:
        cue_text = f"[LuminaTV] {channel_id} ({lang_norm.upper()}) - Live Segment #{seq}"
    return (
        "WEBVTT\n"
        f"X-TIMESTAMP-MAP=MPEGTS:{pts_start},LOCAL:00:00:00.000\n\n"
        "1\n"
        "00:00:00.000 --> 00:00:01.900\n"
        f"{cue_text}\n"
    )
