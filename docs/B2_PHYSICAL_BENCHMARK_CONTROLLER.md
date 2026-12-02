# B2 — Physical Benchmark Controller

## Scope
Build on the B1 callback diagnostics (PR #31, base commit `4fe64503af7d6fd72cf787fa5a0080a5598cd46b`) without replacing the current engine or recorder path.

## Controller requirements
- Deterministic Start / Stop lifecycle and state machine (IDLE, STARTING, RUNNING, STOPPING, COMPLETE, FAILED).
- Explicit AAudio request where supported; report actual Oboe backend, never label a request as a verified backend without checking stream properties.
- Record negotiated input/output stream configuration separately: sample rate, channels, format code, frames per burst, buffer size/capacity, backend, sharing mode, numeric stream device ID, and an explicit observed-route flag (true only when Oboe exposes a non-negative stream device ID). This is device-ID evidence, not a human-readable route-name guarantee.
- Capture Android audio-device inventory snapshots at session start/stop (device ID/type/product name/source/sink flags). Stream route IDs/configuration are separate native Oboe evidence and are not inferred from inventory callbacks.
- Subscribe to Android AudioDeviceCallback while a controller session is active and export add/remove events with timestamps and device metadata. These system device events are not proof of which device the Oboe streams are routed to; actual route verification remains unresolved.
- Report input/output device IDs and Oboe stream XRun counters separately. XRun query errors/unavailable support must serialize as null with support status; never infer a measured zero.
- Input configuration must be reported separately and only when an input stream is opened.
- XRun metric: use Oboe/AAudio-supported counter if available; otherwise emit null / unsupported, never synthesize a value.
- Define app-level playback queue shortfall (sample count) and capture ring-buffer drops (frame count) separately from endpoint XRun counts; do not treat them as interchangeable.
- Add callback-duration histogram and aggregate statistics from B1; label bucket-derived percentile estimates as approximate.
- Export a session JSON file locally using safe app storage and Android share/export UI; no audio content or telemetry upload.
- Evidence provenance: source commit SHA and installed APK SHA-256, build/package version, device model/API, benchmark timestamp and duration.
- Handle interruption, permission failure, stream error, repeated start/stop and cleanup; ensure counters reset per session and lifecycle. Unregister AudioDeviceCallback on stop/close.
- Do not declare physical acceptance automatically. Report evidence and status as NOT_RUN until reviewed.

## Proposed JSON schema
```json
{
  "schema_version": "2",
  "status": "complete|failed",
  "started_at": "...",
  "duration_ms": 0,
  "device": {"model": "...", "api_level": 0},
  "app": {"version": "...", "package": "..."},
  "provenance": {"source_sha": null, "apk_sha256": null},
  "stream": {
    "requested_api": "AAUDIO",
    "actual_api": "AAUDIO|OPENSL_ES|UNSPECIFIED|null",
    "route": null,
    "sample_rate_hz": null,
    "channels": null,
    "format": null,
    "frames_per_burst": null,
    "buffer_frames": null,
    "buffer_capacity_frames": null
  },
  "metrics": {
    "callbacks": 0,
    "callback_duration_histogram": {},
    "p50_approx_us": null,
    "p95_approx_us": null,
    "p99_approx_us": null,
    "max_us": null,
    "xrun_count": null,
    "xrun_supported": false,
    "playback_underrun_samples": 0,
    "capture_dropped_frames": 0
  },
  "acceptance": "NOT_RUN"
}
```

## Implementation sequence
1. Audit exact B1 source tree and establish API contracts.
2. Controller lifecycle + explicit backend request and actual backend reporting.
3. Stream configuration and route fields.
4. Metric semantics and optional XRun support.
5. JSON serialization, schema tests, export/share.
6. Provenance binding.
7. JVM/native/instrumentation tests and exact-head CI.
8. Physical Redmi M2007J22C/API 31 run; compare with API 35 emulator evidence. Physical acceptance remains separately reviewed.

## Physical benchmark metric semantics and final snapshot

- The physical benchmark runs the Oboe input/output streams in endpoint-diagnostic mode. It intentionally does not enqueue playback PCM or retain captured PCM in the app rings.
- In this mode, capture-ring overflow and playback-queue starvation are not applicable. Serialize captureDroppedFrames, playbackUnderrunSamples, and captureQueueSamples as null, with explicit applicability flags; do not report these as hardware dropouts or underruns.
- Keep endpoint XRun counters separate. Query supported Oboe XRun counters after requesting stream stop but before closing either stream.
- Cache the final stream diagnostics before stream close. The exported post-stop report must retain negotiated sample rate, channel/format, device IDs, backend, sharing mode, XRun support/count and callback totals instead of reporting only CLOSED / -1.
- streamSnapshotCapturedBeforeClose must be true only when that pre-close snapshot was captured.
- This diagnostic mode is opt-in and defaults off, preserving the regular PCM ring-buffer path for production recording/playback.

## Safety / acceptance
- No audio content is recorded, uploaded, or retained by this benchmark controller.
- No production backend promotion or merge implied by CI.
- Oboe endpoint XRun counts and app ring-buffer shortfall/drop counters are different metrics and must remain separately named and interpreted.
- Missing route, XRun, source SHA, APK SHA, or device evidence must be explicitly represented as unavailable, not guessed.
- Keep PR draft until validation is complete.

## Current implementation update — 2026-12-02

- Added an in-app Physical Audio Benchmark panel with explicit Start/Stop controls.
- Microphone permission is requested only when the user starts a benchmark. The UI states that capture is transient and no audio file is saved or uploaded.
- Added Android document-picker JSON export so the user can save the evidence report locally.
- Corrected device-inventory snapshot serialization to emit valid nested JSON and added an instrumentation test that parses the report with an Android context.
- B1 exact-head CI: Run #236 passed for `4fe64503af7d6fd72cf787fa5a0080a5598cd46b`.
- Previous B2 exact-head CI: Run #241 passed for `6f8635306937b973e8fa7ea173485af9747d4892`; its APK SHA-256 was `74d2d7ed850db5e32b340f329a42da91253365542307ad050fc5f61984aa91b0`.
- Current updated PR #32 head: `e5ceac155e4f9bfdaf06a3c5d609031ad61280f3`; CI Run #252 is in progress. The previous Run #241 does not validate this newer head.
- Physical Redmi M2007J22C acceptance remains `NOT_RUN`. Do not treat the in-app controller, emulator tests, or exported report schema as physical acceptance.
- Source SHA is optional and currently reports `NOT_SUPPLIED` unless the build integration supplies it. APK SHA-256 is calculated from the installed APK.
