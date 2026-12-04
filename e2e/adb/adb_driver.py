"""Pure-Python ADB driver, SDK path resolver, UI XML parser, and logcat crash scanner."""

from __future__ import annotations

from dataclasses import dataclass
import os
from pathlib import Path
import re
import shutil
import subprocess
from typing import Mapping, Sequence
import xml.etree.ElementTree as ET

PROJECT_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_PACKAGE = "com.luminatv.app"
DEFAULT_ACTIVITY = "com.luminatv.app/.MainActivity"
DEFAULT_APK_PATH = PROJECT_ROOT / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk"
DEFAULT_PORT = 18080

KEYCODE_HOME = 3
KEYCODE_BACK = 4
KEYCODE_MEDIA_PLAY_PAUSE = 85
KEYCODE_MEDIA_NEXT = 87
KEYCODE_MEDIA_PREVIOUS = 88

_BOUNDS_RE = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")
_INPUT_TEXT_ESCAPE_CHARS = frozenset("&?=;()'\"$`|*[]{}~#!<>")
_TASK_HEADER_RE = re.compile(r"^(?:\*\s*)?(?:TaskRecord|Task)\{|^\s*Task id #")
_STACK_HEADER_RE = re.compile(r"^(?:RootTask|Stack)\s+#\d+")
_ACTIVITY_HEADER_RE = re.compile(r"^(?:\*\s*Hist\s+#\d+:\s*)?ActivityRecord\{")
_TOP_SECTION_RE = re.compile(r"^(?:Display\s+#\d+|ACTIVITY MANAGER|[A-Z][A-Za-z0-9]+Controller\b)")


class AdbError(RuntimeError):
    """Base exception for ADB driver errors."""


class AdbNotFoundError(AdbError, FileNotFoundError):
    """Raised when no usable adb executable can be located."""


class NoDeviceConnectedError(AdbError):
    """Raised when zero ready Android devices/emulators are attached."""


class AdbCommandError(AdbError):
    """Raised when an adb command exits non-zero."""

    def __init__(self, command: Sequence[str], returncode: int, stdout: str, stderr: str) -> None:
        self.command = tuple(command)
        self.returncode = returncode
        self.stdout = stdout
        self.stderr = stderr
        detail = stderr.strip() or stdout.strip() or f"exit code {returncode}"
        super().__init__(f"ADB command failed ({returncode}): {' '.join(command)} -> {detail}")


@dataclass(frozen=True)
class AdbDevice:
    serial: str
    state: str
    product: str = ""
    model: str = ""
    device: str = ""
    transport_id: str = ""

    @property
    def is_ready(self) -> bool:
        return self.state == "device"


@dataclass(frozen=True)
class AdbCommandResult:
    command: tuple[str, ...]
    returncode: int
    stdout: str
    stderr: str


