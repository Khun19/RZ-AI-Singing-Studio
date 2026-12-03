package com.rzstudio.singing

import android.content.Context
import android.media.AudioManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/** B2 controller for repeatable user-triggered benchmark sessions. */
class PhysicalBenchmarkController(
    private val context: Context? = null,
    private val sourceSha: String? = BuildConfig.SOURCE_COMMIT_SHA.takeIf {
        it.matches(Regex("^[0-9a-fA-F]{40}$"))
    },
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
    private var finalEngineDiagnostics: String? = null
    private var devicesAtStartJson: String? = null
    private var devicesAtStopJson: String? = null
    private val routeEvents = CopyOnWriteArrayList<String>()
    private var registeredAudioDeviceCallback: AudioDeviceCallback? = null

    @Synchronized fun start(): Int {
        check(state == State.IDLE || state == State.COMPLETE || state == State.FAILED) { "Cannot start from $state" }
        state = State.STARTING
        startedAt = clock()
        sessionStartElapsedMs = SystemClock.elapsedRealtime()
        sessionDurationMs = null
        finalEngineDiagnostics = null
        devicesAtStartJson = context?.let { audioDeviceInventoryJson(it) }
        devicesAtStopJson = null
        routeEvents.clear()
        registerDeviceCallback()
        stoppedAt = null
        failure = null
        stopResult = null
        val result = try {
            // In benchmark mode, PCM queues have no producer/consumer by design.
            // Keep endpoint XRun and callback metrics, but mark app-queue metrics N/A.
            engine.setDiagnosticMode(true)
            engine.start()
        } catch (t: Throwable) {
            finalEngineDiagnostics = runCatching { engine.diagnostics() }.getOrNull()
            failure = t.message ?: t.javaClass.simpleName
            state = State.FAILED
            stoppedAt = clock()
            devicesAtStopJson = context?.let { audioDeviceInventoryJson(it) }
            sessionDurationMs = sessionStartElapsedMs?.let { (SystemClock.elapsedRealtime() - it).coerceAtLeast(0L) }
            unregisterDeviceCallback()
            runCatching { engine.setDiagnosticMode(false) }
            throw t
        }
        startResult = result
        if (result == 0) {
            state = State.RUNNING
        } else {
            failure = "Engine start returned $result"
            state = State.FAILED
            // A failed start is not an active session; release callback registration
            // and capture terminal timing/evidence immediately.
            stoppedAt = clock()
            devicesAtStopJson = context?.let { audioDeviceInventoryJson(it) }
            sessionDurationMs = sessionStartElapsedMs?.let {
                (SystemClock.elapsedRealtime() - it).coerceAtLeast(0L)
            }
            finalEngineDiagnostics = runCatching { engine.diagnostics() }.getOrNull()
            unregisterDeviceCallback()
            runCatching { engine.setDiagnosticMode(false) }
        }
        return result
    }

    @Synchronized fun stop(): Int {
        check(state == State.RUNNING || state == State.FAILED) { "Cannot stop from $state" }
        state = State.STOPPING
        var result = -1
        try {
            result = engine.stop()
            stopResult = result
            // Native stop captures negotiated stream fields and XRun counters before
            // closing streams; freeze that report for this controller session.
            finalEngineDiagnostics = engine.diagnostics()
            if (result != 0 && failure == null) failure = "Engine stop returned $result"
        } catch (t: Throwable) {
            failure = failure ?: (t.message ?: t.javaClass.simpleName)
        } finally {
            stoppedAt = clock()
            devicesAtStopJson = context?.let { audioDeviceInventoryJson(it) }
            unregisterDeviceCallback()
            sessionDurationMs = sessionStartElapsedMs?.let { (SystemClock.elapsedRealtime() - it).coerceAtLeast(0L) }
            if (finalEngineDiagnostics == null) {
                finalEngineDiagnostics = runCatching { engine.diagnostics() }.getOrNull()
            }
            runCatching { engine.setDiagnosticMode(false) }
            state = if (result == 0 && failure == null) State.COMPLETE else State.FAILED
        }
        return result
    }

    @Synchronized fun evidenceJson(): String {
        val native = finalEngineDiagnostics ?: engine.diagnostics()
        val apkSha = context?.let { sha256(File(it.applicationInfo.sourceDir)) }
        val deviceJson = context?.let {
            "\"manufacturer\":${jsonString(Build.MANUFACTURER)},\"model\":${jsonString(Build.MODEL)},\"sdk\":${Build.VERSION.SDK_INT},\"packageName\":${jsonString(it.packageName)}"
        } ?: "\"deviceContext\":null"
        return """{"schema":"rz-physical-benchmark-b2-v1","controllerState":"$state","startedAt":${jsonString(startedAt)},"stoppedAt":${jsonString(stoppedAt)},"startResult":${startResult ?: "null"},"stopResult":${stopResult ?: "null"},"sessionDurationMs":${sessionDurationMs ?: "null"},"failure":${jsonString(failure)},"deviceInventory":{"atStart":${devicesAtStartJson ?: "null"},"atStop":${devicesAtStopJson ?: "null"},"inventorySnapshotsOnly":true,"routeChangeTracking":"ANDROID_AUDIO_DEVICE_CALLBACK_EVENTS","events":[${routeEvents.joinToString(",")}]},"provenance":{"sourceSha":${jsonString(sourceSha)},"sourceShaStatus":${jsonString(if (sourceSha == null) "NOT_SUPPLIED" else "SUPPLIED")},"apkSha256":${jsonString(apkSha)},"apkSha256Status":${jsonString(if (apkSha == null) "UNAVAILABLE" else "CALCULATED")},$deviceJson},"physicalDeviceAcceptance":"NOT_RUN","engineDiagnostics":$native}"""
    }

    fun export(file: File): File {
        file.parentFile?.mkdirs()
        file.writeText(evidenceJson())
        return file
    }

    @Synchronized override fun close() {
        if (state == State.RUNNING) stop() else unregisterDeviceCallback()
        runCatching { engine.setDiagnosticMode(false) }
        engine.close()
    }


    private fun registerDeviceCallback() {
        val ctx = context ?: return
        if (Build.VERSION.SDK_INT < 23 || registeredAudioDeviceCallback != null) return
        val manager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) { appendDeviceEvent("ADDED", addedDevices) }
            override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) { appendDeviceEvent("REMOVED", removedDevices) }
        }
        try {
            manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
            registeredAudioDeviceCallback = callback
        } catch (t: Exception) {
            routeEvents.add("{\"event\":\"REGISTER_FAILED\",\"error\":${jsonString(t.message ?: t.javaClass.simpleName)},\"at\":${jsonString(clock())}}")
        }
    }

    private fun unregisterDeviceCallback() {
        val ctx = context ?: return
        val callback = registeredAudioDeviceCallback ?: return
        try { (ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.unregisterAudioDeviceCallback(callback) } catch (_: Exception) { }
        registeredAudioDeviceCallback = null
    }

    private fun appendDeviceEvent(event: String, devices: Array<AudioDeviceInfo>) {
        val items = devices.joinToString(prefix = "[", postfix = "]") { d ->
            "{\"id\":${d.id},\"type\":${d.type},\"productName\":${jsonString(d.productName?.toString())},\"isSource\":${d.isSource},\"isSink\":${d.isSink}}"
        }
        routeEvents.add("{\"event\":${jsonString(event)},\"at\":${jsonString(clock())},\"devices\":$items}")
    }

    @Suppress("DEPRECATION")
    private fun audioDeviceInventoryJson(ctx: Context): String? {
        return try {
            val manager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
            val devices = manager.getDevices(AudioManager.GET_DEVICES_ALL)
            devices.joinToString(prefix = "[", postfix = "]") { device ->
                """{"id":${device.id},"type":${device.type},"productName":${jsonString(device.productName?.toString())},"isSource":${device.isSource},"isSink":${device.isSink}}"""
            }
        } catch (_: Exception) { null }
    }

    private fun sha256(file: File): String? {
        return try {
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
    }

    private fun jsonString(value: String?): String = value?.let {
        "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""
    } ?: "null"
}
