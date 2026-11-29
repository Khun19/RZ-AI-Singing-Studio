package com.rzstudio.singing

import android.media.AudioRecord
import android.media.AudioFormat
import android.media.MediaRecorder
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.max

/**
 * Bounded capture-only probe. Run separately on emulators and physical devices;
 * it is not a latency/round-trip or Oboe comparison.
 * Unsupported/no-input emulator configurations are skipped, not treated as app failures.
 */
@RunWith(AndroidJUnit4::class)
class AudioApiBenchmarkTest {
    @Test
    fun nativeAudioRecordCaptureProbe() {
        val rates = intArrayOf(48_000, 44_100, 16_000)
        var selectedRate = 0
        var minBuffer = 0
        for (rate in rates) {
            val size = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (size > 0) {
                selectedRate = rate
                minBuffer = size
                break
            }
        }
        assumeTrue("No supported PCM capture configuration on this device", selectedRate > 0 && minBuffer > 0)

        val bufferBytes = max(minBuffer, selectedRate / 10 * 2)
        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                selectedRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
            )
        }.getOrNull()
        assumeTrue("AudioRecord construction unavailable on this device", recorder != null)
        recorder!!
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            assumeTrue("AudioRecord failed to initialize; capture unavailable on this test device", false)
        }

        val buffer = ShortArray(bufferBytes / 2)
        val durationsMs = mutableListOf<Long>()
        var totalFrames = 0L
        var errors = 0
        try {
            val started = runCatching { recorder.startRecording() }.isSuccess &&
                recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING
            assumeTrue("Audio capture could not start on this test device", started)
            val deadline = System.nanoTime() + 5_000_000_000L
            while (System.nanoTime() < deadline) {
                val start = System.nanoTime()
                val count = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                val elapsed = (System.nanoTime() - start) / 1_000_000L
                durationsMs.add(elapsed)
                if (count > 0) totalFrames += count else errors++
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
        assumeTrue("No PCM frames captured; this environment provides no usable input", totalFrames > 0)
        val sorted = durationsMs.sorted()
        val p50 = sorted[sorted.size / 2]
        val p95 = sorted[(sorted.size * 95 / 100).coerceAtMost(sorted.lastIndex)]
        Log.i(
            "RZ_AUDIO_BENCH",
            "mode=capture-only api=${android.os.Build.VERSION.SDK_INT} device=${android.os.Build.DEVICE} " +
                "rate=$selectedRate channel=mono pcm=s16 bufferBytes=$bufferBytes minBufferBytes=$minBuffer " +
                "reads=${durationsMs.size} frames=$totalFrames errors=$errors readMsP50=$p50 readMsP95=$p95"
        )
    }
}
