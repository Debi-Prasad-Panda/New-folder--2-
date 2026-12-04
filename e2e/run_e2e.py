"""Unified opaque-box E2E test runner for LuminaTV (`infra`, `device`, and `serve` modes)."""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import subprocess
import sys
import time
from typing import Any

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

from e2e.server.mock_iptv_server import MockIptvServer  # noqa: E402
from e2e.suites import (  # noqa: E402
    tier1_features,
    tier2_boundaries,
    tier3_pairwise,
    tier4_scenarios,
)
from e2e.suites.catalog_models import (  # noqa: E402
    ALL_FEATURES,
    EDGE_CASES,
    FEATURE_AREAS,
    E2eTestCase,
    SuiteSummary,
    TestExecutionResult,
    summarize_results,
    to_dict,
    validate_suite,
)

_TIER_MODULES = {
    "1": tier1_features,
    "2": tier2_boundaries,
    "3": tier3_pairwise,
    "4": tier4_scenarios,
}


def _ensure_localhost_no_proxy() -> None:
    """Ensure local MockIptvServer requests bypass any host HTTP_PROXY/HTTPS_PROXY."""
    for key in ("NO_PROXY", "no_proxy"):
        existing = [item.strip() for item in os.environ.get(key, "").split(",") if item.strip()]
        for host in ("127.0.0.1", "localhost"):
            if host not in existing:
                existing.append(host)
        os.environ[key] = ",".join(existing)


def _resolve_report_paths(report_arg: str) -> tuple[Path, Path]:
    raw = Path(report_arg)
    suffix = raw.suffix.lower()
    if suffix == ".json":
        return raw, raw.with_suffix(".md")
    if suffix == ".md":
        return raw.with_suffix(".json"), raw
    return Path(f"{report_arg}.json"), Path(f"{report_arg}.md")


def _validate_selected_tiers(selected_tiers: list[str]) -> tuple[list[E2eTestCase], list[str]]:
    all_cases: list[E2eTestCase] = []
    errors: list[str] = []

    for tier_key in selected_tiers:
        mod = _TIER_MODULES[tier_key]
        cases = mod.get_tests()
        registry = mod.get_verifier_registry()

        if tier_key == "1":
            errs = validate_suite(
                cases,
                expected_tier=1,
                min_per_fa=5,
                require_negative=False,
                require_all_features=True,
                verifier_registry=registry,
            )
        elif tier_key == "2":
            errs = validate_suite(
                cases,
                expected_tier=2,
                min_per_fa=5,
                require_negative=True,
                require_all_edge_cases=True,
                verifier_registry=registry,
            )
        elif tier_key == "3":
            errs = validate_suite(
                cases,
                expected_tier=3,
                min_per_fa=1,
                require_negative=True,
                verifier_registry=registry,
            )
        else:
            errs = validate_suite(
                cases,
                expected_tier=4,
                min_per_fa=0,
                verifier_registry=registry,
            )
        errors.extend(f"[Tier {tier_key}] {e}" for e in errs)
        all_cases.extend(cases)

    # Global cross-tier uniqueness check
    seen_ids: set[str] = set()
    for tc in all_cases:
        if tc.test_id in seen_ids:
            errors.append(f"[Combined] Duplicate test_id across tiers: {tc.test_id}")
        seen_ids.add(tc.test_id)

    if selected_tiers == ["1", "2", "3", "4"]:
        if len(all_cases) < 188:
            errors.append(f"[Combined] Expected >= 188 total cases, got {len(all_cases)}")
        covered_features = {f for tc in all_cases for f in tc.mapped_features}
        missing_features = [f for f in ALL_FEATURES if f not in covered_features]
        if missing_features:
            errors.append(f"[Combined] Missing mapped features: {missing_features}")
        covered_edges = {e for tc in all_cases for e in tc.edge_cases}
        missing_edges = [e for e in EDGE_CASES if e not in covered_edges]
        if missing_edges:
            errors.append(f"[Combined] Missing edge cases: {missing_edges}")
        covered_fas = {tc.feature_area for tc in all_cases}
        missing_fas = [fa for fa in FEATURE_AREAS if fa not in covered_fas]
        if missing_fas:
            errors.append(f"[Combined] Missing feature areas: {missing_fas}")

    return all_cases, errors


