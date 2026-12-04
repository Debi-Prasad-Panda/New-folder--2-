"""Verification suite for E2E-M3 Tier 3, Tier 4, unified runner, ADB driver, and androidTest specs."""

from __future__ import annotations

from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import json
import os
from pathlib import Path
import shlex
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

from e2e.adb.adb_driver import (
    DEFAULT_PACKAGE,
    AdbCommandResult,
    AdbDevice,
    AdbDriver,
    CrashEntry,
    NoDeviceConnectedError,
    _matches_package,
    escape_adb_input_text,
    find_ui_nodes,
    parse_devices_output,
    parse_pip_mode_from_dumpsys,
    parse_ui_hierarchy,
    resolve_adb_path,
    scan_logcat_crashes,
    unescape_java_properties_value,
)
from e2e.server.mock_iptv_server import MockIptvServer
from e2e.suites import (
    tier1_features,
    tier2_boundaries,
    tier3_pairwise,
    tier4_scenarios,
)
from e2e.suites.catalog_models import (
    ALL_FEATURES,
    EDGE_CASES,
    FEATURE_AREAS,
    summarize_results,
    to_dict,
    validate_suite,
)
from e2e.suites.tier1_features import PROJECT_ROOT


class TestM3Tier3Tier4Runner(unittest.TestCase):
    server: MockIptvServer
    base_url: str
    _prev_no_proxy: dict[str, str | None]

    @classmethod
    def setUpClass(cls) -> None:
        cls._prev_no_proxy = {k: os.environ.get(k) for k in ("NO_PROXY", "no_proxy")}
        for key in ("NO_PROXY", "no_proxy"):
            parts = [x.strip() for x in os.environ.get(key, "").split(",") if x.strip()]
            for host in ("127.0.0.1", "localhost"):
                if host not in parts:
                    parts.append(host)
            os.environ[key] = ",".join(parts)
        cls.server = MockIptvServer(host="127.0.0.1", port=0, slow_default_delay=0.15, quiet=True)
        _, port = cls.server.start()
        cls.base_url = cls.server.base_url
        assert port > 0

    @classmethod
    def tearDownClass(cls) -> None:
        cls.server.stop()
        for key, prev in cls._prev_no_proxy.items():
            if prev is None:
                os.environ.pop(key, None)
            else:
                os.environ[key] = prev

    def test_tier3_pairwise_completeness_and_validation(self) -> None:
        cases = tier3_pairwise.get_tests()
        self.assertGreaterEqual(len(cases), 20)

        fa_counts = Counter(tc.feature_area for tc in cases)
        for fa in FEATURE_AREAS:
            self.assertGreaterEqual(fa_counts[fa], 1, f"Tier 3 missing primary feature_area {fa}")

        neg_count = sum(1 for tc in cases if tc.is_negative)
        self.assertGreaterEqual(neg_count, 3)

        errors = validate_suite(
            cases,
            expected_tier=3,
            min_per_fa=1,
            require_negative=True,
            verifier_registry=tier3_pairwise.get_verifier_registry(),
        )
        self.assertEqual(errors, [])

    def test_tier4_scenarios_completeness_and_validation(self) -> None:
        cases = tier4_scenarios.get_tests()
        self.assertEqual(len(cases), 8)
        self.assertEqual([tc.test_id for tc in cases], [f"T4-S{i}" for i in range(1, 9)])

        errors = validate_suite(
            cases,
            expected_tier=4,
            min_per_fa=0,
            verifier_registry=tier4_scenarios.get_verifier_registry(),
        )
        self.assertEqual(errors, [])

        for tc in cases:
            self.assertGreaterEqual(len(tc.adb_actions), 3, f"{tc.test_id} needs rich adb_actions")
            self.assertGreaterEqual(len(tc.device_assertions), 3, f"{tc.test_id} needs rich device_assertions")

        scenario_features = {f for tc in cases for f in tc.mapped_features}
        self.assertGreaterEqual(len(scenario_features), 20)

    def test_combined_all_tiers_threshold_and_uniqueness(self) -> None:
        all_cases = (
            tier1_features.get_tests()
            + tier2_boundaries.get_tests()
            + tier3_pairwise.get_tests()
            + tier4_scenarios.get_tests()
        )
        self.assertGreaterEqual(len(all_cases), 188)

        ids = [tc.test_id for tc in all_cases]
        self.assertEqual(len(ids), len(set(ids)), "Duplicate test_id across Tiers 1-4")

        self.assertEqual({tc.feature_area for tc in all_cases}, set(FEATURE_AREAS))
        self.assertEqual({f for tc in all_cases for f in tc.mapped_features}, set(ALL_FEATURES))
        self.assertEqual({e for tc in all_cases for e in tc.edge_cases}, set(EDGE_CASES))

    def test_tier3_and_tier4_live_infra_checks_pass_idempotently(self) -> None:
        t3_cases = tier3_pairwise.get_tests()
        t4_cases = tier4_scenarios.get_tests()

        for run_idx in (1, 2):
            with self.subTest(tier=3, run=run_idx):
                t3_results = tier3_pairwise.run_infra_checks(self.base_url)
                t3_summary = summarize_results(t3_results, t3_cases, tier=3)
                failures = [(r.test_id, r.message) for r in t3_results if not r.passed]
                self.assertEqual(t3_summary.total, len(t3_cases))
                self.assertEqual(t3_summary.failed, 0, f"Tier 3 run {run_idx} failures: {failures}")
                self.assertEqual(t3_summary.passed, len(t3_cases))
                self.assertEqual(len(t3_summary.feature_areas_covered), 16)
                self.assertIn('"failed": 0', json.dumps(to_dict(t3_summary)))

            with self.subTest(tier=4, run=run_idx):
                t4_results = tier4_scenarios.run_infra_checks(self.base_url)
                t4_summary = summarize_results(t4_results, t4_cases, tier=4)
                failures = [(r.test_id, r.message) for r in t4_results if not r.passed]
                self.assertEqual(t4_summary.total, 8)
                self.assertEqual(t4_summary.failed, 0, f"Tier 4 run {run_idx} failures: {failures}")
                self.assertEqual(t4_summary.passed, 8)
                self.assertIn('"failed": 0', json.dumps(to_dict(t4_summary)))

    def test_tier3_and_tier4_concurrent_parallel_execution_is_race_free(self) -> None:
        t3_cases = tier3_pairwise.get_tests()
        t4_cases = tier4_scenarios.get_tests()

        with ThreadPoolExecutor(max_workers=4) as pool:
            jobs = [
                ("T3-worker-1", t3_cases, 3, pool.submit(tier3_pairwise.run_infra_checks, self.base_url)),
                ("T4-worker-1", t4_cases, 4, pool.submit(tier4_scenarios.run_infra_checks, self.base_url)),
                ("T3-worker-2", t3_cases, 3, pool.submit(tier3_pairwise.run_infra_checks, self.base_url)),
                ("T4-worker-2", t4_cases, 4, pool.submit(tier4_scenarios.run_infra_checks, self.base_url)),
            ]
            for label, cases, tier, future in jobs:
                with self.subTest(worker=label):
                    results = future.result(timeout=180.0)
                    summary = summarize_results(results, cases, tier=tier)
                    failures = [(r.test_id, r.message) for r in results if not r.passed]
                    self.assertEqual(summary.total, len(cases), f"{label} total mismatch")
                    self.assertEqual(summary.failed, 0, f"{label} concurrent failures: {failures}")

    def test_run_e2e_cli_infra_tier_all_and_single_tiers_and_reports(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            report_prefix = Path(tmpdir) / "reports" / "e2e_all"
            proc_all = subprocess.run(
                [
                    sys.executable,
                    "-m",
                    "e2e.run_e2e",
                    "--mode",
                    "infra",
                    "--tier",
                    "all",
                    "--report",
                    str(report_prefix),
                ],
                cwd=str(PROJECT_ROOT),
                capture_output=True,
                text=True,
                timeout=120.0,
            )
            self.assertEqual(
                proc_all.returncode,
                0,
                f"run_e2e --tier all failed:\nSTDOUT:\n{proc_all.stdout}\nSTDERR:\n{proc_all.stderr}",
            )

            json_path = Path(f"{report_prefix}.json")
            md_path = Path(f"{report_prefix}.md")
            self.assertTrue(json_path.is_file(), "JSON report missing")
            self.assertTrue(md_path.is_file(), "Markdown report missing")

            payload = json.loads(json_path.read_text(encoding="utf-8"))
            self.assertEqual(payload["exit_code"], 0)
            self.assertEqual(payload["validation_errors"], [])
            self.assertGreaterEqual(payload["combined"]["total"], 188)
            self.assertEqual(payload["combined"]["failed"], 0)
            self.assertEqual(payload["coverage"]["features_covered_count"], 35)
            self.assertEqual(payload["coverage"]["edge_cases_covered_count"], 12)
            self.assertEqual(payload["coverage"]["feature_areas_covered_count"], 16)
            self.assertEqual(set(payload["tiers"].keys()), {"1", "2", "3", "4"})

            md_text = md_path.read_text(encoding="utf-8")
            self.assertIn("**PASS**", md_text)
            self.assertIn("`35/35`", md_text)
            self.assertIn("`12/12`", md_text)
            self.assertIn("| Tier 3 |", md_text)
            self.assertIn("| Tier 4 |", md_text)

            for single_tier in ("3", "4"):
                with self.subTest(tier=single_tier):
                    sub_report = Path(tmpdir) / f"tier_{single_tier}.json"
                    proc = subprocess.run(
                        [
                            sys.executable,
                            "-m",
                            "e2e.run_e2e",
                            "--mode",
                            "infra",
                            "--tier",
                            single_tier,
                            "--report",
                            str(sub_report),
                        ],
                        cwd=str(PROJECT_ROOT),
                        capture_output=True,
                        text=True,
                        timeout=60.0,
                    )
                    self.assertEqual(proc.returncode, 0, proc.stderr)
                    self.assertTrue(sub_report.is_file())
                    self.assertTrue(sub_report.with_suffix(".md").is_file())

    def test_run_e2e_bypasses_http_proxy_for_localhost(self) -> None:
        proxied_env = dict(os.environ)
        proxied_env["HTTP_PROXY"] = "http://127.0.0.1:9"
        proxied_env["HTTPS_PROXY"] = "http://127.0.0.1:9"
        proxied_env["NO_PROXY"] = ""
        proxied_env["no_proxy"] = ""
        proc = subprocess.run(
            [sys.executable, "-m", "e2e.run_e2e", "--mode", "infra", "--tier", "3"],
            cwd=str(PROJECT_ROOT),
            env=proxied_env,
            capture_output=True,
            text=True,
            timeout=60.0,
        )
        self.assertEqual(proc.returncode, 0, f"STDOUT:\n{proc.stdout}\nSTDERR:\n{proc.stderr}")

    def test_adb_driver_sdk_resolution_zero_device_xml_and_logcat(self) -> None:
        # 1. Java .properties unescaping
        self.assertEqual(
            unescape_java_properties_value(r"C\:\\Users\\debip\\AppData\\Local\\Android\\Sdk"),
            r"C:\Users\debip\AppData\Local\Android\Sdk",
        )
        self.assertEqual(unescape_java_properties_value(r"a\=b\ c\u003a"), "a=b c:")

        # 2. local.properties SDK resolution
        adb_path = resolve_adb_path(PROJECT_ROOT)
        self.assertTrue(adb_path.name.lower().startswith("adb"))
        self.assertTrue(adb_path.is_file(), f"Resolved adb missing on disk: {adb_path}")

        # 3. Cold-start daemon lines & device parsing
        cold_zero = (
            "* daemon not running; starting now at tcp:5037\n"
            "* daemon started successfully\n"
            "List of devices attached\n\n"
        )
        self.assertEqual(parse_devices_output(cold_zero), [])

        mixed_out = (
            "* daemon started successfully\n"
            "List of devices attached\n"
            "emulator-5554          device product:sdk_gphone64_x86_64 model:Pixel_8 device:emu64xa transport_id:1\n"
            "192.168.1.40:5555      unauthorized transport_id:2\n"
        )
        parsed_devs = parse_devices_output(mixed_out)
        self.assertEqual(len(parsed_devs), 2)
        self.assertTrue(parsed_devs[0].is_ready)
        self.assertEqual(parsed_devs[0].model, "Pixel_8")
        self.assertFalse(parsed_devs[1].is_ready)

        # 4. Graceful zero-device diagnostics
        driver = AdbDriver(adb_path=adb_path, project_root=PROJECT_ROOT)
        with patch.object(driver, "list_devices", return_value=[]):
            report = driver.preflight_check()
            self.assertFalse(report.ready)
            self.assertIn("--mode=infra", report.message)
            with self.assertRaises(NoDeviceConnectedError) as ctx:
                driver.require_device()
            self.assertIn("0 devices in 'device' state", str(ctx.exception))

        with patch.object(
            driver,
            "list_devices",
            return_value=[AdbDevice(serial="ABC123", state="unauthorized")],
        ):
            with self.assertRaises(NoDeviceConnectedError) as ctx2:
                driver.require_device()
            self.assertIn("ABC123(unauthorized)", str(ctx2.exception))

        # 5. UI hierarchy XML parsing & node search
        sample_xml = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
        <hierarchy rotation="0">
          <node index="0" text="" resource-id="" class="android.widget.FrameLayout" package="com.luminatv.app" content-desc="" clickable="false" enabled="true" bounds="[0,0][1080,2400]">
            <node index="1" text="Test &amp; Preview" resource-id="setup_test_preview_btn" class="android.widget.Button" package="com.luminatv.app" content-desc="Run preview" clickable="true" enabled="true" bounds="[100,400][500,520]" />
            <node index="2" text="Star Sports 1 Dual" resource-id="" class="android.widget.TextView" package="com.luminatv.app" content-desc="Live Sports" clickable="false" enabled="true" bounds="[60,600][800,680]" />
          </node>
        </hierarchy>"""
        nodes = parse_ui_hierarchy(sample_xml)
        self.assertEqual(len(nodes), 3)
        btn_matches = find_ui_nodes(nodes, text_contains="Test & Preview", clickable_only=True)
        self.assertEqual(len(btn_matches), 1)
        self.assertEqual(btn_matches[0].center, (300, 460))

        # 6. Logcat crash scanner
        clean_log = "12-01 10:00:00.123  1234  1234 I LuminaTV: ExoPlayer STATE_READY\n"
        self.assertEqual(scan_logcat_crashes(clean_log, package=DEFAULT_PACKAGE), [])

        crash_log = (
            "12-01 10:01:00.100  5678  5678 E AndroidRuntime: FATAL EXCEPTION: main\n"
            "12-01 10:01:00.101  5678  5678 E AndroidRuntime: Process: com.luminatv.app, PID: 5678\n"
            "12-01 10:01:00.102  5678  5678 E AndroidRuntime: java.lang.IllegalStateException: boom\n"
            "12-01 10:01:00.103  5678  5678 E AndroidRuntime: \tat com.luminatv.app.MainActivity.onCreate(MainActivity.kt:28)\n"
        )
        crashes = scan_logcat_crashes(crash_log, package=DEFAULT_PACKAGE)
        self.assertEqual(len(crashes), 1)
        self.assertEqual(crashes[0].kind, "FATAL_EXCEPTION")
        self.assertIn("com.luminatv.app", crashes[0].excerpt)

    def test_scan_logcat_crashes_adjacent_headers_and_package_isolation(self) -> None:
        # 1. Unrelated FATAL EXCEPTION immediately followed by ANR in com.luminatv.app
        unrelated_then_anr = (
            "12-01 10:00:00.000  100  100 E AndroidRuntime: FATAL EXCEPTION: main\n"
            "12-01 10:00:00.001  100  100 E AndroidRuntime: Process: com.other.app, PID: 100\n"
            "12-01 10:00:00.002  100  100 E AndroidRuntime: java.lang.RuntimeException: other\n"
            "12-01 10:00:00.003  200  200 E ActivityManager: ANR in com.luminatv.app\n"
        )
        res_a = scan_logcat_crashes(unrelated_then_anr, package=DEFAULT_PACKAGE)
        self.assertEqual(len(res_a), 1)
        self.assertEqual(res_a[0].kind, "ANR")
        self.assertIn("ANR in com.luminatv.app", res_a[0].header)

        # 2. Unrelated FATAL EXCEPTION followed by non-AndroidRuntime error mentioning com.luminatv.app
        unrelated_then_other_tag = (
            "12-01 10:00:00.000  100  100 E AndroidRuntime: FATAL EXCEPTION: main\n"
            "12-01 10:00:00.001  100  100 E AndroidRuntime: Process: com.other.app, PID: 100\n"
            "12-01 10:00:00.002  200  200 E LuminaTV: minor warning in com.luminatv.app\n"
        )
        self.assertEqual(scan_logcat_crashes(unrelated_then_other_tag, package=DEFAULT_PACKAGE), [])

        # 3. Adjacent FATAL_EXCEPTION + ANR + NATIVE_FATAL_SIGNAL all belonging to com.luminatv.app
        all_three_adjacent = (
            "12-01 10:01:00.100  5678  5678 E AndroidRuntime: FATAL EXCEPTION: main\n"
            "12-01 10:01:00.101  5678  5678 E AndroidRuntime: Process: com.luminatv.app, PID: 5678\n"
            "12-01 10:01:00.102  5678  5678 E AndroidRuntime: java.lang.IllegalStateException: boom\n"
            "12-01 10:01:00.103  5678  5678 E AndroidRuntime: \tat com.luminatv.app.MainActivity.onCreate(MainActivity.kt:28)\n"
            "12-01 10:01:00.104  9000  9000 E ActivityManager: ANR in com.luminatv.app\n"
            "12-01 10:01:00.105  9100  9100 F libc    : Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR) in tid 9100 (RenderThread), pid 9100 (com.luminatv.app)\n"
        )
        res_b = scan_logcat_crashes(all_three_adjacent, package=DEFAULT_PACKAGE)
        self.assertEqual([c.kind for c in res_b], ["FATAL_EXCEPTION", "ANR", "NATIVE_FATAL_SIGNAL"])

        # 4. Unrelated FATAL EXCEPTION immediately followed by com.luminatv.app FATAL EXCEPTION
        two_fatals = (
            "12-01 10:02:00.000  100  100 E AndroidRuntime: FATAL EXCEPTION: bg\n"
            "12-01 10:02:00.001  100  100 E AndroidRuntime: Process: com.other.app, PID: 100\n"
            "12-01 10:02:00.002  200  200 E AndroidRuntime: FATAL EXCEPTION: main\n"
            "12-01 10:02:00.003  200  200 E AndroidRuntime: Process: com.luminatv.app, PID: 200\n"
        )
        res_c = scan_logcat_crashes(two_fatals, package=DEFAULT_PACKAGE)
        self.assertEqual(len(res_c), 1)
        self.assertEqual(res_c[0].kind, "FATAL_EXCEPTION")
        self.assertIn("PID: 200", res_c[0].excerpt)
        self.assertNotIn("com.other.app", res_c[0].excerpt)

        # 5. Unrelated Fatal signal immediately followed by ANR in com.luminatv.app
        signal_then_anr = (
            "12-01 10:03:00.000  100  100 F libc    : Fatal signal 6 (SIGABRT) in tid 100, pid 100 (com.other.app)\n"
            "12-01 10:03:00.001  200  200 E ActivityManager: ANR in com.luminatv.app\n"
        )
        res_d = scan_logcat_crashes(signal_then_anr, package=DEFAULT_PACKAGE)
        self.assertEqual(res_d, [
            CrashEntry(
                kind="ANR",
                header="12-01 10:03:00.001  200  200 E ActivityManager: ANR in com.luminatv.app",
                package=DEFAULT_PACKAGE,
                excerpt="12-01 10:03:00.001  200  200 E ActivityManager: ANR in com.luminatv.app",
            )
        ])

    def test_is_in_pip_mode_scoped_to_package_section(self) -> None:
        other_pinned_dump = """ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)
