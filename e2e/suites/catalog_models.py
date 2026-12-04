"""Structured E2E test case catalog models, validation, serialization, and runner helpers."""

from __future__ import annotations

from dataclasses import asdict, dataclass, is_dataclass
import time
from typing import Any, Callable, Mapping, Sequence

FEATURE_AREAS: tuple[str, ...] = tuple(f"FA-{idx:02d}" for idx in range(1, 17))
ALL_FEATURES: tuple[str, ...] = tuple(f"F{idx}" for idx in range(1, 36))
EDGE_CASES: tuple[str, ...] = tuple(f"E{idx}" for idx in range(1, 13))

FA_TO_FEATURES: dict[str, tuple[str, ...]] = {
    "FA-01": ("F1", "F35"),
    "FA-02": ("F2", "F3"),
    "FA-03": ("F4", "F5"),
    "FA-04": ("F4", "F6"),
    "FA-05": ("F4", "F7", "F9"),
    "FA-06": ("F8",),
    "FA-07": ("F10", "F11", "F12", "F13", "F14"),
    "FA-08": ("F15", "F16"),
    "FA-09": ("F17", "F18"),
    "FA-10": ("F19", "F20"),
    "FA-11": ("F21", "F22"),
    "FA-12": ("F23", "F24"),
    "FA-13": ("F25", "F26"),
    "FA-14": ("F27", "F28", "F29"),
    "FA-15": ("F30", "F31", "F32", "F33"),
    "FA-16": ("F34", "F35"),
}

_VALID_TIERS = (1, 2, 3, 4)


def _coerce_str_tuple(value: Sequence[str] | str) -> tuple[str, ...]:
    if isinstance(value, str):
        return (value,) if value else ()
    return tuple(str(item) for item in value)


@dataclass(frozen=True)
class E2eTestCase:
    """Immutable specification of a single opaque-box E2E test case."""

    test_id: str
    tier: int
    feature_area: str
    mapped_features: tuple[str, ...]
    title: str
    is_negative: bool
    preconditions: tuple[str, ...]
    server_endpoint: str
    expected_assertions: tuple[str, ...]
    verifier_fn_name: str
    adb_actions: tuple[str, ...] = ()
    device_assertions: tuple[str, ...] = ()
    edge_cases: tuple[str, ...] = ()

    def __post_init__(self) -> None:
        object.__setattr__(self, "mapped_features", _coerce_str_tuple(self.mapped_features))
        object.__setattr__(self, "preconditions", _coerce_str_tuple(self.preconditions))
        object.__setattr__(self, "expected_assertions", _coerce_str_tuple(self.expected_assertions))
        object.__setattr__(self, "adb_actions", _coerce_str_tuple(self.adb_actions))
        object.__setattr__(self, "device_assertions", _coerce_str_tuple(self.device_assertions))
        object.__setattr__(self, "edge_cases", _coerce_str_tuple(self.edge_cases))


@dataclass(frozen=True)
class TestExecutionResult:
    """Outcome of running a single E2E verification check."""

    test_id: str
    passed: bool
    duration_ms: float
    message: str


@dataclass(frozen=True)
class SuiteSummary:
    """Aggregated summary of a suite execution."""

    tier: int | str
    total: int
    passed: int
    failed: int
    negative_count: int
    duration_ms: float
    feature_areas_covered: tuple[str, ...]
    mapped_features_covered: tuple[str, ...]
    edge_cases_covered: tuple[str, ...]
    per_feature_area: dict[str, dict[str, int]]
    failed_ids: tuple[str, ...]
    results: tuple[TestExecutionResult, ...]


def to_dict(obj: Any) -> Any:
    """Convert dataclasses, tuples, lists, and nested structures into JSON-serializable primitives."""
    if is_dataclass(obj) and not isinstance(obj, type):
        return {k: to_dict(v) for k, v in asdict(obj).items()}
    if isinstance(obj, (list, tuple)):
        return [to_dict(item) for item in obj]
    if isinstance(obj, dict):
        return {str(k): to_dict(v) for k, v in obj.items()}
    return obj


