"""Thread-safe pure-Python HTTP/1.1 mock IPTV/EPG/Xtream/HLS protocol server."""

from __future__ import annotations

from collections import deque
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import re
import threading
from typing import Any
from urllib.parse import parse_qs, unquote, urlparse

from e2e.fixtures.catalog_data import (
    CHANNEL_BY_ID,
    CHANNEL_BY_STREAM_ID,
    STANDARD_CHANNELS,
    build_rest_epg,
    build_rest_v1_channels,
    build_rest_v2_wrapped,
    build_rest_v3_custom_schema,
    build_xtream_auth_info,
    build_xtream_live_categories,
    build_xtream_live_streams,
    build_xtream_short_epg,
    generate_empty_xmltv,
    generate_ist_xmltv,
    generate_malformed_edges_m3u,
    generate_scale_m3u,
    generate_standard_m3u,
)
from e2e.fixtures.hls_synth import (
    PROFILE_SPECS,
    build_master_playlist,
    build_media_playlist,
    build_mpeg_ts_segment,
    build_webvtt_segment,
)

_HLS_MASTER_RE = re.compile(r"^/hls/master/([^/]+)\.m3u8$")
_HLS_VARIANT_RE = re.compile(r"^/hls/variant/([^/]+)/([^/]+)\.m3u8$")
_HLS_SEG_RE = re.compile(r"^/hls/seg/([^/]+)/([^/]+)/(\d+)\.ts$")
_HLS_SUB_RE = re.compile(r"^/hls/sub/([^/]+)/([^/]+)/(\d+)\.vtt$")
_HLS_FLAKY_RE = re.compile(r"^/hls/flaky/([^/]+)\.m3u8$")
_HLS_HEADER_GATED_RE = re.compile(r"^/hls/header_gated/([^/]+)\.m3u8$")
_XTREAM_LIVE_RE = re.compile(r"^/live/([^/]+)/([^/]+)/([^/]+)\.(m3u8|ts)$")
_LOGO_SVG_RE = re.compile(r"^/logos/([^/]+)\.svg$")

_DISCONNECT_ERRORS = (BrokenPipeError, ConnectionResetError, ConnectionAbortedError)


class _ReusableThreadingHTTPServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True
    request_queue_size = 64

    def __init__(self, server_address: tuple[str, int], handler_cls: type[BaseHTTPRequestHandler], owner: "MockIptvServer") -> None:
        self.owner = owner
        super().__init__(server_address, handler_cls)

    def handle_error(self, request: Any, client_address: Any) -> None:
        import sys

        _, exc, _ = sys.exc_info()
        if isinstance(exc, _DISCONNECT_ERRORS):
            return
        if not self.owner.quiet:
            super().handle_error(request, client_address)