Display #0 (activities from top to bottom):
  PinnedTaskController
    mIsImeShowing=false
  RootTask #2: type=standard mode=pinned
    * Task{111 #20 type=standard A=10200:com.other.app mode=pinned}
      * Hist  #0: ActivityRecord{222 u0 com.other.app/.PlayerActivity t20}
        mPictureInPictureParams=PictureInPictureParams(aspectRatio=16/9)
  RootTask #1: type=standard mode=fullscreen
    * Task{333 #10 type=standard A=10123:com.luminatv.app mode=fullscreen}
      * Hist  #0: ActivityRecord{444 u0 com.luminatv.app/.MainActivity t10}
        inPinnedMode=false
        mPictureInPictureParams=null
"""
        self.assertFalse(parse_pip_mode_from_dumpsys(other_pinned_dump, package=DEFAULT_PACKAGE))

        lumina_task_pinned = """ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)
Display #0 (activities from top to bottom):
  RootTask #2: type=standard mode=pinned
    * Task{333 #10 type=standard A=10123:com.luminatv.app mode=pinned}
      * Hist  #0: ActivityRecord{444 u0 com.luminatv.app/.MainActivity t10}
"""
        self.assertTrue(parse_pip_mode_from_dumpsys(lumina_task_pinned, package=DEFAULT_PACKAGE))

        lumina_stack_pinned = """Display #0:
  RootTask #5: type=standard mode=pinned
    * Task{555 #15 type=standard A=10123:com.luminatv.app}
      * Hist  #0: ActivityRecord{666 u0 com.luminatv.app/.MainActivity t15}
"""
        self.assertTrue(parse_pip_mode_from_dumpsys(lumina_stack_pinned, package=DEFAULT_PACKAGE))

        lumina_record_pip = """Display #0:
  * Task{777 #16 type=standard A=10123:com.luminatv.app}
    * Hist  #0: ActivityRecord{888 u0 com.luminatv.app/.MainActivity t16}
      mPictureInPictureParams=PictureInPictureParams(aspectRatio=16/9)
"""
        self.assertTrue(parse_pip_mode_from_dumpsys(lumina_record_pip, package=DEFAULT_PACKAGE))

        adb_path = resolve_adb_path(PROJECT_ROOT)
        driver = AdbDriver(adb_path=adb_path, project_root=PROJECT_ROOT)
        with patch.object(
            driver,
            "_run",
            side_effect=[
                AdbCommandResult(("adb", "shell", "dumpsys", "activity", "activities"), 0, other_pinned_dump, ""),
                AdbCommandResult(("adb", "shell", "dumpsys", "activity", "activities"), 0, lumina_task_pinned, ""),
            ],
        ):
            self.assertFalse(driver.is_in_pip_mode())
            self.assertTrue(driver.is_in_pip_mode())

    def test_package_prefix_collision_rejected_across_logcat_and_pip_dumpsys(self) -> None:
        # 1. _matches_package dot/identifier boundary checks
        for positive in (
            "A=10123:com.luminatv.app",
            "com.luminatv.app/.MainActivity",
            "com.luminatv.app:remote",
            "(com.luminatv.app)",
        ):
            with self.subTest(matches_positive=positive):
                self.assertTrue(_matches_package(positive, DEFAULT_PACKAGE))

        for negative in (
            "com.luminatv.app.debug",
            "com.luminatv.app.clone",
            "com.luminatv.app.fake",
            "com.luminatv.app.other",
            "org.com.luminatv.app",
        ):
            with self.subTest(matches_negative=negative):
                self.assertFalse(_matches_package(negative, DEFAULT_PACKAGE))

        # 2. scan_logcat_crashes rejects sibling dot-prefixed packages
        sibling_logcat = (
            "12-01 10:00:00.000  100  100 E AndroidRuntime: FATAL EXCEPTION: main\n"
            "12-01 10:00:00.001  100  100 E AndroidRuntime: Process: com.luminatv.app.fake, PID: 100\n"
            "12-01 10:00:00.002  100  100 E AndroidRuntime: java.lang.RuntimeException: fake\n"
            "12-01 10:00:00.003  100  100 E AndroidRuntime: \tat com.luminatv.app.MainActivity.onCreate(MainActivity.kt:28)\n"
            "12-01 10:00:00.004  200  200 E ActivityManager: ANR in com.luminatv.app.other\n"
            "12-01 10:00:00.005  300  300 F libc    : Fatal signal 11 (SIGSEGV), pid 300 (com.luminatv.app.fake)\n"
            "12-01 10:00:00.006  400  400 E ActivityManager: ANR in org.com.luminatv.app\n"
            "12-01 10:00:00.007  500  500 F libc    : Fatal signal 6 (SIGABRT), pid 500 (org.com.luminatv.app)\n"
        )
        self.assertEqual(scan_logcat_crashes(sibling_logcat, package=DEFAULT_PACKAGE), [])

        synthetic_fake_no_process = (
            "12-01 10:00:01.000  100  100 E AndroidRuntime: FATAL EXCEPTION: main\n"
            "12-01 10:00:01.001  100  100 E AndroidRuntime: java.lang.IllegalStateException: fake\n"
            "12-01 10:00:01.002  100  100 E AndroidRuntime: \tat com.luminatv.app.fake.FakeActivity.onCreate(FakeActivity.kt:12)\n"
        )
        self.assertEqual(scan_logcat_crashes(synthetic_fake_no_process, package=DEFAULT_PACKAGE), [])

        # 3. Genuine com.luminatv.app crashes (with Process:, with :subproc, and synthetic without Process:) still match
        genuine_logcat = (
            "12-01 10:01:00.000  100  100 E AndroidRuntime: FATAL EXCEPTION: main\n"
            "12-01 10:01:00.001  100  100 E AndroidRuntime: Process: com.luminatv.app, PID: 100\n"
            "12-01 10:01:00.002  100  100 E AndroidRuntime: java.lang.IllegalStateException: boom\n"
            "12-01 10:01:00.003  100  100 E AndroidRuntime: \tat com.luminatv.app.MainActivity.onCreate(MainActivity.kt:28)\n"
            "12-01 10:01:00.004  200  200 E ActivityManager: ANR in com.luminatv.app\n"
            "12-01 10:01:00.005  300  300 F libc    : Fatal signal 11 (SIGSEGV), pid 300 (com.luminatv.app)\n"
        )
        self.assertEqual(
            [c.kind for c in scan_logcat_crashes(genuine_logcat, package=DEFAULT_PACKAGE)],
            ["FATAL_EXCEPTION", "ANR", "NATIVE_FATAL_SIGNAL"],
        )

        genuine_subproc = (
            "12-01 10:02:00.000  101  101 E AndroidRuntime: FATAL EXCEPTION: player\n"
            "12-01 10:02:00.001  101  101 E AndroidRuntime: Process: com.luminatv.app:player, PID: 101\n"
            "12-01 10:02:00.002  201  201 E ActivityManager: ANR in com.luminatv.app:player\n"
            "12-01 10:02:00.003  301  301 F libc    : Fatal signal 11 (SIGSEGV), pid 301 (com.luminatv.app:player)\n"
        )
        self.assertEqual(
            [c.kind for c in scan_logcat_crashes(genuine_subproc, package=DEFAULT_PACKAGE)],
            ["FATAL_EXCEPTION", "ANR", "NATIVE_FATAL_SIGNAL"],
        )

        synthetic_real_no_process = (
            "12-01 10:03:00.000  102  102 E AndroidRuntime: FATAL EXCEPTION: main\n"
            "12-01 10:03:00.001  102  102 E AndroidRuntime: java.lang.IllegalStateException: real\n"
            "12-01 10:03:00.002  102  102 E AndroidRuntime: \tat com.luminatv.app.MainActivity.onCreate(MainActivity.kt:28)\n"
        )
        self.assertEqual(
            [c.kind for c in scan_logcat_crashes(synthetic_real_no_process, package=DEFAULT_PACKAGE)],
            ["FATAL_EXCEPTION"],
        )

        # 4. parse_pip_mode_from_dumpsys rejects pinned com.luminatv.app.debug / .clone / org.com.luminatv.app
        for sibling_pkg in ("com.luminatv.app.debug", "com.luminatv.app.clone", "org.com.luminatv.app"):
            sibling_pinned_dump = f"""ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)
Display #0 (activities from top to bottom):
  RootTask #2: type=standard mode=pinned
    * Task{{111 #20 type=standard A=10200:{sibling_pkg} mode=pinned}}
      * Hist  #0: ActivityRecord{{222 u0 {sibling_pkg}/.MainActivity t20}}
        mPictureInPictureParams=PictureInPictureParams(aspectRatio=16/9)
  RootTask #1: type=standard mode=fullscreen
    * Task{{333 #10 type=standard A=10123:com.luminatv.app mode=fullscreen}}
      * Hist  #0: ActivityRecord{{444 u0 com.luminatv.app/.MainActivity t10}}
        inPinnedMode=false
        mPictureInPictureParams=null
"""
            with self.subTest(sibling_pip_pkg=sibling_pkg):
                self.assertFalse(parse_pip_mode_from_dumpsys(sibling_pinned_dump, package=DEFAULT_PACKAGE))

        real_activity_pinned = """Display #0:
  RootTask #2: type=standard mode=pinned
    * Task{333 #10 type=standard}
      * Hist  #0: ActivityRecord{444 u0 com.luminatv.app/.MainActivity t10}
        mPictureInPictureParams=PictureInPictureParams(aspectRatio=16/9)
"""
        self.assertTrue(parse_pip_mode_from_dumpsys(real_activity_pinned, package=DEFAULT_PACKAGE))

    def test_input_text_escapes_url_query_and_shell_metacharacters(self) -> None:
        query_url = "http://127.0.0.1:18080/api/v3/custom-schema-channels?api_key=lumina-test-key&tag=hd"
        escaped_url = escape_adb_input_text(query_url)
        self.assertIn(r"\?", escaped_url)
        self.assertIn(r"\&", escaped_url)
        self.assertIn(r"\=", escaped_url)
        self.assertEqual(shlex.split(f"input text {escaped_url}"), ["input", "text", query_url])

        complex_text = "Star+1 & (HD); 'hi' \"q\" $PATH"
        escaped_complex = escape_adb_input_text(complex_text)
        self.assertEqual(
            shlex.split(f"input text {escaped_complex}"),
            ["input", "text", complex_text.replace(" ", "%s")],
        )

        adb_path = resolve_adb_path(PROJECT_ROOT)
        driver = AdbDriver(adb_path=adb_path, project_root=PROJECT_ROOT)
        with patch.object(driver, "_run") as mock_run:
            driver.input_text(query_url)
            mock_run.assert_called_once_with(
                ["shell", "input", "text", escaped_url],
                serial=None,
            )

    def test_android_test_specs_presence_and_completeness(self) -> None:
        specs_dir = PROJECT_ROOT / "e2e" / "androidTest_specs"
        readme_path = specs_dir / "README.md"
        kt_path = specs_dir / "LuminaE2eComposeSpecs.kt"

        self.assertTrue(readme_path.is_file())
        self.assertTrue(kt_path.is_file())
        self.assertFalse((PROJECT_ROOT / "app" / "src" / "androidTest").exists())

        readme = readme_path.read_text(encoding="utf-8")
        kt = kt_path.read_text(encoding="utf-8")

        self.assertIn("127.0.0.1:18080", readme)
        self.assertIn("adb reverse", readme)
        self.assertIn("com.luminatv.app", readme)

        for required_symbol in (
            "package com.luminatv.app",
            "MainActivity",
            "ThemeMode",
            "SourceMode",
            "AuthPlacement",
            "ChannelViewMode",
            "127.0.0.1:18080",
            "test01_setupRestJsonValidationAndYourLanguagesSelection",
            "test02_settingsThemeSwitchingDarkDefaultToLightAndPersists",
            "test03_channelsExplorerMultiFacetLanguageOverrideAndViewModes",
            "test04_tvGuideIstTimelineAndAutoHideWithoutEpg",
            "test05_playerFullscreenSwitcherDrawerMiniPlayerPipAndAudioOnly",
            "test06_flakyReconnectBackupFallbackAndCustomHeaderStream",
        ):
            self.assertIn(required_symbol, kt, f"Missing {required_symbol} in LuminaE2eComposeSpecs.kt")


if __name__ == "__main__":
    unittest.main()