def _render_markdown_report(payload: dict[str, Any]) -> str:
    combined = payload["combined"]
    cov = payload["coverage"]
    status_label = "PASS" if payload["exit_code"] == 0 else "FAIL"

    lines: list[str] = [
        f"# LuminaTV E2E Report ({payload['mode']} / tier={payload['tier']})",
        "",
        f"- **Status**: **{status_label}**",
        f"- **Generated (UTC)**: `{payload['generated_at_utc']}`",
        f"- **Total Cases**: `{combined['total']}` | **Passed**: `{combined['passed']}` | **Failed**: `{combined['failed']}` | **Negative Cases**: `{combined['negative_count']}`",
        f"- **Feature Coverage**: `{cov['features_covered_count']}/{cov['features_total']}` (`F1`–`F35`)",
        f"- **Edge Case Coverage**: `{cov['edge_cases_covered_count']}/{cov['edge_cases_total']}` (`E1`–`E12`)",
        f"- **Feature Area Coverage**: `{cov['feature_areas_covered_count']}/{cov['feature_areas_total']}` (`FA-01`–`FA-16`)",
        "",
        "## Tier Breakdown",
        "",
        "| Tier | Total | Passed | Failed | Negative | Duration (ms) |",
        "|------|------:|-------:|-------:|---------:|--------------:|",
    ]

    for tier_key, summary in payload["tiers"].items():
        lines.append(
            f"| Tier {tier_key} | {summary['total']} | {summary['passed']} | {summary['failed']} | "
            f"{summary['negative_count']} | {summary['duration_ms']:.2f} |"
        )

    lines.extend([
        "",
        "## Feature Area Breakdown (Combined)",
        "",
        "| Feature Area | Total | Passed | Failed |",
        "|--------------|------:|-------:|-------:|",
    ])
    for fa, stats in sorted(combined["per_feature_area"].items()):
        lines.append(f"| {fa} | {stats['total']} | {stats['passed']} | {stats['failed']} |")

    if payload["validation_errors"]:
        lines.extend(["", "## Validation Errors", ""])
        for err in payload["validation_errors"]:
            lines.append(f"- {err}")

    failed_results = [r for r in combined["results"] if not r["passed"]]
    if failed_results:
        lines.extend(["", "## Failed Checks", ""])
        for r in failed_results:
            lines.append(f"- `{r['test_id']}`: {r['message']}")

    if payload.get("device_steps"):
        lines.extend(["", "## Device Execution Steps", ""])
        for step in payload["device_steps"]:
            mark = "PASS" if step["passed"] else "FAIL"
            lines.append(f"- **{mark}** `{step['name']}`: {step['detail']}")

    lines.append("")
    return "\n".join(lines)


def _write_reports(report_arg: str, payload: dict[str, Any]) -> tuple[Path, Path]:
    json_path, md_path = _resolve_report_paths(report_arg)
    json_path.parent.mkdir(parents=True, exist_ok=True)
    md_path.parent.mkdir(parents=True, exist_ok=True)
    json_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
    md_path.write_text(_render_markdown_report(payload), encoding="utf-8")
    return json_path, md_path


def _build_payload(
    *,
    mode: str,
    tier_arg: str,
    all_cases: list[E2eTestCase],
    validation_errors: list[str],
    tier_summaries: dict[str, SuiteSummary],
    combined_summary: SuiteSummary,
    exit_code: int,
    device_steps: list[dict[str, Any]] | None = None,
) -> dict[str, Any]:
    features_covered = sorted(
        {f for tc in all_cases for f in tc.mapped_features},
        key=lambda f: int(f[1:]) if f.startswith("F") and f[1:].isdigit() else 999,
    )
    edges_covered = sorted(
        {e for tc in all_cases for e in tc.edge_cases},
        key=lambda e: int(e[1:]) if e.startswith("E") and e[1:].isdigit() else 999,
    )
    fas_covered = sorted({tc.feature_area for tc in all_cases})

    return {
        "mode": mode,
        "tier": tier_arg,
        "generated_at_utc": datetime.now(timezone.utc).isoformat(),
        "exit_code": exit_code,
        "validation_errors": validation_errors,
        "coverage": {
            "total_cases": len(all_cases),
            "features_covered_count": len(features_covered),
            "features_total": len(ALL_FEATURES),
            "features_covered": features_covered,
            "edge_cases_covered_count": len(edges_covered),
            "edge_cases_total": len(EDGE_CASES),
            "edge_cases_covered": edges_covered,
            "feature_areas_covered_count": len(fas_covered),
            "feature_areas_total": len(FEATURE_AREAS),
            "feature_areas_covered": fas_covered,
        },
        "tiers": {k: to_dict(v) for k, v in tier_summaries.items()},
        "combined": to_dict(combined_summary),
        "device_steps": device_steps or [],
    }