def validate_test_case(
    tc: E2eTestCase,
    verifier_registry: Mapping[str, Callable[[str], str | None]] | None = None,
) -> list[str]:
    """Return a list of schema/contract validation errors for a single E2eTestCase."""
    errors: list[str] = []
    if not tc.test_id or not tc.test_id.strip():
        errors.append("Empty test_id")
    if tc.tier not in _VALID_TIERS:
        errors.append(f"{tc.test_id}: invalid tier {tc.tier!r} (expected 1..4)")
    if tc.feature_area not in FEATURE_AREAS:
        errors.append(f"{tc.test_id}: invalid feature_area {tc.feature_area!r}")
    if not tc.mapped_features:
        errors.append(f"{tc.test_id}: mapped_features must not be empty")
    else:
        for feat in tc.mapped_features:
            if feat not in ALL_FEATURES:
                errors.append(f"{tc.test_id}: unknown mapped feature {feat!r}")
    if not tc.title or not tc.title.strip():
        errors.append(f"{tc.test_id}: title must not be empty")
    if not tc.preconditions:
        errors.append(f"{tc.test_id}: preconditions must not be empty")
    if not tc.server_endpoint or not tc.server_endpoint.strip():
        errors.append(f"{tc.test_id}: server_endpoint must not be empty")
    if not tc.expected_assertions:
        errors.append(f"{tc.test_id}: expected_assertions must not be empty")
    if not tc.verifier_fn_name or not tc.verifier_fn_name.strip():
        errors.append(f"{tc.test_id}: verifier_fn_name must not be empty")
    elif verifier_registry is not None and tc.verifier_fn_name not in verifier_registry:
        errors.append(f"{tc.test_id}: verifier {tc.verifier_fn_name!r} missing from registry")
    if not tc.adb_actions:
        errors.append(f"{tc.test_id}: adb_actions must not be empty")
    if not tc.device_assertions:
        errors.append(f"{tc.test_id}: device_assertions must not be empty")
    for ec in tc.edge_cases:
        if ec not in EDGE_CASES:
            errors.append(f"{tc.test_id}: unknown edge case {ec!r}")
    return errors


def validate_suite(
    cases: Sequence[E2eTestCase],
    *,
    expected_tier: int | None = None,
    min_per_fa: int = 5,
    require_negative: bool = False,
    require_all_features: bool = False,
    require_all_edge_cases: bool = False,
    verifier_registry: Mapping[str, Callable[[str], str | None]] | None = None,
) -> list[str]:
    """Validate an entire test case suite against coverage and metadata contracts."""
    errors: list[str] = []
    seen_ids: set[str] = set()
    fa_counts: dict[str, int] = {fa: 0 for fa in FEATURE_AREAS}
    covered_features: set[str] = set()
    covered_edges: set[str] = set()
    negative_count = 0

    for tc in cases:
        if tc.test_id in seen_ids:
            errors.append(f"Duplicate test_id: {tc.test_id}")
        seen_ids.add(tc.test_id)

        if expected_tier is not None and tc.tier != expected_tier:
            errors.append(f"{tc.test_id}: expected tier {expected_tier}, got {tc.tier}")

        errors.extend(validate_test_case(tc, verifier_registry=verifier_registry))

        if tc.feature_area in fa_counts:
            fa_counts[tc.feature_area] += 1
        covered_features.update(tc.mapped_features)
        covered_edges.update(tc.edge_cases)
        if tc.is_negative:
            negative_count += 1

    if min_per_fa > 0:
        for fa in FEATURE_AREAS:
            if fa_counts[fa] < min_per_fa:
                errors.append(f"{fa}: expected >= {min_per_fa} tests, found {fa_counts[fa]}")

    if require_negative and negative_count == 0:
        errors.append("Suite requires at least one negative test (is_negative=True)")

    if require_all_features:
        missing_features = [f for f in ALL_FEATURES if f not in covered_features]
        if missing_features:
            errors.append(f"Missing mapped features: {missing_features}")

    if require_all_edge_cases:
        missing_edges = [e for e in EDGE_CASES if e not in covered_edges]
        if missing_edges:
            errors.append(f"Missing edge cases: {missing_edges}")

    return errors


