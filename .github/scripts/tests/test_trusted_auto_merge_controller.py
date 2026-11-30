#!/usr/bin/env python3
"""Regression checks for the trusted-base auto-merge controller."""
from pathlib import Path
import unittest
import yaml

ROOT = Path(__file__).resolve().parents[3]
WORKFLOW = ROOT / ".github/workflows/trusted-auto-merge-controller.yml"

class TrustedControllerTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = yaml.load(WORKFLOW.read_text(encoding="utf-8"), Loader=yaml.BaseLoader)

    def test_pull_request_target_only(self):
        self.assertEqual(set(self.data["on"]), {"pull_request_target"})
        self.assertEqual(self.data["on"]["pull_request_target"]["branches"], ["main"])

    def test_workflow_permissions_are_read_only(self):
        self.assertEqual(self.data["permissions"], {"contents": "read", "pull-requests": "read"})

    def test_jobs_are_separated(self):
        jobs = self.data["jobs"]
        self.assertEqual(set(jobs), {"policy-audit", "request-native-auto-merge"})
        self.assertEqual(jobs["request-native-auto-merge"]["needs"], ["policy-audit"])

    def test_audit_job_is_read_only_and_checks_trusted_base(self):
        job = self.data["jobs"]["policy-audit"]
        self.assertEqual(job["permissions"], {"contents": "read", "pull-requests": "read"})
        checkout = next(step for step in job["steps"] if step.get("uses", "").startswith("actions/checkout@"))
        self.assertEqual(checkout["uses"], "actions/checkout@11bd71901bbe5b1630ceea73d27597364c9af683")
        self.assertEqual(checkout["with"]["ref"], "$" + "{{ github.event.pull_request.base.sha }}")
        self.assertEqual(checkout["with"]["persist-credentials"], "false")

    def test_bootstrap_and_trust_sensitive_paths_are_rejected(self):
        scripts = "\n".join(step.get("run", "") for step in self.data["jobs"]["policy-audit"]["steps"])
        for path in (
            ".github/workflows/trusted-auto-merge-controller.yml",
            ".github/scripts/trusted-base-policy-audit.py",
            ".github/workflows/trusted-base-policy-harness.yml",
            ".github/scripts/tests/test_trusted_auto_merge_controller.py",
        ):
            self.assertIn(path, scripts)
        self.assertIn("pulls/$PR_NUMBER/files", scripts)
        self.assertIn("Blocked trust-boundary change", scripts)

    def test_privileged_job_has_narrow_permission(self):
        job = self.data["jobs"]["request-native-auto-merge"]
        self.assertEqual(job["permissions"], {"contents": "read", "pull-requests": "write"})
        self.assertIn("needs.policy-audit.result == 'success'", job["if"])

    def test_exact_head_merge_and_identity_revalidation(self):
        scripts = [step.get("run", "") for step in self.data["jobs"]["request-native-auto-merge"]["steps"]]
        script = "\n".join(scripts)
        self.assertIn("and .head.sha == $head", script)
        self.assertIn("and .base.sha == $base", script)
        self.assertIn("--match-head-commit \"$EXPECTED_HEAD_SHA\"", script)
        self.assertIn("--auto --squash", script)

    def test_no_candidate_checkout_or_execution_in_privileged_job(self):
        job = self.data["jobs"]["request-native-auto-merge"]
        self.assertFalse(any(step.get("uses", "").startswith("actions/checkout@") for step in job["steps"]))
        self.assertFalse(any("candidate" in step.get("run", "").lower() and "exec" in step.get("run", "").lower()
                            for step in job["steps"]))

if __name__ == "__main__":
    unittest.main(verbosity=2)
