package com.rzstudio.singing

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhysicalBenchmarkControllerSmokeTest {
    @Test fun controllerEmitsExplicitNotRunAcceptanceAndEngineEvidence() {
        PhysicalBenchmarkController().use { controller ->
            val evidence = controller.evidenceJson()
            val parsed = JSONObject(evidence)
            assertTrue(parsed.getString("schema") == "rz-physical-benchmark-b2-v1")
            assertTrue(parsed.getString("controllerState") == "IDLE")
            assertTrue(parsed.getString("physicalDeviceAcceptance") == "NOT_RUN")
            assertTrue(parsed.has("sessionDurationMs"))
            assertTrue(parsed.getJSONObject("provenance").has("sourceShaStatus"))
            val sourceSha = parsed.getJSONObject("provenance").optString("sourceSha", "")
            if (BuildConfig.SOURCE_COMMIT_SHA.matches(Regex("^[0-9a-fA-F]{40}$"))) {
                assertTrue(sourceSha == BuildConfig.SOURCE_COMMIT_SHA)
                assertTrue(parsed.getJSONObject("provenance").getString("sourceShaStatus") == "SUPPLIED")
            } else {
                assertTrue(sourceSha.isEmpty())
                assertTrue(parsed.getJSONObject("provenance").getString("sourceShaStatus") == "NOT_SUPPLIED")
            }
            assertTrue(parsed.getJSONObject("provenance").has("apkSha256Status"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("running"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("outputDeviceId"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("inputDeviceId"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("outputStreamRouteObserved"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("inputStreamRouteObserved"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("outputStreamFormatCode"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("inputStreamFormatCode"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("inputFramesPerBurst"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("inputBufferSizeFrames"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("inputBufferCapacityFrames"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("outputXRunCount"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("inputXRunCount"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("outputXRunSupported"))
            assertTrue(parsed.getJSONObject("engineDiagnostics").has("inputXRunSupported"))
            assertTrue(parsed.getJSONObject("deviceInventory").has("atStart"))
            assertTrue(parsed.getJSONObject("deviceInventory").has("atStop"))
            assertTrue(parsed.getJSONObject("deviceInventory").getBoolean("inventorySnapshotsOnly"))
            assertTrue(parsed.getJSONObject("deviceInventory").getString("routeChangeTracking") == "ANDROID_AUDIO_DEVICE_CALLBACK_EVENTS")
            assertTrue(parsed.getJSONObject("deviceInventory").getJSONArray("events").length() == 0)
        }
    }

    @Test fun deviceInventorySnapshotsAreValidJsonWhenContextAvailable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PhysicalBenchmarkController(context = context).use { controller ->
            val parsed = JSONObject(controller.evidenceJson())
            val inventory = parsed.getJSONObject("deviceInventory")
            val devices = inventory.optJSONArray("atStart")
            if (devices != null) {
                for (index in 0 until devices.length()) {
                    val device = devices.getJSONObject(index)
                    assertTrue(device.has("id"))
                    assertTrue(device.has("type"))
                    assertTrue(device.has("productName"))
                    assertTrue(device.has("isSource"))
                    assertTrue(device.has("isSink"))
                }
            }
        }
    }

    @Test fun diagnosticModeMarksUnconsumedPcmQueueMetricsNotApplicable() {
        AudioEngine().use { engine ->
            engine.setDiagnosticMode(true)
            val diagnostics = JSONObject(engine.diagnostics())
            assertTrue(diagnostics.getBoolean("diagnosticMode"))
            assertTrue(!diagnostics.getBoolean("captureQueueMetricsApplicable"))
            assertTrue(!diagnostics.getBoolean("playbackQueueMetricsApplicable"))
            assertTrue(diagnostics.isNull("captureDroppedFrames"))
            assertTrue(diagnostics.isNull("playbackUnderrunSamples"))
            assertTrue(diagnostics.isNull("captureQueueSamples"))
        }
    }

    @Test fun controllerRejectsStopBeforeStart() {
        PhysicalBenchmarkController().use { controller ->
            try {
                controller.stop()
                throw AssertionError("stop-before-start must be rejected")
            } catch (_: IllegalStateException) {
                // Expected state-machine guard.
            }
        }
    }
}
