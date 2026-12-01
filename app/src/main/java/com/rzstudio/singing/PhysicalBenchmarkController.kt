package com.rzstudio.singing

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.security.MessageDigest
import java.time.Instant

/** B2 controller for repeatable user-triggered benchmark sessions. */
class PhysicalBenchmarkController(
    private val context: Context? = null,
    private val sourceSha: String? = null,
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
    private var sessionStartElapsedMs: Long? = null
    private var sessionDurationMs: Long? = null
    private var devicesAtStartJson: String? = null
    private var devicesAtStopJson: String? = null

    @Synchronized fun start(): Int {
        check(state == State.IDLE || state == State.COMPLETE || state == State.FAILED) { "Cannot start from $state" }
        state = State.STARTING
        startedAt = clock()
        sessionStartElapsedMs = SystemClock.elapsedRealtime()
        sessionDurationMs = null
        devicesAtStartJson = context?.let { audioDeviceInventoryJson(it) }
        devicesAtStopJson = null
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
        devicesAtStopJson = context?.let { audioDeviceInventoryJson(it) }
        sessionDurationMs = sessionStartElapsedMs?.let { (SystemClock.elapsedRealtime() - it).coerceAtLeast(0L) }
        if (result == 0 && failure == null) state = State.COMPLETE else {
            failure = failure ?: "Engine stop returned $result"
            state = State.FAILED
        }
        return result
    }

    @Synchronized fun evidenceJson(): String {
        val native = engine.diagnostics()
        val apkSha = context?.let { sha256(File(it.applicationInfo.sourceDir)) }
        val deviceJson = context?.let {
            "\"manufacturer\":${jsonString(Build.MANUFACTURER)},\"model\":${jsonString(Build.MODEL)},\"sdk\":${Build.VERSION.SDK_INT},\"packageName\":${jsonString(it.packageName)}"
        } ?: "\"deviceContext\":null"
        return """{"schema":"rz-physical-benchmark-b2-v1","controllerState":"$state","startedAt":${jsonString(startedAt)},"stoppedAt":${jsonString(stoppedAt)},"startResult":${startResult ?: "null"},"stopResult":${stopResult ?: "null"},"sessionDurationMs":${sessionDurationMs ?: "null"},"failure":${jsonString(failure)},"deviceInventory":{"atStart":${devicesAtStartJson ?: "null"},"atStop":${devicesAtStopJson ?: "null"},"inventorySnapshotsOnly":true,"routeChangeTracking":"NOT_IMPLEMENTED"},"provenance":{"sourceSha":${jsonString(sourceSha)},"sourceShaStatus":${jsonString(if (sourceSha == null) "NOT_SUPPLIED" else "SUPPLIED")},"apkSha256":${jsonString(apkSha)},"apkSha256Status":${jsonString(if (apkSha == null) "UNAVAILABLE" else "CALCULATED")},$deviceJson},"physicalDeviceAcceptance":"NOT_RUN","engineDiagnostics":$native}"""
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


    @Suppress("DEPRECATION")
    private fun audioDeviceInventoryJson(ctx: Context): String? = try {
        val manager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val devices = manager.getDevices(AudioManager.GET_DEVICES_ALL)
        devices.joinToString(prefix = "[", postfix = "]") { device ->
            "{\"id\":" + device.id + ",\"type\":" + device.type + ",\"productName\":" + jsonString(device.productName?.toString()) + ",\"isSource\":" + device.isSource + ",\"isSink\":" + device.isSink + "}"
        }
    } catch (_: Exception) { null }

    private fun sha256(file: File): String? = try {
        if (!file.exists() || !file.isFile) return null
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Exception) { null }

    private fun jsonString(value: String?): String = value?.let {
        "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""
    } ?: "null"
}