@dataclass(frozen=True)
class UiNode:
    index: int
    text: str
    resource_id: str
    class_name: str
    package: str
    content_desc: str
    clickable: bool
    enabled: bool
    bounds: tuple[int, int, int, int]

    @property
    def center(self) -> tuple[int, int]:
        x1, y1, x2, y2 = self.bounds
        return ((x1 + x2) // 2, (y1 + y2) // 2)


@dataclass(frozen=True)
class CrashEntry:
    kind: str
    header: str
    package: str
    excerpt: str


@dataclass(frozen=True)
class DevicePreflightReport:
    adb_path: Path
    apk_path: Path
    apk_exists: bool
    devices: tuple[AdbDevice, ...]
    ready_devices: tuple[AdbDevice, ...]
    ready: bool
    message: str


def unescape_java_properties_value(raw: str) -> str:
    """Decode Java `.properties` backslash escapes (e.g. `C\\:\\\\Users\\\\...`)."""
    out: list[str] = []
    idx = 0
    n = len(raw)
    while idx < n:
        ch = raw[idx]
        if ch != "\\" or idx + 1 >= n:
            out.append(ch)
            idx += 1
            continue
        nxt = raw[idx + 1]
        if nxt == "u" and idx + 5 < n:
            hex_part = raw[idx + 2 : idx + 6]
            try:
                out.append(chr(int(hex_part, 16)))
                idx += 6
                continue
            except ValueError:
                pass
        escapes = {
            "\\": "\\",
            ":": ":",
            "=": "=",
            " ": " ",
            "t": "\t",
            "n": "\n",
            "r": "\r",
        }
        out.append(escapes.get(nxt, nxt))
        idx += 2
    return "".join(out)


def _read_sdk_dir_from_local_properties(local_properties_path: Path) -> str | None:
    if not local_properties_path.is_file():
        return None
    for raw_line in local_properties_path.read_text(encoding="utf-8").splitlines():
        stripped = raw_line.strip()
        if not stripped or stripped.startswith(("#", "!")):
            continue
        if "=" in stripped:
            key, val = stripped.split("=", 1)
        elif ":" in stripped:
            key, val = stripped.split(":", 1)
        else:
            continue
        if key.strip() == "sdk.dir":
            return unescape_java_properties_value(val.lstrip())
    return None


def _platform_tools_candidates(sdk_dir: str) -> list[Path]:
    pt_dir = Path(sdk_dir) / "platform-tools"
    if os.name == "nt":
        return [pt_dir / "adb.exe", pt_dir / "adb"]
    return [pt_dir / "adb", pt_dir / "adb.exe"]


def resolve_adb_path(
    project_root: Path | None = None,
    *,
    env: Mapping[str, str] | None = None,
) -> Path:
    """Resolve `adb` binary from `local.properties` `sdk.dir`, env vars, or `PATH`."""
    root = project_root or PROJECT_ROOT
    environ = env if env is not None else os.environ
    attempted: list[str] = []

    sdk_dir = _read_sdk_dir_from_local_properties(root / "local.properties")
    if sdk_dir:
        for candidate in _platform_tools_candidates(sdk_dir):
            attempted.append(str(candidate))
            if candidate.is_file():
                return candidate

    for env_key in ("LUMINA_ADB_PATH", "ADB_PATH"):
        raw = environ.get(env_key, "").strip()
        if raw:
            p = Path(raw)
            attempted.append(str(p))
            if p.is_file():
                return p

    for sdk_key in ("ANDROID_SDK_ROOT", "ANDROID_HOME"):
        raw = environ.get(sdk_key, "").strip()
        if raw:
            for candidate in _platform_tools_candidates(raw):
                attempted.append(str(candidate))
                if candidate.is_file():
                    return candidate

    for exe_name in ("adb.exe", "adb") if os.name == "nt" else ("adb", "adb.exe"):
        found = shutil.which(exe_name)
        if found:
            p = Path(found)
            attempted.append(str(p))
            if p.is_file():
                return p

    raise AdbNotFoundError(
        "Unable to locate adb executable. Checked: "
        + (", ".join(attempted) if attempted else "<none>")
        + ". Configure sdk.dir in local.properties or set LUMINA_ADB_PATH."
    )


def parse_devices_output(output: str) -> list[AdbDevice]:
    """Parse `adb devices -l` output while ignoring daemon startup notices."""
    devices: list[AdbDevice] = []
    seen_header = False
    for raw_line in output.splitlines():
        line = raw_line.strip()
        if not line or line.startswith("* daemon"):
            continue
        if line.lower().startswith("list of devices attached"):
            seen_header = True
            continue
        if not seen_header:
            continue

        parts = line.split()
        if len(parts) < 2:
            continue
        serial, state = parts[0], parts[1]
        meta: dict[str, str] = {}
        for tok in parts[2:]:
            if ":" in tok:
                k, v = tok.split(":", 1)
                meta[k] = v
        devices.append(
            AdbDevice(
                serial=serial,
                state=state,
                product=meta.get("product", ""),
                model=meta.get("model", ""),
                device=meta.get("device", ""),
                transport_id=meta.get("transport_id", ""),
            )
        )
    return devices


def parse_ui_hierarchy(xml_text: str) -> list[UiNode]:
    """Parse Android `uiautomator dump` XML into a flat list of `UiNode` entries."""
    stripped = xml_text.strip()
    if not stripped:
        return []
    root = ET.fromstring(stripped)
    nodes: list[UiNode] = []
    for elem in root.iter("node"):
        bounds_raw = elem.attrib.get("bounds", "")
        m = _BOUNDS_RE.search(bounds_raw)
        if m:
            bounds = (int(m.group(1)), int(m.group(2)), int(m.group(3)), int(m.group(4)))
        else:
            bounds = (0, 0, 0, 0)
        idx_raw = elem.attrib.get("index", "0")
        idx = int(idx_raw) if idx_raw.isdigit() else 0
        nodes.append(
            UiNode(
                index=idx,
                text=elem.attrib.get("text", ""),
                resource_id=elem.attrib.get("resource-id", ""),
                class_name=elem.attrib.get("class", ""),
                package=elem.attrib.get("package", ""),
                content_desc=elem.attrib.get("content-desc", ""),
                clickable=elem.attrib.get("clickable", "false").lower() == "true",
                enabled=elem.attrib.get("enabled", "true").lower() == "true",
                bounds=bounds,
            )
        )
    return nodes


def find_ui_nodes(
    nodes: Sequence[UiNode],
    *,
    text_contains: str | None = None,
    content_desc_contains: str | None = None,
    resource_id_contains: str | None = None,
    clickable_only: bool = False,
) -> list[UiNode]:
    """Filter parsed `UiNode` objects by text, content-desc, resource-id, or clickability."""
    matches: list[UiNode] = []
    for node in nodes:
        if clickable_only and not node.clickable:
            continue
        if text_contains is not None and text_contains.lower() not in node.text.lower():
            continue
        if content_desc_contains is not None and content_desc_contains.lower() not in node.content_desc.lower():
            continue
        if resource_id_contains is not None and resource_id_contains.lower() not in node.resource_id.lower():
            continue
        matches.append(node)
    return matches


def _is_crash_header(line: str) -> bool:
    return (
        "FATAL EXCEPTION" in line
        or "ANR in " in line
        or "Fatal signal " in line
    )


def _matches_fatal_exception(block_text: str, pkg: str) -> bool:
    if "Process:" in block_text:
        return bool(re.search(rf"Process:\s*{re.escape(pkg)}(?![A-Za-z0-9_.])", block_text))
    return _matches_package(block_text, pkg) or bool(
        re.search(rf"\bat\s+{re.escape(pkg)}\.[A-Z]", block_text)
    )


def scan_logcat_crashes(
    log_text: str,
    package: str | None = DEFAULT_PACKAGE,
) -> list[CrashEntry]:
    """Scan `adb logcat` output for FATAL EXCEPTION, ANR, or native Fatal signal crashes."""
    lines = log_text.splitlines()
    crashes: list[CrashEntry] = []
    idx = 0
    n = len(lines)

    while idx < n:
        line = lines[idx]
        if "FATAL EXCEPTION" in line:
            block = [line]
            j = idx + 1
            while j < n and not _is_crash_header(lines[j]) and (
                "AndroidRuntime" in lines[j]
                or lines[j].strip().startswith(("at ", "Caused by:", "... ", "Process: "))
            ):
                block.append(lines[j])
                j += 1
            block_text = "\n".join(block)
            if package is None or _matches_fatal_exception(block_text, package):
                crashes.append(
                    CrashEntry(
                        kind="FATAL_EXCEPTION",
                        header=line.strip(),
                        package=package or "",
                        excerpt=block_text[:1000],
                    )
                )
            idx = j
            continue

        if "ANR in " in line:
            if package is None or _matches_package(line, package):
                end_j = idx + 1
                while end_j < min(n, idx + 8) and not _is_crash_header(lines[end_j]):
                    end_j += 1
                excerpt = "\n".join(lines[idx:end_j])
                crashes.append(
                    CrashEntry(
                        kind="ANR",
                        header=line.strip(),
                        package=package or "",
                        excerpt=excerpt[:1000],
                    )
                )

        elif "Fatal signal " in line:
            end_j = idx + 1
            while end_j < min(n, idx + 8) and not _is_crash_header(lines[end_j]):
                end_j += 1
            excerpt = "\n".join(lines[idx:end_j])
            if package is None or _matches_package(excerpt, package):
                crashes.append(
                    CrashEntry(
                        kind="NATIVE_FATAL_SIGNAL",
                        header=line.strip(),
                        package=package or "",
                        excerpt=excerpt[:1000],
                    )
                )

        idx += 1

    return crashes


def escape_adb_input_text(text: str) -> str:
    """Escape text for `adb shell input text` (`/system/bin/sh` + `%s` space convention)."""
    if not text:
        return "''"
    out: list[str] = []
    for ch in text:
        if ch == " ":
            out.append("%s")
        elif ch == "\\":
            out.append("\\\\")
        elif ch in _INPUT_TEXT_ESCAPE_CHARS:
            out.append(f"\\{ch}")
        else:
            out.append(ch)
    return "".join(out)


def _matches_package(text: str, pkg: str) -> bool:
    return bool(re.search(rf"(?<![A-Za-z0-9_.]){re.escape(pkg)}(?![A-Za-z0-9_.])", text))


def _section_has_pip(lines: Sequence[str]) -> bool:
    for raw in lines:
        stripped = raw.strip()
        lower = stripped.lower()
        if not stripped:
            continue
        if "pinnedtaskcontroller" in lower or "pinnedstackcontroller" in lower:
            continue
        if "inpinnedmode=false" in lower or "mpictureinpicture=false" in lower:
            continue
        if "mpictureinpictureparams=null" in lower:
            continue
        if (
            "mode=pinned" in lower
            or "type=pinned" in lower
            or "inpinnedmode=true" in lower
            or "mpictureinpicture" in lower
            or "picture-in-picture" in lower
            or re.search(r"\bPinned\b", stripped) is not None
        ):
            return True
    return False


def parse_pip_mode_from_dumpsys(dumpsys_text: str, package: str = DEFAULT_PACKAGE) -> bool:
    """Determine whether `package` is in Picture-in-Picture mode from `dumpsys activity activities`."""
    if not dumpsys_text.strip() or not package:
        return False

    lines = dumpsys_text.splitlines()
    n = len(lines)
    active_stack_line = ""
    active_stack_indent = -1

    i = 0
    while i < n:
        raw = lines[i]
        stripped = raw.strip()
        if not stripped:
            i += 1
            continue
        indent = len(raw) - len(raw.lstrip(" \t"))

        if active_stack_indent >= 0 and indent <= active_stack_indent:
            active_stack_line = ""
            active_stack_indent = -1

        if _STACK_HEADER_RE.match(stripped):
            active_stack_line = stripped
            active_stack_indent = indent
            i += 1
            continue

        if _TOP_SECTION_RE.match(stripped):
            active_stack_line = ""
            active_stack_indent = -1
            i += 1
            continue

        if _TASK_HEADER_RE.match(stripped):
            task_indent = indent
            task_own_lines = [stripped]
            activity_subblocks: list[list[str]] = []
            current_act: list[str] | None = None
            j = i + 1
            while j < n:
                nxt = lines[j]
                nxt_stripped = nxt.strip()
                if not nxt_stripped:
                    j += 1
                    continue
                nxt_indent = len(nxt) - len(nxt.lstrip(" \t"))
                if nxt_indent <= task_indent:
                    break
                if _STACK_HEADER_RE.match(nxt_stripped) or _TOP_SECTION_RE.match(nxt_stripped):
                    break
                if _ACTIVITY_HEADER_RE.match(nxt_stripped):
                    current_act = [nxt_stripped]
                    activity_subblocks.append(current_act)
                elif current_act is not None:
                    current_act.append(nxt_stripped)
                else:
                    task_own_lines.append(nxt_stripped)
                j += 1

            all_task_lines = task_own_lines + [ln for act in activity_subblocks for ln in act]
            if _matches_package("\n".join(all_task_lines), package):
                task_scope = ([active_stack_line] if active_stack_line else []) + task_own_lines
                if _section_has_pip(task_scope):
                    return True
                for act_lines in activity_subblocks:
                    if _matches_package("\n".join(act_lines), package) and _section_has_pip(act_lines):
                        return True
            i = j
            continue

        if _ACTIVITY_HEADER_RE.match(stripped):
            act_indent = indent
            act_lines = [stripped]
            j = i + 1
            while j < n:
                nxt = lines[j]
                nxt_stripped = nxt.strip()
                if not nxt_stripped:
                    j += 1
                    continue
                nxt_indent = len(nxt) - len(nxt.lstrip(" \t"))
                if nxt_indent <= act_indent:
                    break
                if (
                    _STACK_HEADER_RE.match(nxt_stripped)
                    or _TOP_SECTION_RE.match(nxt_stripped)
                    or _TASK_HEADER_RE.match(nxt_stripped)
                ):
                    break
                act_lines.append(nxt_stripped)
                j += 1

            if _matches_package("\n".join(act_lines), package):
                scoped = ([active_stack_line] if active_stack_line else []) + act_lines
                if _section_has_pip(scoped):
                    return True
            i = j
            continue

        i += 1

    return False


class AdbDriver:
    """Thin, deterministic wrapper around host `adb` CLI operations."""

    def __init__(
        self,
        adb_path: Path | str | None = None,
        *,
        project_root: Path | None = None,
        package: str = DEFAULT_PACKAGE,
        activity: str = DEFAULT_ACTIVITY,
    ) -> None:
        self.project_root = project_root or PROJECT_ROOT
        self.adb_path = Path(adb_path) if adb_path is not None else resolve_adb_path(self.project_root)
        self.package = package
        self.activity = activity

    def _run(
        self,
        args: Sequence[str],
        *,
        serial: str | None = None,
        timeout: float = 30.0,
        check: bool = True,
    ) -> AdbCommandResult:
        cmd = [str(self.adb_path)]
        if serial:
            cmd.extend(["-s", serial])
        cmd.extend(args)
        proc = subprocess.run(
            cmd,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=timeout,
        )
        res = AdbCommandResult(
            command=tuple(cmd),
            returncode=proc.returncode,
            stdout=proc.stdout,
            stderr=proc.stderr,
        )
        if check and proc.returncode != 0:
            raise AdbCommandError(cmd, proc.returncode, proc.stdout, proc.stderr)
        return res

    def list_devices(self) -> list[AdbDevice]:
        res = self._run(["devices", "-l"], timeout=15.0, check=True)
        combined = f"{res.stdout}\n{res.stderr}"
        return parse_devices_output(combined)

    def require_device(self, serial: str | None = None) -> AdbDevice:
        devices = self.list_devices()
        ready = [d for d in devices if d.is_ready]

        if serial is not None:
            for dev in ready:
                if dev.serial == serial:
                    return dev
            avail = ", ".join(f"{d.serial}({d.state})" for d in devices) or "none"
            raise NoDeviceConnectedError(
                f"Requested Android device {serial!r} is not ready (adb={self.adb_path}; attached: {avail}). "
                "Start the emulator/device with USB debugging enabled or pass --mode=infra for host-only checks."
            )

        if not ready:
            non_ready = ", ".join(f"{d.serial}({d.state})" for d in devices)
            extra = f" Detected non-ready devices: {non_ready}." if non_ready else ""
            raise NoDeviceConnectedError(
                f"No ready Android device/emulator connected (0 devices in 'device' state; adb={self.adb_path})."
                f"{extra} Start an Android emulator (AVD) or connect a physical device with USB debugging, "
                "or run `python -m e2e.run_e2e --mode=infra --tier=all` for host-only verification."
            )

        return ready[0]

    def preflight_check(
        self,
        serial: str | None = None,
        apk_path: Path | None = None,
    ) -> DevicePreflightReport:
        target_apk = apk_path or DEFAULT_APK_PATH
        devices = self.list_devices()
        ready_devices = [d for d in devices if d.is_ready]
        try:
            chosen = self.require_device(serial=serial)
            return DevicePreflightReport(
                adb_path=self.adb_path,
                apk_path=target_apk,
                apk_exists=target_apk.is_file(),
                devices=tuple(devices),
                ready_devices=tuple(ready_devices),
                ready=True,
                message=f"Device ready: {chosen.serial} ({chosen.model or chosen.state})",
            )
        except NoDeviceConnectedError as exc:
            return DevicePreflightReport(
                adb_path=self.adb_path,
                apk_path=target_apk,
                apk_exists=target_apk.is_file(),
                devices=tuple(devices),
                ready_devices=tuple(ready_devices),
                ready=False,
                message=str(exc),
            )

    def setup_reverse(
        self,
        local_port: int = DEFAULT_PORT,
        remote_port: int | None = None,
        *,
        serial: str | None = None,
    ) -> None:
        rport = remote_port if remote_port is not None else local_port
        self._run(["reverse", f"tcp:{rport}", f"tcp:{local_port}"], serial=serial)

    def remove_reverse(
        self,
        remote_port: int = DEFAULT_PORT,
        *,
        serial: str | None = None,
    ) -> None:
        self._run(["reverse", "--remove", f"tcp:{remote_port}"], serial=serial, check=False)

    def list_reverse(self, *, serial: str | None = None) -> list[str]:
        res = self._run(["reverse", "--list"], serial=serial)
        return [ln.strip() for ln in res.stdout.splitlines() if ln.strip()]

    def install_apk(
        self,
        apk_path: Path | None = None,
        *,
        grant_permissions: bool = True,
        reinstall: bool = True,
        serial: str | None = None,
    ) -> AdbCommandResult:
        target = apk_path or DEFAULT_APK_PATH
        if not target.is_file():
            raise FileNotFoundError(
                f"Debug APK not found at {target}. Build it first with `.\\gradlew.bat :app:assembleDebug`."
            )
        args = ["install"]
        if reinstall:
            args.append("-r")
        if grant_permissions:
            args.append("-g")
        args.append(str(target))
        return self._run(args, serial=serial, timeout=120.0)

    def force_stop(self, package: str | None = None, *, serial: str | None = None) -> None:
        pkg = package or self.package
        self._run(["shell", "am", "force-stop", pkg], serial=serial)

    def launch_app(
        self,
        component: str | None = None,
        *,
        stop_first: bool = True,
        clear_data: bool = False,
        serial: str | None = None,
    ) -> AdbCommandResult:
        comp = component or self.activity
        pkg = comp.split("/", 1)[0]
        if stop_first:
            self.force_stop(pkg, serial=serial)
        if clear_data:
            self._run(["shell", "pm", "clear", pkg], serial=serial)
        return self._run(["shell", "am", "start", "-W", "-n", comp], serial=serial)

    def dump_ui_hierarchy(
        self,
        *,
        serial: str | None = None,
        remote_path: str = "/sdcard/lumina_ui_dump.xml",
    ) -> str:
        self._run(["shell", "uiautomator", "dump", remote_path], serial=serial, timeout=20.0)
        res = self._run(["exec-out", "cat", remote_path], serial=serial, timeout=15.0)
        self._run(["shell", "rm", "-f", remote_path], serial=serial, check=False)
        return res.stdout

    def tap(self, x: int, y: int, *, serial: str | None = None) -> None:
        self._run(["shell", "input", "tap", str(x), str(y)], serial=serial)

    def tap_node(self, node: UiNode, *, serial: str | None = None) -> None:
        x, y = node.center
        self.tap(x, y, serial=serial)

    def swipe(
        self,
        x1: int,
        y1: int,
        x2: int,
        y2: int,
        *,
        duration_ms: int = 300,
        serial: str | None = None,
    ) -> None:
        self._run(
            ["shell", "input", "swipe", str(x1), str(y1), str(x2), str(y2), str(duration_ms)],
            serial=serial,
        )

    def input_text(self, text: str, *, serial: str | None = None) -> None:
        escaped = escape_adb_input_text(text)
        self._run(["shell", "input", "text", escaped], serial=serial)

    def keyevent(self, code: int, *, serial: str | None = None) -> None:
        self._run(["shell", "input", "keyevent", str(code)], serial=serial)

    def is_in_pip_mode(self, package: str | None = None, *, serial: str | None = None) -> bool:
        pkg = package or self.package
        res = self._run(["shell", "dumpsys", "activity", "activities"], serial=serial, check=False)
        return parse_pip_mode_from_dumpsys(res.stdout, package=pkg)

    def get_media_session_dump(self, package: str | None = None, *, serial: str | None = None) -> str:
        pkg = package or self.package
        res = self._run(["shell", "dumpsys", "media_session"], serial=serial, check=False)
        if pkg not in res.stdout:
            return ""
        return res.stdout

    def get_app_pid(self, package: str | None = None, *, serial: str | None = None) -> int | None:
        pkg = package or self.package
        res = self._run(["shell", "pidof", pkg], serial=serial, check=False)
        if res.returncode != 0:
            return None
        toks = res.stdout.strip().split()
        return int(toks[0]) if toks and toks[0].isdigit() else None

    def clear_logcat(self, *, serial: str | None = None) -> None:
        self._run(["logcat", "-c"], serial=serial)

    def read_logcat(
        self,
        *,
        serial: str | None = None,
        filter_specs: Sequence[str] = ("*:E", "AndroidRuntime:E", "LuminaTV:D"),
    ) -> str:
        args = ["logcat", "-d", "-v", "threadtime", *filter_specs]
        res = self._run(args, serial=serial, check=False)
        return res.stdout