def summarize_results(
    results: Sequence[TestExecutionResult],
    cases: Sequence[E2eTestCase] | None = None,
    *,
    tier: int | str = "all",
) -> SuiteSummary:
    """Aggregate execution results into a structured SuiteSummary."""
    case_by_id: dict[str, E2eTestCase] = {tc.test_id: tc for tc in (cases or ())}
    per_fa: dict[str, dict[str, int]] = {}
    features_covered: set[str] = set()
    edges_covered: set[str] = set()
    negative_count = 0

    for tc in case_by_id.values():
        features_covered.update(tc.mapped_features)
        edges_covered.update(tc.edge_cases)
        if tc.is_negative:
            negative_count += 1

    passed_count = 0
    failed_ids: list[str] = []
    total_duration = 0.0

    for res in results:
        total_duration += res.duration_ms
        if res.passed:
            passed_count += 1
        else:
            failed_ids.append(res.test_id)

        tc = case_by_id.get(res.test_id)
        fa = tc.feature_area if tc is not None else "UNKNOWN"
        bucket = per_fa.setdefault(fa, {"total": 0, "passed": 0, "failed": 0})
        bucket["total"] += 1
        if res.passed:
            bucket["passed"] += 1
        else:
            bucket["failed"] += 1

    total = len(results)
    failed_count = total - passed_count
    sorted_fas = tuple(sorted(per_fa.keys()))
    sorted_features = tuple(
        sorted(features_covered, key=lambda f: int(f[1:]) if f.startswith("F") and f[1:].isdigit() else 999)
    )
    sorted_edges = tuple(
        sorted(edges_covered, key=lambda e: int(e[1:]) if e.startswith("E") and e[1:].isdigit() else 999)
    )

    return SuiteSummary(
        tier=tier,
        total=total,
        passed=passed_count,
        failed=failed_count,
        negative_count=negative_count,
        duration_ms=round(total_duration, 3),
        feature_areas_covered=sorted_fas,
        mapped_features_covered=sorted_features,
        edge_cases_covered=sorted_edges,
        per_feature_area=per_fa,
        failed_ids=tuple(failed_ids),
        results=tuple(results),
    )


def execute_verifier_map(
    cases: Sequence[E2eTestCase],
    verifiers: Mapping[str, Callable[[str], str | None]],
    base_url: str,
) -> list[TestExecutionResult]:
    """Execute each test case's registered verifier against base_url without aborting on failures."""
    results: list[TestExecutionResult] = []
    for tc in cases:
        fn = verifiers.get(tc.verifier_fn_name)
        t0 = time.perf_counter()
        if fn is None:
            elapsed = (time.perf_counter() - t0) * 1000.0
            results.append(
                TestExecutionResult(
                    test_id=tc.test_id,
                    passed=False,
                    duration_ms=round(elapsed, 3),
                    message=f"Verifier function {tc.verifier_fn_name!r} not found",
                )
            )
            continue

        try:
            detail = fn(base_url)
            elapsed = (time.perf_counter() - t0) * 1000.0
            results.append(
                TestExecutionResult(
                    test_id=tc.test_id,
                    passed=True,
                    duration_ms=round(elapsed, 3),
                    message=detail or "OK",
                )
            )
        except Exception as exc:
            elapsed = (time.perf_counter() - t0) * 1000.0
            results.append(
                TestExecutionResult(
                    test_id=tc.test_id,
                    passed=False,
                    duration_ms=round(elapsed, 3),
                    message=f"{type(exc).__name__}: {exc}",
                )
            )
    return results
