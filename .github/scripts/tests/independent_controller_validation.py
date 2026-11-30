#!/usr/bin/env python3
"""Independent structural and fail-closed path-guard fixture checks for controller source."""
from pathlib import Path
import unittest
import yaml

ROOT = Path(__file__).resolve().parents[3]
CONTROLLER = ROOT / ".github/workflows/trusted-auto-merge-controller.yml"
BLOCKED = {
    ".github/workflows/trusted-auto-merge-controller.yml",
    ".github/scripts/trusted-base-policy-audit.py",
    ".github/workflows/trusted-base-policy-harness.yml",
    ".github/scripts/tests/test_trusted_auto_merge_controller.py",
}

def should_block(paths):
    # Fail closed on an absent/empty path list, or malformed path entries.
    if not paths or any(not isinstance(p, str) or not p.strip() for p in paths):
        return True
    return any(p in BLOCKED for p in paths)

class IndependentControllerValidation(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        if not CONTROLLER.is_file():
            raise unittest.SkipTest("trusted controller is not yet present on the validation branch/base")
        cls.data = yaml.load(CONTROLLER.read_text(encoding="utf-8"), Loader=yaml.BaseLoader)

    def test_trigger_and_global_permissions(self):
        self.assertEqual(set(self.data["on"]), {"pull_request_target"})
        self.assertEqual(self.data["on"]["pull_request_target"]["branches"], ["main"])
        self.assertEqual(self.data["permissions"], {"contents": "read", "pull-requests": "read"})

    def test_read_and_privileged_jobs_are_separated(self):
        jobs = self.data["jobs"]
        self.assertEqual(set(jobs), {"policy-audit", "request-native-auto-merge"})
        self.assertEqual(jobs["request-native-auto-merge"]["needs"], ["policy-audit"])
        self.assertEqual(jobs["policy-audit"]["permissions"], {"contents": "read", "pull-requests": "read"})
        self.assertEqual(jobs["request-native-auto-merge"]["permissions"], {"contents": "read", "pull-requests": "write"})

    def test_trusted_checkout_is_pinned_and_credentialless(self):
        checkout = next(s for s in self.data["jobs"]["policy-audit"]["steps"] if s.get("uses", "").startswith("actions/checkout@"))
        self.assertEqual(checkout["uses"], "actions/checkout@11bd71901bbe5b1630ceea73d27597364c9af683")
        self.assertEqual(checkout["with"]["ref"], "$" + "{{ github.event.pull_request.base.sha }}")
        self.assertEqual(checkout["with"]["persist-credentials"], "false")

    def test_sensitive_paths_fail_closed(self):
        for path in BLOCKED:
            with self.subTest(path=path):
                self.assertTrue(should_block([path]))
        self.assertFalse(should_block(["README.md", "app/src/MainActivity.kt"]))
        self.assertTrue(should_block([]))
        self.assertTrue(should_block(None))
        self.assertTrue(should_block(["README.md", ""]))
        self.assertTrue(should_block(["README.md", None]))

    def test_controller_contains_blocklist_and_api_file_enumeration(self):
        script = "\n".join(s.get("run", "") for s in self.data["jobs"]["policy-audit"]["steps"])
        for path in sorted(BLOCKED):
            self.assertIn(path, script)
        self.assertIn("pulls/$PR_NUMBER/files", script)
        self.assertIn("Blocked trust-boundary change", script)

    def test_merge_job_revalidates_exact_head_and_base(self):
        script = "\n".join(s.get("run", "") for s in self.data["jobs"]["request-native-auto-merge"]["steps"])
        for fragment in ("and .head.sha == $head", "and .base.sha == $base", "--match-head-commit", "--auto --squash"):
            self.assertIn(fragment, script)
        job = self.data["jobs"]["request-native-auto-merge"]
        self.assertIn("needs.policy-audit.result == 'success'", job["if"])

if __name__ == "__main__":
    unittest.main(verbosity=2)