class _MockHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    @property
    def owner(self) -> "MockIptvServer":
        return self.server.owner  # type: ignore[attr-defined]

    def log_message(self, format: str, *args: Any) -> None:
        if not self.owner.quiet:
            super().log_message(format, *args)

    def log_error(self, format: str, *args: Any) -> None:
        if not self.owner.quiet:
            super().log_error(format, *args)

    def finish(self) -> None:
        try:
            super().finish()
        except _DISCONNECT_ERRORS:
            pass

    def _request_base_url(self) -> str:
        host_hdr = self.headers.get("Host")
        if host_hdr:
            return f"http://{host_hdr.strip()}"
        return self.owner.base_url

    def _safe_write(self, data: bytes) -> bool:
        try:
            self.wfile.write(data)
            return True
        except _DISCONNECT_ERRORS:
            self.close_connection = True
            return False

    def _send_bytes(
        self,
        status: int,
        body: bytes,
        content_type: str,
        *,
        head_only: bool = False,
        extra_headers: dict[str, str] | None = None,
    ) -> None:
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        if extra_headers:
            for key, val in extra_headers.items():
                self.send_header(key, val)
        self.end_headers()
        if not head_only and body:
            self._safe_write(body)

    def _send_json(
        self,
        status: int,
        payload: Any,
        *,
        head_only: bool = False,
        extra_headers: dict[str, str] | None = None,
    ) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self._send_bytes(
            status,
            body,
            "application/json; charset=utf-8",
            head_only=head_only,
            extra_headers=extra_headers,
        )

    def _send_text(
        self,
        status: int,
        text: str,
        content_type: str,
        *,
        head_only: bool = False,
        extra_headers: dict[str, str] | None = None,
    ) -> None:
        self._send_bytes(
            status,
            text.encode("utf-8"),
            content_type,
            head_only=head_only,
            extra_headers=extra_headers,
        )

    def _record_request(self, method: str, path: str, query_str: str) -> None:
        if path in ("/health", "/debug/requests"):
            return
        self.owner.record_request({
            "timestamp_utc": datetime.now(timezone.utc).isoformat(),
            "method": method,
            "path": path,
            "query": query_str,
            "headers": {k: v for k, v in self.headers.items()},
        })

    def _authorize_rest(self, query: dict[str, list[str]]) -> tuple[bool, int, dict[str, str] | None]:
        provided: str | None = None
        api_key_hdr = self.headers.get("X-API-Key")
        auth_hdr = self.headers.get("Authorization")
        query_keys = query.get("api_key")

        if api_key_hdr is not None:
            provided = api_key_hdr.strip()
        elif auth_hdr is not None:
            parts = auth_hdr.strip().split(None, 1)
            if len(parts) == 2 and parts[0].lower() == "bearer":
                provided = parts[1].strip()
            else:
                return False, 403, {"error": "invalid_api_key"}
        elif query_keys:
            provided = query_keys[0].strip()

        if not provided:
            return False, 401, {"error": "missing_api_key"}
        if provided != self.owner.api_key:
            return False, 403, {"error": "invalid_api_key"}
        return True, 200, None

    def do_HEAD(self) -> None:
        self._dispatch(head_only=True)

    def do_GET(self) -> None:
        self._dispatch(head_only=False)

    def do_DELETE(self) -> None:
        parsed = urlparse(self.path)
        if parsed.path == "/debug/requests":
            self.owner.clear_request_log()
            self._send_json(200, {"cleared": True})
            return
        self._send_json(404, {"error": "not_found", "path": parsed.path})

    def _dispatch(self, *, head_only: bool) -> None:
        parsed = urlparse(self.path)
        path = parsed.path
        query = parse_qs(parsed.query, keep_blank_values=True)
        req_base = self._request_base_url()

        self._record_request("HEAD" if head_only else "GET", path, parsed.query)

        # Diagnostics
        if path == "/health":
            self._send_json(
                200,
                {
                    "status": "ok",
                    "channels": len(STANDARD_CHANNELS),
                    "base_url": req_base,
                },
                head_only=head_only,
            )
            return

        if path == "/debug/requests":
            items = self.owner.get_request_log()
            self._send_json(
                200,
                {"count": len(items), "requests": items},
                head_only=head_only,
            )
            return

        # REST JSON endpoints
        if path in (
            "/api/v1/channels",
            "/api/v2/wrapped-channels",
            "/api/v3/custom-schema-channels",
            "/api/v1/epg",
        ):
            ok, status, err_payload = self._authorize_rest(query)
            if not ok:
                self._send_json(status, err_payload, head_only=head_only)
                return
            if path == "/api/v1/channels":
                self._send_json(200, build_rest_v1_channels(req_base), head_only=head_only)
            elif path == "/api/v2/wrapped-channels":
                self._send_json(200, build_rest_v2_wrapped(req_base), head_only=head_only)
            elif path == "/api/v3/custom-schema-channels":
                self._send_json(200, build_rest_v3_custom_schema(req_base), head_only=head_only)
            else:
                self._send_json(200, build_rest_epg(), head_only=head_only)
            return

        # M3U & XMLTV endpoints
        if path == "/m3u/india_standard.m3u":
            self._send_text(
                200,
                generate_standard_m3u(req_base, include_epg_header=True),
                "audio/x-mpegurl; charset=utf-8",
                head_only=head_only,
            )
            return

        if path == "/m3u/no_epg.m3u":
            self._send_text(
                200,
                generate_standard_m3u(req_base, include_epg_header=False),
                "audio/x-mpegurl; charset=utf-8",
                head_only=head_only,
            )
            return

        if path == "/m3u/malformed_edges.m3u":
            self._send_text(
                200,
                generate_malformed_edges_m3u(req_base),
                "audio/x-mpegurl; charset=utf-8",
                head_only=head_only,
            )
            return

        if path == "/m3u/scale_10k.m3u":
            count_raw = query.get("count", ["10500"])[0]
            try:
                count = max(1, int(count_raw))
            except ValueError:
                self._send_json(400, {"error": "invalid_count"}, head_only=head_only)
                return

            if head_only:
                self.send_response(200)
                self.send_header("Content-Type", "audio/x-mpegurl; charset=utf-8")
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                return

            self.send_response(200)
            self.send_header("Content-Type", "audio/x-mpegurl; charset=utf-8")
            self.send_header("Transfer-Encoding", "chunked")
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            try:
                for chunk in generate_scale_m3u(count=count, base_url=req_base):
                    raw = chunk.encode("utf-8")
                    if not raw:
                        continue
                    frame = f"{len(raw):x}\r\n".encode("ascii") + raw + b"\r\n"
                    self.wfile.write(frame)
                self.wfile.write(b"0\r\n\r\n")
                self.wfile.flush()
            except _DISCONNECT_ERRORS:
                self.close_connection = True
            return

        if path == "/epg/india_ist.xml":
            self._send_text(
                200,
                generate_ist_xmltv(base_url=req_base),
                "application/xml; charset=utf-8",
                head_only=head_only,
            )
            return

        if path == "/epg/empty.xml":
            self._send_text(
                200,
                generate_empty_xmltv(),
                "application/xml; charset=utf-8",
                head_only=head_only,
            )
            return

        # Xtream Codes endpoints
        if path == "/player_api.php":
            user = query.get("username", [""])[0]
            pwd = query.get("password", [""])[0]
            action = query.get("action", [""])[0]
            valid = (user == self.owner.xtream_user and pwd == self.owner.xtream_pass)

            if not valid:
                self._send_json(
                    200,
                    build_xtream_auth_info(user, pwd, self.owner.host, self.owner.port, valid=False),
                    head_only=head_only,
                )
                return

            if not action:
                self._send_json(
                    200,
                    build_xtream_auth_info(user, pwd, self.owner.host, self.owner.port, valid=True),
                    head_only=head_only,
                )
            elif action == "get_live_categories":
                self._send_json(200, build_xtream_live_categories(), head_only=head_only)
            elif action == "get_live_streams":
                cat_id = query.get("category_id", [None])[0]
                self._send_json(
                    200,
                    build_xtream_live_streams(category_id=cat_id, base_url=req_base),
                    head_only=head_only,
                )
            elif action == "get_short_epg":
                sid_raw = query.get("stream_id", ["0"])[0]
                try:
                    sid = int(sid_raw)
                except ValueError:
                    sid = 0
                self._send_json(200, build_xtream_short_epg(sid), head_only=head_only)
            else:
                self._send_json(400, {"error": "unsupported_action", "action": action}, head_only=head_only)
            return

        if path == "/xmltv.php":
            user = query.get("username", [""])[0]
            pwd = query.get("password", [""])[0]
            if user != self.owner.xtream_user or pwd != self.owner.xtream_pass:
                self._send_json(403, {"error": "invalid_xtream_credentials"}, head_only=head_only)
                return
            self._send_text(
                200,
                generate_ist_xmltv(base_url=req_base),
                "application/xml; charset=utf-8",
                head_only=head_only,
            )
            return

        m_xlive = _XTREAM_LIVE_RE.match(path)
        if m_xlive:
            user, pwd, raw_id, ext = (unquote(g) for g in m_xlive.groups())
            if user != self.owner.xtream_user or pwd != self.owner.xtream_pass:
                self._send_json(403, {"error": "invalid_xtream_credentials"}, head_only=head_only)
                return
            ch = CHANNEL_BY_STREAM_ID.get(int(raw_id)) if raw_id.isdigit() else CHANNEL_BY_ID.get(raw_id)
            if ch is None:
                self._send_json(404, {"error": "unknown_stream", "id": raw_id}, head_only=head_only)
                return
            if ext == "ts":
                ts_bytes = build_mpeg_ts_segment(1280, 720, duration_sec=2.0, seq=0, color_rgb=ch.color_rgb)
                self._send_bytes(200, ts_bytes, "video/mp2t", head_only=head_only)
            else:
                self._send_text(
                    200,
                    build_master_playlist(ch.id, base_url=req_base),
                    "application/vnd.apple.mpegurl; charset=utf-8",
                    head_only=head_only,
                )
            return

        # HLS & Fault-injection endpoints
        m_master = _HLS_MASTER_RE.match(path)
        if m_master:
            channel_id = unquote(m_master.group(1))
            self._send_text(
                200,
                build_master_playlist(channel_id, base_url=req_base),
                "application/vnd.apple.mpegurl; charset=utf-8",
                head_only=head_only,
            )
            return

        m_var = _HLS_VARIANT_RE.match(path)
        if m_var:
            channel_id = unquote(m_var.group(1))
            profile = unquote(m_var.group(2))
            try:
                seq_start = int(query.get("seq_start", ["0"])[0])
                count = int(query.get("count", ["3"])[0])
                if seq_start < 0 or count <= 0:
                    raise ValueError(f"Invalid seq_start={seq_start}, count={count}")
                is_live = query.get("vod", ["0"])[0] != "1"
                playlist = build_media_playlist(
                    channel_id,
                    profile,
                    seq_start=seq_start,
                    count=count,
                    is_live=is_live,
                    base_url=req_base,
                )
            except ValueError as exc:
                self._send_json(
                    400,
                    {"error": "invalid_playlist_params", "detail": str(exc)},
                    head_only=head_only,
                )
                return
            self._send_text(
                200,
                playlist,
                "application/vnd.apple.mpegurl; charset=utf-8",
                head_only=head_only,
            )
            return

        m_seg = _HLS_SEG_RE.match(path)
        if m_seg:
            channel_id = unquote(m_seg.group(1))
            profile = unquote(m_seg.group(2))
            seq = int(m_seg.group(3))
            spec = PROFILE_SPECS.get(profile)
            if spec is not None:
                width = int(spec["width"])  # type: ignore[arg-type]
                height = int(spec["height"])  # type: ignore[arg-type]
            elif profile.startswith("audio_"):
                width, height = 320, 180
            else:
                width, height = 1280, 720
            ch = CHANNEL_BY_ID.get(channel_id)
            color_rgb = ch.color_rgb if ch is not None else (16, 132, 200)
            ts_bytes = build_mpeg_ts_segment(width, height, duration_sec=2.0, seq=seq, color_rgb=color_rgb)
            self._send_bytes(200, ts_bytes, "video/mp2t", head_only=head_only)
            return

        m_sub = _HLS_SUB_RE.match(path)
        if m_sub:
            channel_id = unquote(m_sub.group(1))
            lang = unquote(m_sub.group(2))
            seq = int(m_sub.group(3))
            vtt = build_webvtt_segment(channel_id, lang, seq)
            self._send_text(200, vtt, "text/vtt; charset=utf-8", head_only=head_only)
            return

        m_flaky = _HLS_FLAKY_RE.match(path)
        if m_flaky:
            channel_id = unquote(m_flaky.group(1))
            attempt = self.owner.increment_flaky(channel_id)
            if attempt <= self.owner.flaky_fail_count:
                self._send_json(
                    503,
                    {"error": "temporary_unavailable", "channel_id": channel_id, "attempt": attempt},
                    head_only=head_only,
                    extra_headers={"Retry-After": "1"},
                )
            else:
                self._send_text(
                    200,
                    build_master_playlist(channel_id, base_url=req_base),
                    "application/vnd.apple.mpegurl; charset=utf-8",
                    head_only=head_only,
                )
            return

        m_gated = _HLS_HEADER_GATED_RE.match(path)
        if m_gated:
            channel_id = unquote(m_gated.group(1))
            ua = self.headers.get("User-Agent", "")
            ref = self.headers.get("Referer", "")
            require_token = query.get("require_token", ["0"])[0] == "1"
            token = self.headers.get("X-Custom-Token", "")
            ok_headers = (ua == "LuminaTV-Player/1.0" and ref == "https://lumina.example.in/")
            if require_token:
                ok_headers = ok_headers and (token == "lumina-channel-secret")
            if not ok_headers:
                self._send_json(
                    403,
                    {"error": "forbidden_missing_or_invalid_headers"},
                    head_only=head_only,
                )
            else:
                self._send_text(
                    200,
                    build_master_playlist(channel_id, base_url=req_base),
                    "application/vnd.apple.mpegurl; charset=utf-8",
                    head_only=head_only,
                )
            return

        if path == "/hls/always_fail.m3u8":
            code_raw = query.get("code", ["503"])[0]
            try:
                status_code = int(code_raw)
                if status_code not in (404, 500, 502, 503, 504):
                    status_code = 503
            except ValueError:
                status_code = 503
            self._send_json(
                status_code,
                {"error": "upstream_unavailable", "code": status_code},
                head_only=head_only,
            )
            return

        if path == "/hls/slow.m3u8":
            delay_raw = query.get("delay", [str(self.owner.slow_default_delay)])[0]
            try:
                delay = max(0.0, min(30.0, float(delay_raw)))
            except ValueError:
                delay = self.owner.slow_default_delay
            if delay > 0:
                self.owner.wait_or_stop(delay)
            self._send_text(
                200,
                build_master_playlist("slow", base_url=req_base),
                "application/vnd.apple.mpegurl; charset=utf-8",
                head_only=head_only,
            )
            return

        m_logo = _LOGO_SVG_RE.match(path)
        if m_logo:
            name = unquote(m_logo.group(1))
            ch = CHANNEL_BY_ID.get(name)
            r, g, b = ch.color_rgb if ch is not None else (56, 189, 248)
            label = (ch.name[:2] if ch is not None else name[:2]).upper()
            svg = (
                f'<svg xmlns="http://www.w3.org/2000/svg" width="96" height="96" viewBox="0 0 96 96">'
                f'<rect width="96" height="96" rx="16" fill="rgb({r},{g},{b})"/>'
                f'<text x="48" y="58" text-anchor="middle" font-family="sans-serif" '
                f'font-size="32" font-weight="bold" fill="#FFFFFF">{label}</text>'
                f"</svg>\n"
            )
            self._send_text(200, svg, "image/svg+xml; charset=utf-8", head_only=head_only)
            return

        self._send_json(404, {"error": "not_found", "path": path}, head_only=head_only)


