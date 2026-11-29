# Automatic Merge Smoke Test

This small documentation-only change is an end-to-end verification of the repository's automatic pull-request merge workflow.

The test is considered successful only if the PR is automatically queued by the workflow, all required `main` ruleset checks pass for the exact head commit, and GitHub merges it without a human approval or manual merge action.


## Controlled positive-control run (2026-11-30)

This branch is a documentation-only test of the native ruleset-gated auto-merge path. It must not change application code or trusted workflows. Acceptance requires the PR to merge automatically after all eight required checks pass, with exact-head protection, followed by verification of the resulting main commit and CI.
