# Stage A — Audio source audit & benchmark harness (baseline SHA e52da29)

## Scope and evidence
This audit is pinned to main commit `e52da29c2dccc7b36b5bdc47add1c2c916b81fa3`. It is source inspection, not physical-device evidence.

## Findings
- `MainActivity.kt` currently owns UI, song selection/playback and mic-only recording in a single Compose function.
- Backing preview uses `MediaPlayer`; it is not synchronized with microphone recording.
- Capture uses `MediaRecorder` MIC → MPEG-4/AAC, 192 kbps, 44.1 kHz. This is encoded capture, not a PCM audio-engine abstraction.
- No audio timestamp/frame alignment, PCM buffer pipeline, route-aware monitoring, or drift measurements exist in the current capture path.
- The app has only RECORD_AUDIO permission; no foreground recording service or interruption/recovery orchestration is implemented.
- Existing tests cover take deletion safety, playback UI flow, and app smoke behavior; no audio-I/O performance benchmark is present.
- Gradle configuration uses Android SDK compile/target 35 and min SDK 31; no Oboe dependency exists in baseline.

## Harness added
The instrumented probe samples Android native `AudioRecord` capture for a bounded period and logs reproducible configuration and observations: selected sample rate/channel/PCM format, minimum buffer size, buffer read duration, returned frames, and read errors. This is a measurement scaffold, not a round-trip benchmark and not an Oboe comparison.

## Run and interpretation
Run the `AudioApiBenchmarkTest` on an emulator and physical device separately. Treat emulator results as harness/sanity evidence only. Capture output must be retained with device/API/route details. Repeat on the Redmi M2007J22C (API 31) before making device performance claims.

## Stage A gaps / next work
- Add output-side probe and timestamped input/output loopback/round-trip methodology.
- Add route scenarios (speaker, wired, Bluetooth), interruptions, route changes, recovery, and sustained thermal/CPU/memory measurement.
- Evaluate Oboe only after dependency/license review and implement an equivalent probe before comparing.
- No production engine selection is made here. MediaPlayer/MediaRecorder baseline remains intact.