class MockIptvServer:
    """Self-contained HTTP/1.1 mock IPTV, XMLTV, Xtream, and HLS server."""

    def __init__(
        self,
        host: str = "127.0.0.1",
        port: int = 18080,
        api_key: str = "lumina-test-key",
        xtream_user: str = "lumina_user",
        xtream_pass: str = "lumina_pass",
        flaky_fail_count: int = 2,
        slow_default_delay: float = 2.0,
        max_request_log: int = 500,
        quiet: bool = True,
    ) -> None:
        self.host = host
        self._requested_port = port
        self.port = port
        self.api_key = api_key
        self.xtream_user = xtream_user
        self.xtream_pass = xtream_pass
        self.flaky_fail_count = flaky_fail_count
        self.slow_default_delay = slow_default_delay
        self.quiet = quiet

        self._lock = threading.Lock()
        self._flaky_counts: dict[str, int] = {}
        self._request_log: deque[dict[str, Any]] = deque(maxlen=max_request_log)
        self._stop_event = threading.Event()
        self._httpd: _ReusableThreadingHTTPServer | None = None
        self._thread: threading.Thread | None = None

    @property
    def base_url(self) -> str:
        return f"http://{self.host}:{self.port}"

    def start(self) -> tuple[str, int]:
        if self._httpd is not None:
            return self.host, self.port
        self._stop_event.clear()
        httpd = _ReusableThreadingHTTPServer((self.host, self._requested_port), _MockHandler, self)
        self._httpd = httpd
        self.port = int(httpd.server_address[1])
        thread = threading.Thread(
            target=httpd.serve_forever,
            kwargs={"poll_interval": 0.1},
            name=f"MockIptvServer-{self.port}",
            daemon=True,
        )
        self._thread = thread
        thread.start()
        return self.host, self.port

    def stop(self) -> None:
        self._stop_event.set()
        httpd = self._httpd
        thread = self._thread
        self._httpd = None
        self._thread = None
        if httpd is not None:
            httpd.shutdown()
            httpd.server_close()
        if thread is not None:
            thread.join(timeout=3.0)

    def reset_state(self) -> None:
        with self._lock:
            self._flaky_counts.clear()
            self._request_log.clear()

    def record_request(self, entry: dict[str, Any]) -> None:
        with self._lock:
            self._request_log.append(entry)

    def get_request_log(self) -> list[dict[str, Any]]:
        with self._lock:
            return list(self._request_log)

    def clear_request_log(self) -> None:
        with self._lock:
            self._request_log.clear()

    def increment_flaky(self, channel_id: str) -> int:
        with self._lock:
            nxt = self._flaky_counts.get(channel_id, 0) + 1
            self._flaky_counts[channel_id] = nxt
            return nxt

    def wait_or_stop(self, seconds: float) -> bool:
        return self._stop_event.wait(timeout=seconds)

    def __enter__(self) -> "MockIptvServer":
        self.start()
        return self

    def __exit__(self, exc_type: Any, exc_val: Any, exc_tb: Any) -> None:
        self.stop()
