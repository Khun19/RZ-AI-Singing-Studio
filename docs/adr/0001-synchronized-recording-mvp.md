# ADR: Synchronized Backing Playback and Vocal Capture MVP

- Status: Proposed
- Date: 2026-11-29
- Scope: prove reliable synchronized backing playback and microphone capture before AI processing.

## Context

The current MVP imports and previews a selected song and records microphone-only AAC/M4A takes. These paths are not yet a synchronized karaoke recording workflow. Preserve the existing MediaPlayer/MediaRecorder baseline until a new path passes acceptance.

## Decision under evaluation

Implement an independently testable synchronized session layer, without replacing the baseline recorder in this phase:

1. Model a session state machine (idle, prepared, recording, paused, stopping, completed, failed).
2. Establish a session clock and record backing-play start, capture-start, pause/resume, interruption and stop timestamps using a monotonic clock.
3. Start backing playback and capture through a coordinated session operation; document unavoidable platform scheduling jitter rather than claiming sample-perfect synchronization.
4. Persist session metadata and raw vocal take safely. Do not destructively rewrite the source backing file.
5. Derive alignment offsets from captured timing metadata and validate the produced mix/alignment offline. No live-monitoring promise in this phase.
6. Keep current MediaRecorder path as baseline/fallback. Evaluate Oboe/AAudio separately, not as an assumed replacement.

## Acceptance gates

- State transitions and invalid-transition tests.
- Permission-denied and setup-failure handling.
- Start/stop and pause/resume timestamp integrity.
- Simulated audio-focus/interruption recovery; manual resume after interruption.
- Alignment measurement over short and long test tracks, including drift calculation.
- No source-file mutation; incomplete session/draft preserved on failure where possible.
- API 31 and API 35 emulator integration tests.
- Physical Redmi/API31 test required before device acceptance.
- Compare baseline MediaRecorder path with candidate native audio path; record latency, drift, glitch, CPU, memory and thermal observations.
- CI success, exact APK validation, emulator acceptance and physical acceptance remain distinct.

## Non-goals for this phase

Vocal separation, AI instrument generation, live effects, Bluetooth zero-latency monitoring, lyrics recognition, mastering and release signing.

## Evidence required

Attach exact source SHA, workflow run IDs, test results, APK SHA-256 and API/device details. Mark the feature Verified working only after the acceptance matrix passes.
