package com.rzstudio.singing

import java.io.File
import java.time.Instant

/** B2 controller for repeatable user-triggered benchmark sessions. */
class PhysicalBenchmarkController(
    private val engine: AudioEngine = AudioEngine(),
    private val clock: () -> String = { Instant.now().toString() }
) : AutoCloseable {
    enum class State { IDLE, STARTING, RUNNING, STOPPING, COMPLETE, FAILED }
    @Volatile var state: State = State.IDLE
        private set
    private var startedAt: String? = null
    private var stoppedAt: String? = null
    private var startResult: Int? = null
    private var stopResult: Int? = null
    private var failure: String? = null

    @Synchronized fun start(): Int {
        check(state == State.IDLE || state == State.COMPLETE || state == State.FAILED) { "Cannot start from $state" }
        state = State.STARTING
        startedAt = clock()
        stoppedAt = null
        failure = null
        stopResult = null
        val result = try { engine.start() } catch (t: Throwable) {
            failure = t.message ?: t.javaClass.simpleName
            state = State.FAILED
            throw t
        }
        startResult = result
        if (result == 0) state = State.RUNNING else {
            failure = "Engine start returned $result"
            state = State.FAILED
        }
        return result
    }

    @Synchronized fun stop(): Int {
        check(state == State.RUNNING || state == State.FAILED) { "Cannot stop from $state" }
        state = State.STOPPING
        val result = engine.stop()
        stopResult = result
        stoppedAt = clock()
        if (result == 0 && failure == null) state = State.COMPLETE else {
            failure = failure ?: "Engine stop returned $result"
            state = State.FAILED
        }
        return result
    }

    /** Wraps native diagnostics as a JSON object; no latency claims are inferred. */
    @Synchronized fun evidenceJson(): String {
        val native = engine.diagnostics()
        return """{"schema":"rz-physical-benchmark-b2-v1","controllerState":"$state","startedAt":${jsonString(startedAt)},"stoppedAt":${jsonString(stoppedAt)},"startResult":${startResult ?: "null"},"stopResult":${stopResult ?: "null"},"failure":${jsonString(failure)},"physicalDeviceAcceptance":"NOT_RUN","engineDiagnostics":$native}"""
    }

    fun export(file: File): File {
        file.parentFile?.mkdirs()
        file.writeText(evidenceJson())
        return file
    }

    @Synchronized override fun close() {
        if (state == State.RUNNING) stop()
        engine.close()
    }

    private fun jsonString(value: String?): String = value?.let {
        "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""
    } ?: "null"
}