def _run_infra_mode(args: argparse.Namespace, selected_tiers: list[str]) -> int:
    port = 0 if args.port is None else args.port
    all_cases, validation_errors = _validate_selected_tiers(selected_tiers)

    tier_summaries: dict[str, SuiteSummary] = {}
    all_results: list[TestExecutionResult] = []

    if not validation_errors:
        server = MockIptvServer(host="127.0.0.1", port=port, slow_default_delay=0.2, quiet=True)
        server.start()
        try:
            for tier_key in selected_tiers:
                mod = _TIER_MODULES[tier_key]
                cases = mod.get_tests()
                results = mod.run_infra_checks(server.base_url)
                summary = summarize_results(results, cases, tier=int(tier_key))
                tier_summaries[tier_key] = summary
                all_results.extend(results)
        finally:
            server.stop()

    combined = summarize_results(all_results, all_cases, tier=args.tier)
    exit_code = 0 if (not validation_errors and combined.failed == 0 and combined.total == len(all_cases)) else 1

    payload = _build_payload(
        mode="infra",
        tier_arg=args.tier,
        all_cases=all_cases,
        validation_errors=validation_errors,
        tier_summaries=tier_summaries,
        combined_summary=combined,
        exit_code=exit_code,
    )

    if args.report:
        j_path, m_path = _write_reports(args.report, payload)
        print(f"Reports written: {j_path} , {m_path}")

    print(
        f"[E2E infra | tier={args.tier}] total={combined.total} passed={combined.passed} "
        f"failed={combined.failed} features={payload['coverage']['features_covered_count']}/35 "
        f"edges={payload['coverage']['edge_cases_covered_count']}/12"
    )
    if validation_errors:
        for err in validation_errors:
            print(f"VALIDATION ERROR: {err}", file=sys.stderr)
    if combined.failed > 0:
        for r in combined.results:
            if not r.passed:
                print(f"FAILED {r.test_id}: {r.message}", file=sys.stderr)
    return exit_code


def _run_serve_mode(args: argparse.Namespace) -> int:
    port = 18080 if args.port is None else args.port
    server = MockIptvServer(host="127.0.0.1", port=port, quiet=False)
    server.start()
    try:
        print(f"LuminaTV MockIptvServer listening at {server.base_url}")
        print("Key routes:")
        print(f"  Health : {server.base_url}/health")
        print(f"  REST v1: {server.base_url}/api/v1/channels (X-API-Key: lumina-test-key)")
        print(f"  M3U    : {server.base_url}/m3u/india_standard.m3u")
        print(f"  EPG IST: {server.base_url}/epg/india_ist.xml")
        print(f"  Xtream : {server.base_url}/player_api.php?username=lumina_user&password=lumina_pass")
        print("Press Ctrl+C to stop.")
        while True:
            time.sleep(0.5)
    except KeyboardInterrupt:
        print("\nStopping MockIptvServer...")
    finally:
        server.stop()
    return 0


def _gradle_cmd() -> list[str]:
    if os.name == "nt":
        return [str(PROJECT_ROOT / "gradlew.bat")]
    return [str(PROJECT_ROOT / "gradlew")]


