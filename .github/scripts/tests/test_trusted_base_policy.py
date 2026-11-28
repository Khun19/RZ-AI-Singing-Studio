#!/usr/bin/env python3
"""Independent mutation tests for YAML-aware policy validation."""
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]
CHECKER = ROOT / ".github/scripts/trusted-base-policy-audit.py"
SAFE = (ROOT / ".github/workflows/automatic-pr-merge.yml").read_text(encoding="utf-8")
class Tests(unittest.TestCase):
    def check(self, text):
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / "candidate.yml"
            p.write_text(text, encoding="utf-8")
            return subprocess.run(["python3", str(CHECKER), str(p)], capture_output=True, text=True)
    def reject(self, text):
        r = self.check(text)
        self.assertNotEqual(r.returncode, 0, r.stdout + r.stderr)
    def test_safe_baseline(self):
        r = self.check(SAFE)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
    def test_invalid_yaml(self): self.reject(SAFE + "\ninvalid: [\n")
    def test_multiple_documents(self): self.reject(SAFE + "\n---\nname: second\n")
    def test_nested_permissions(self): self.reject(SAFE.replace("    steps:", "    permissions:\n      contents: write\n    steps:", 1))
    def test_write_all(self): self.reject(SAFE.replace("contents: write", "contents: write-all"))
    def test_write_grant(self): self.reject(SAFE.replace("contents: write", "contents: read"))
    def test_anchor(self): self.reject(SAFE.replace("permissions:", "permissions: &p", 1))
    def test_alias(self): self.reject(SAFE + "\nextra: *p\n")
    def test_merge_key(self): self.reject(SAFE + "\nextra:\n  <<: {x: y}\n")
    def test_wrong_branch(self): self.reject(SAFE.replace("branches: [main]", "branches: [dev]"))
    def test_branch_exclusion_rejected(self):
        self.reject(SAFE.replace("branches: [main]", "branches: [main, '!main']"))
    def test_concurrency_cancel_true_rejected(self):
        self.reject(SAFE.replace("cancel-in-progress: false", "cancel-in-progress: true"))
    def test_concurrency_group_collision_rejected(self):
        self.reject(SAFE.replace("automatic-merge-pr-${{ github.event.pull_request.number }}", "android-ci-${{ github.event.pull_request.number }}"))
    def test_missing_job_guard(self): self.reject(SAFE.replace("github.event.pull_request.draft == false", "github.event.pull_request.draft == true", 1))
    def test_missing_draft_api_check(self): self.reject(SAFE.replace(' and .draft == false', ""))
    def test_missing_head_sha_api_check(self): self.reject(SAFE.replace(" and .head.sha == $head", ""))
    def test_missing_base_sha_api_check(self): self.reject(SAFE.replace(" and .base.sha == $base", ""))
    def test_missing_identity_api_check(self): self.reject(SAFE.replace(" and .head.repo.full_name == $repo", ""))
    def test_missing_head_sha_format(self): self.reject(SAFE.replace('[[ "$EXPECTED_HEAD_SHA" =~ ^[0-9a-f]{40}$ ]]', "echo skipped"))
    def test_merge_cli(self): self.reject(SAFE.replace("set -euo pipefail", "gh pr merge 2 --auto"))
    def test_merge_api(self): self.reject(SAFE.replace("set -euo pipefail", "gh api repos/x/pulls/2/merge"))
    def test_eval(self): self.reject(SAFE.replace("set -euo pipefail", 'eval "gh pr merge 2"'))
    def test_shell_c(self): self.reject(SAFE.replace("set -euo pipefail", 'bash -c "gh pr merge 2"'))
    def test_command_substitution(self): self.reject(SAFE.replace("set -euo pipefail", "X=$(printf gh)"))
    def test_base64_pipe(self): self.reject(SAFE.replace("set -euo pipefail", "base64 -d payload | sh"))
    def test_variable_alias(self): self.reject(SAFE.replace("set -euo pipefail", "GH=gh; $GH pr merge 2"))
    def test_quoted_fragment(self): self.reject(SAFE.replace("set -euo pipefail", "g''h pr merge 2"))
    def test_shell_continuation(self): self.reject(SAFE.replace("set -euo pipefail", "gh \\\n pr merge 2"))
    def test_job_write_all_permissions_rejected(self):
        mutated = SAFE.replace("    steps:", "    permissions: write-all\n    steps:", 1)
        self.reject(mutated)
    def test_extra_trigger_rejected(self):
        self.reject(SAFE.replace("on:\n", "on:\n  workflow_dispatch: {}\n", 1))
    def test_guard_or_true_bypass_rejected(self):
        self.reject(SAFE.replace("github.event.pull_request.draft == false",
                                 "github.event.pull_request.draft == false || true", 1))
    def test_additional_job_rejected(self):
        extra = "\n  extra-job:\n    if: github.event.pull_request.base.ref == 'main' && github.event.pull_request.head.repo.full_name == github.repository && github.event.pull_request.draft == false\n    steps:\n      - run: echo unexpected\n"
        self.reject(SAFE + extra)
    def test_backslash_continued_merge_rejected(self):
        mutated = SAFE.replace("gh pr merge", "gh " + chr(92) + "\n            pr merge")
        self.reject(mutated)

    def test_actual_automatic_merge_workflow_passes(self):
        candidate = ROOT / ".github/workflows/automatic-pr-merge.yml"
        result = self.check(candidate.read_text(encoding="utf-8"))
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_harness_checks_out_trusted_base_only(self):
        import yaml
        harness_path = ROOT / ".github/workflows/trusted-base-policy-harness.yml"
        harness = yaml.load(harness_path.read_text(encoding="utf-8"), Loader=yaml.BaseLoader)
        self.assertIn("pull_request_target", harness["on"])
        self.assertEqual(harness["permissions"], {"contents": "read", "pull-requests": "read"})
        jobs = harness["jobs"]
        self.assertEqual(len(jobs), 1)
        steps = next(iter(jobs.values()))["steps"]
        self.assertNotIn("concurrency", harness)
        job = next(iter(jobs.values()))
        self.assertEqual(job["if"], "github.event.pull_request.base.ref == 'main' && github.event.pull_request.draft == false")
        self.assertEqual(len(steps), 3)
        checkout = next(step for step in steps if step.get("uses", "").startswith("actions/checkout@"))
        self.assertEqual(checkout["uses"], "actions/checkout@11bd71901bbe5b1630ceea73d27597364c9af683")
        self.assertTrue(checkout["with"]["ref"].endswith("github.event.pull_request.base.sha }}"))
        self.assertEqual(checkout["with"]["persist-credentials"], "false")
        self.assertTrue(any("PyYAML==6.0.2" in step.get("run", "") for step in steps))
        fetch_step = next(step for step in steps if step.get("name") == "Verify event and fetch candidate workflow as data")
        self.assertIn("CANDIDATE_REPO", fetch_step["env"])
        self.assertIn("raw.githubusercontent.com", fetch_step["run"])
        shell_check = subprocess.run(["bash", "-n"], input=fetch_step["run"], capture_output=True, text=True)
        self.assertEqual(shell_check.returncode, 0, shell_check.stdout + shell_check.stderr)
        self.assertNotIn("head.repo.full_name == github.repository", job["if"])
        self.assertTrue(any("trusted-base-policy-audit.py candidate-workflow.yml" in step.get("run", "") for step in steps))

if __name__ == "__main__":
    unittest.main(verbosity=2)
