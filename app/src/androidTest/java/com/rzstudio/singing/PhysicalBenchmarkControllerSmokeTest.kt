package com.rzstudio.singing

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue\nimport org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhysicalBenchmarkControllerSmokeTest {
    @Test fun controllerEmitsExplicitNotRunAcceptanceAndEngineEvidence() {
        PhysicalBenchmarkController().use { controller ->
            val evidence = controller.evidenceJson()
            assertTrue(evidence.contains("\"schema\":\"rz-physical-benchmark-b2-v1\""))
            assertTrue(evidence.contains("\"controllerState\":\"IDLE\""))
            assertTrue(evidence.contains("\"physicalDeviceAcceptance\":\"NOT_RUN\""))
            assertTrue(evidence.contains("\"engineDiagnostics\":{"))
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