def _run_device_mode(args: argparse.Namespace, selected_tiers: list[str]) -> int:
    from e2e.adb.adb_driver import (
        AdbDriver,
        AdbError,
        DEFAULT_PORT,
        parse_ui_hierarchy,
        scan_logcat_crashes,
    )

    port = DEFAULT_PORT if args.port is None else args.port
    all_cases, validation_errors = _validate_selected_tiers(selected_tiers)
    device_steps: list[dict[str, Any]] = []
    tier_summaries: dict[str, SuiteSummary] = {}
    all_results: list[TestExecutionResult] = []

    try:
        driver = AdbDriver(project_root=PROJECT_ROOT)
    except AdbError as exc:
        print(f"DEVICE PREFLIGHT FAILED: {exc}", file=sys.stderr)
        return 1

    preflight = driver.preflight_check(serial=args.serial)
    device_steps.append({
        "name": "adb_preflight",
        "passed": preflight.ready,
        "detail": preflight.message,
    })
    if not preflight.ready:
        print(f"DEVICE PREFLIGHT FAILED: {preflight.message}", file=sys.stderr)
        combined = summarize_results(all_results, all_cases, tier=args.tier)
        if args.report:
            payload = _build_payload(
                mode="device",
                tier_arg=args.tier,
                all_cases=all_cases,
                validation_errors=validation_errors,
                tier_summaries=tier_summaries,
                combined_summary=combined,
                exit_code=1,
                device_steps=device_steps,
            )
            _write_reports(args.report, payload)
        return 1

    device = driver.require_device(serial=args.serial)
    server = MockIptvServer(host="127.0.0.1", port=port, quiet=True)
    _, actual_port = server.start()
    reverse_active = False
    device_ok = True

    try:
        driver.setup_reverse(local_port=actual_port, remote_port=18080, serial=device.serial)
        reverse_active = True
        device_steps.append({
            "name": "adb_reverse",
            "passed": True,
            "detail": f"tcp:18080 -> host tcp:{actual_port} on {device.serial}",
        })

        for tier_key in selected_tiers:
            mod = _TIER_MODULES[tier_key]
            cases = mod.get_tests()
            results = mod.run_infra_checks(server.base_url)
            tier_summaries[tier_key] = summarize_results(results, cases, tier=int(tier_key))
            all_results.extend(results)

        gradle = _gradle_cmd()
        for task in (":app:assembleDebug", ":app:testDebugUnitTest"):
            proc = subprocess.run(
                [*gradle, task],
                cwd=str(PROJECT_ROOT),
                capture_output=True,
                text=True,
                encoding="utf-8",
                errors="replace",
                timeout=600.0,
            )
            ok = proc.returncode == 0
            if not ok:
                device_ok = False
            device_steps.append({
                "name": f"gradle_{task}",
                "passed": ok,
                "detail": f"exit={proc.returncode}",
            })

        android_test_dir = PROJECT_ROOT / "app" / "src" / "androidTest"
        if android_test_dir.is_dir():
            proc = subprocess.run(
                [*gradle, ":app:connectedDebugAndroidTest"],
                cwd=str(PROJECT_ROOT),
                capture_output=True,
                text=True,
                encoding="utf-8",
                errors="replace",
                timeout=900.0,
            )
            ok = proc.returncode == 0
            if not ok:
                device_ok = False
            device_steps.append({
                "name": "gradle_:app:connectedDebugAndroidTest",
                "passed": ok,
                "detail": f"exit={proc.returncode}",
            })

        driver.clear_logcat(serial=device.serial)
        driver.install_apk(serial=device.serial)
        driver.launch_app(stop_first=True, serial=device.serial)
        time.sleep(2.0)
        pid = driver.get_app_pid(serial=device.serial)
        ui_xml = driver.dump_ui_hierarchy(serial=device.serial)
        nodes = parse_ui_hierarchy(ui_xml)
        crashes = scan_logcat_crashes(driver.read_logcat(serial=device.serial))

        runtime_ok = pid is not None and len(nodes) > 0 and len(crashes) == 0
        if not runtime_ok:
            device_ok = False
        device_steps.append({
            "name": "adb_launch_ui_logcat",
            "passed": runtime_ok,
            "detail": f"pid={pid}, ui_nodes={len(nodes)}, crashes={len(crashes)}",
        })
    finally:
        if reverse_active:
            driver.remove_reverse(remote_port=18080, serial=device.serial)
        server.stop()

    combined = summarize_results(all_results, all_cases, tier=args.tier)
    exit_code = 0 if (not validation_errors and combined.failed == 0 and device_ok) else 1
    if args.report:
        payload = _build_payload(
            mode="device",
            tier_arg=args.tier,
            all_cases=all_cases,
            validation_errors=validation_errors,
            tier_summaries=tier_summaries,
            combined_summary=combined,
            exit_code=exit_code,
            device_steps=device_steps,
        )
        j_path, m_path = _write_reports(args.report, payload)
        print(f"Reports written: {j_path} , {m_path}")
    return exit_code


def main(argv: list[str] | None = None) -> int:
    _ensure_localhost_no_proxy()
    parser = argparse.ArgumentParser(description="LuminaTV Opaque-Box E2E Test Runner")
    parser.add_argument(
        "--mode",
        choices=("infra", "device", "serve"),
        default="infra",
        help="Execution mode: host infra verification, live ADB device run, or foreground mock server.",
    )
    parser.add_argument(
        "--tier",
        choices=("1", "2", "3", "4", "all"),
        default="all",
        help="Suite tier to validate and execute (1, 2, 3, 4, or all).",
    )
    parser.add_argument(
        "--report",
        default=None,
        help="Output path prefix (or .json/.md path) for JSON + Markdown test reports.",
    )
    parser.add_argument(
        "--port",
        type=int,
        default=None,
        help="MockIptvServer bind port (default: 0 for infra, 18080 for device/serve).",
    )
    parser.add_argument(
        "--serial",
        default=None,
        help="Optional ADB device serial for --mode=device.",
    )

    args = parser.parse_args(argv)
    selected_tiers = ["1", "2", "3", "4"] if args.tier == "all" else [args.tier]

    if args.mode == "serve":
        return _run_serve_mode(args)
    if args.mode == "device":
        return _run_device_mode(args, selected_tiers)
    return _run_infra_mode(args, selected_tiers)


if __name__ == "__main__":
    raise SystemExit(main())
