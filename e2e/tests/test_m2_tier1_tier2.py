"""Verification suite for E2E-M2 catalog models, Tier 1 & Tier 2 suites, and live execution."""

from __future__ import annotations

from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import json
import unittest

from e2e.server.mock_iptv_server import MockIptvServer
from e2e.suites import catalog_models, tier1_features, tier2_boundaries
from e2e.suites.catalog_models import (
    ALL_FEATURES,
    EDGE_CASES,
    FEATURE_AREAS,
    E2eTestCase,
    execute_verifier_map,
    summarize_results,
    to_dict,
    validate_suite,
)


class TestM2Tier1AndTier2(unittest.TestCase):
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

    def test_tier1_catalog_completeness_and_validation(self) -> None:
        cases = tier1_features.get_tests()
        self.assertGreaterEqual(len(cases), 80)

        fa_counts = Counter(tc.feature_area for tc in cases)
        for fa in FEATURE_AREAS:
            self.assertGreaterEqual(fa_counts[fa], 5, f"Tier 1 {fa} has < 5 tests")

        errors = validate_suite(
            cases,
            expected_tier=1,
            min_per_fa=5,
            require_negative=False,
            require_all_features=True,
            verifier_registry=tier1_features.get_verifier_registry(),
        )
        self.assertEqual(errors, [])

        covered_features = {f for tc in cases for f in tc.mapped_features}
        self.assertEqual(covered_features, set(ALL_FEATURES))

    def test_tier2_catalog_completeness_edges_and_negative_coverage(self) -> None:
        cases = tier2_boundaries.get_tests()
        self.assertGreaterEqual(len(cases), 80)

        fa_counts = Counter(tc.feature_area for tc in cases)
        neg_counts = Counter(tc.feature_area for tc in cases if tc.is_negative)
        for fa in FEATURE_AREAS:
            self.assertGreaterEqual(fa_counts[fa], 5, f"Tier 2 {fa} has < 5 tests")
            self.assertGreaterEqual(neg_counts[fa], 1, f"Tier 2 {fa} has no negative test")

        self.assertGreaterEqual(sum(neg_counts.values()), 32)

        errors = validate_suite(
            cases,
            expected_tier=2,
            min_per_fa=5,
            require_negative=True,
            require_all_edge_cases=True,
            verifier_registry=tier2_boundaries.get_verifier_registry(),
        )
        self.assertEqual(errors, [])

        covered_edges = {e for tc in cases for e in tc.edge_cases}
        self.assertEqual(covered_edges, set(EDGE_CASES))

        combined_features = {
            f for tc in (tier1_features.get_tests() + cases) for f in tc.mapped_features
        }
        self.assertEqual(combined_features, set(ALL_FEATURES))

    def test_catalog_models_serialization_and_negative_validation(self) -> None:
        sample = tier1_features.get_tests()[0]
        encoded = json.dumps(to_dict(sample))
        decoded = json.loads(encoded)
        self.assertEqual(decoded["test_id"], sample.test_id)
        self.assertEqual(decoded["feature_area"], sample.feature_area)
        self.assertIsInstance(decoded["adb_actions"], list)
        self.assertIsInstance(decoded["device_assertions"], list)

        # Negative validation checks: duplicate ID, missing verifier, bad edge case
        bad_case = E2eTestCase(
            test_id=sample.test_id,
            tier=99,
            feature_area="FA-99",
            mapped_features=("F999",),
            title="",
            is_negative=False,
            preconditions=(),
            server_endpoint="",
            expected_assertions=(),
            verifier_fn_name="missing_fn",
            adb_actions=(),
            device_assertions=(),
            edge_cases=("E99",),
        )
        errs = validate_suite([sample, bad_case], expected_tier=1, verifier_registry={})
        self.assertTrue(any("Duplicate test_id" in e for e in errs))
        self.assertTrue(any("invalid tier" in e for e in errs))
        self.assertTrue(any("unknown edge case" in e for e in errs))

        # execute_verifier_map captures AssertionError/Exception without aborting
        def _boom(_: str) -> str:
            raise AssertionError("forced failure")

        res = execute_verifier_map([sample], {sample.verifier_fn_name: _boom}, self.base_url)
        self.assertEqual(len(res), 1)
        self.assertFalse(res[0].passed)
        self.assertIn("forced failure", res[0].message)

    def test_tier1_and_tier2_live_infra_checks_pass_idempotently(self) -> None:
        t1_cases = tier1_features.get_tests()
        t2_cases = tier2_boundaries.get_tests()

        # Run 1 + Run 2 WITHOUT reset_state() to verify strict idempotency
        for run_idx in (1, 2):
            with self.subTest(tier=1, run=run_idx):
                t1_results = tier1_features.run_infra_checks(self.base_url)
                t1_summary = summarize_results(t1_results, t1_cases, tier=1)
                self.assertEqual(t1_summary.total, len(t1_cases))
                self.assertEqual(
                    t1_summary.failed,
                    0,
                    f"Tier 1 run {run_idx} failures: {[r for r in t1_results if not r.passed]}",
                )
                self.assertEqual(t1_summary.passed, len(t1_cases))
                self.assertEqual(len(t1_summary.feature_areas_covered), 16)
                self.assertEqual(set(t1_summary.mapped_features_covered), set(ALL_FEATURES))

                summary_json = json.dumps(to_dict(t1_summary))
                self.assertIn('"failed": 0', summary_json)

            with self.subTest(tier=2, run=run_idx):
                t2_results = tier2_boundaries.run_infra_checks(self.base_url)
                t2_summary = summarize_results(t2_results, t2_cases, tier=2)
                self.assertEqual(t2_summary.total, len(t2_cases))
                self.assertEqual(
                    t2_summary.failed,
                    0,
                    f"Tier 2 run {run_idx} failures: {[r for r in t2_results if not r.passed]}",
                )
                self.assertEqual(t2_summary.passed, len(t2_cases))
                self.assertEqual(len(t2_summary.feature_areas_covered), 16)
                self.assertEqual(set(t2_summary.edge_cases_covered), set(EDGE_CASES))
                self.assertGreaterEqual(t2_summary.negative_count, 32)

                summary_json = json.dumps(to_dict(t2_summary))
                self.assertIn('"failed": 0', summary_json)

    def test_tier1_and_tier2_concurrent_parallel_execution_is_race_free(self) -> None:
        t1_cases = tier1_features.get_tests()
        t2_cases = tier2_boundaries.get_tests()

        with ThreadPoolExecutor(max_workers=4) as pool:
            jobs = [
                ("T1-worker-1", t1_cases, 1, pool.submit(tier1_features.run_infra_checks, self.base_url)),
                ("T2-worker-1", t2_cases, 2, pool.submit(tier2_boundaries.run_infra_checks, self.base_url)),
                ("T1-worker-2", t1_cases, 1, pool.submit(tier1_features.run_infra_checks, self.base_url)),
                ("T2-worker-2", t2_cases, 2, pool.submit(tier2_boundaries.run_infra_checks, self.base_url)),
            ]
            for label, cases, tier, future in jobs:
                with self.subTest(worker=label):
                    results = future.result(timeout=60.0)
                    summary = summarize_results(results, cases, tier=tier)
                    failures = [(r.test_id, r.message) for r in results if not r.passed]
                    self.assertEqual(summary.total, len(cases), f"{label} total mismatch")
                    self.assertEqual(summary.failed, 0, f"{label} concurrent failures: {failures}")
                    self.assertEqual(summary.passed, len(cases), f"{label} passed mismatch")


if __name__ == "__main__":
    unittest.main()
