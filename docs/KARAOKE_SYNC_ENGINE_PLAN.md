# KARA-001 — Synchronized Karaoke Recording Engine

**Status:** In progress; implementation and acceptance are not complete.  
**Depends on:** Oboe full-duplex engine and PR #34 exact-source provenance fix.  
**Scope:** Play a user-authorized local backing track while capturing microphone PCM, preserve a common session timeline, and produce aligned source tracks plus a mixed preview/export.

## Non-goals for this milestone

- No AI vocal separation, cloud AI, API key, lyrics, pitch correction, or automatic mastering.
- No YouTube audio extraction or recording of unauthorized playback.
- No Bluetooth zero-latency promise.
- No replacement of the existing microphone-only take workflow until the synchronized path passes acceptance.

## Proposed pipeline

1. Resolve the selected local audio URI and retain read access for the session.
2. Decode with Android MediaExtractor/MediaCodec on a worker thread; never decode or perform file I/O on the Oboe callback.
3. Convert decoded PCM to the engine's negotiated sample rate and stereo Float PCM. Channel conversion and resampling must be explicit and tested; do not relabel sample rates.
4. Pre-buffer playback PCM before starting the full-duplex engine. Start capture and playback against one monotonic session clock.
5. Feed playback PCM through the existing bounded playback ring. Drain mono captured PCM from the capture ring on a worker thread into a durable PCM/WAV source track.
6. Record actual engine sample rate, session start, decoded media PTS, captured frame count, playback frame count, queue underruns/dropouts, endpoint XRuns and route changes.
7. Align using measured timestamps/frame counts; do not assume the two tracks are aligned merely because they started in the same UI action.
8. Mix only after the session is stopped and source tracks are safely flushed. Preserve both original tracks if mix/export fails.

## Confirmed integration hazard

The original Oboe `AudioEngine.start()` reset both PCM rings, which would discard a pre-buffered backing track. The first implementation slice now adds an explicit lifecycle contract:
- `preparePlaybackSession()` is allowed only after streams are fully torn down; it clears stale capture/playback PCM and session counters.
- The producer can queue decoded stereo PCM while the engine is stopped.
- A prepared playback queue is preserved by the next `start()`; unprepared starts retain the legacy reset behavior used by the physical benchmark.
- Playback remains silent and does not count app-queue underruns until `armPlayback(minimumBufferedSamples)` succeeds.
- Arming requires a running engine, a positive even sample count (complete interleaved stereo pairs), and sufficient queued samples.
- The first armed callback records the capture-frame index at the playback start boundary; diagnostics expose the armed state and frame index.
- Preparing is rejected while streams are running or still owned by the engine, preventing a reset race after callback failure.
- Physical benchmark mode remains unarmed and continues to treat intentional silence as non-underrun.

The code path and API have been added, and instrumentation coverage currently checks stale-queue clearing, fresh pre-buffer queueing, stopped-state arm rejection and stereo-pair validation. The critical queue-preservation-through-start and first-callback frame capture still require runtime instrumentation and exact-head CI; they are not yet accepted.

## Threading and reliability rules

- Oboe callbacks must remain allocation-free, lock-free, and free of disk/network/codec/UI work.
- Decode, resample, PCM queueing, capture draining, and file writing run on bounded worker/IO paths.
- Use explicit bounded queues and back-pressure. An overrun/underrun must be counted and surfaced; never silently drop or fabricate samples.
- Stop, permission denial, route change, decoder failure, low storage, app interruption and process death must leave recoverable source data or a clearly failed session.
- Avoid starting capture until playback pre-buffer threshold is met. Record the actual first queued/played frame and capture frame origin.
- Do not claim monitoring latency and final-track alignment are the same measurement.

## Incremental implementation sequence

1. Add deterministic session-timeline math and unit tests.
2. Add decoder/PCM format negotiation and conversion tests.
3. Add pre-buffered synchronized engine session controller.
4. Add durable capture drain and source-track persistence.
5. Add deterministic alignment/mix stage that preserves originals.
6. Add instrumentation tests with generated audio fixtures and long-duration drift/dropout checks.
7. Run exact-head CI and inspect the exact APK.
8. Run a 30–60 second then full-song Redmi physical test with matching source SHA and APK SHA; extend to longer sessions before feature acceptance.

## Acceptance gates

- Imported backing playback starts and completes without UI-thread blocking.
- Captured voice and backing have a measurable common timeline and reproducible start offset.
- No unreported queue overflow/underrun; endpoint XRun counters are recorded where supported.
- Full-song drift and alignment error are measured against a generated reference; acceptance thresholds must be declared before the test.
- Source tracks remain playable and intact if mixing fails.
- Final mix plays in an external Android audio player and reports truthful codec/sample-rate/channel metadata.
- API 31 and API 35 CI coverage passes; physical acceptance is separate and must use the exact tested APK.

Until every gate passes, KARA-001 remains **In progress**, not Verified working.
