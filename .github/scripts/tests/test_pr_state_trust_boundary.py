#!/usr/bin/env python3
"""Independent fixtures execute the jq predicate used by the merge workflow."""
import json
from pathlib import Path
import re
import subprocess
import unittest
import yaml

ROOT = Path(__file__).resolve().parents[3]
WORKFLOW = ROOT / ".github/workflows/automatic-pr-merge.yml"
EXPECTED_REPO = "Khun19/RZ-AI-Singing-Studio"
EXPECTED_HEAD = "a" * 40
EXPECTED_BASE = "b" * 40


def extract_live_jq_predicate():
    data = yaml.load(WORKFLOW.read_text(encoding="utf-8"), Loader=yaml.BaseLoader)
    steps = next(iter(data["jobs"].values()))["steps"]
    script = steps[0]["run"]
    match = re.search(r"jq -e .*? '\n(.*?)\n\s*' <<<", script, re.S)
    if not match:
        raise AssertionError("could not extract jq predicate from live workflow")
    return match.group(1)


def fixture():
    return {
        "state": "open",
        "merged": False,
        "draft": False,
        "base": {"ref": "main", "sha": EXPECTED_BASE},
        "head": {"repo": {"full_name": EXPECTED_REPO}, "sha": EXPECTED_HEAD},
    }


class PRStateTrustBoundaryTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.predicate = extract_live_jq_predicate()

    def evaluate(self, pr):
        return subprocess.run(
            ["jq", "-e", "--arg", "repo", EXPECTED_REPO,
             "--arg", "head", EXPECTED_HEAD, "--arg", "base", EXPECTED_BASE,
             self.predicate],
            input=json.dumps(pr), text=True, capture_output=True,
        )

    def test_valid_open_non_draft_exact_head_is_accepted(self):
        self.assertEqual(self.evaluate(fixture()).returncode, 0)

    def test_head_sha_mismatch_is_blocked(self):
        pr = fixture()
        pr["head"]["sha"] = "c" * 40
        self.assertNotEqual(self.evaluate(pr).returncode, 0)

    def test_base_sha_mismatch_is_blocked(self):
        pr = fixture()
        pr["base"]["sha"] = "d" * 40
        self.assertNotEqual(self.evaluate(pr).returncode, 0)

    def test_draft_pr_is_blocked(self):
        pr = fixture()
        pr["draft"] = True
        self.assertNotEqual(self.evaluate(pr).returncode, 0)

    def test_closed_pr_is_blocked(self):
        pr = fixture()
        pr["state"] = "closed"
        self.assertNotEqual(self.evaluate(pr).returncode, 0)

    def test_merged_pr_is_blocked_even_if_state_is_open_fixture(self):
        pr = fixture()
        pr["merged"] = True
        self.assertNotEqual(self.evaluate(pr).returncode, 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
