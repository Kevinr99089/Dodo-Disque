package io.github.kevinr99089.dododisque

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.SystemClock
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

sealed interface Progress {
    data object Waiting : Progress
    data class Working(val step: Step) : Progress
    data class Finished(val outcome: Outcome) : Progress
    data class Failed(val reason: String, val flushFailed: Boolean) : Progress

    val isActive get() = this is Waiting || this is Working
}

object ShutdownSession {
    private const val POLL_MS = 300L
    private const val WAIT_LIMIT_MS = 5 * 60_000L
    private const val SAVE_MOUNTED_SECONDS = 60L
    private const val SAVE_UNMOUNTED_SECONDS = 5L

    private val workers = Executors.newCachedThreadPool()
    private val progress = ConcurrentHashMap<Int, Progress>()
    private val held = ConcurrentHashMap<Int, UsbDiskPipe>()
    private val cancelled = ConcurrentHashMap.newKeySet<Int>()
    private val forced = ConcurrentHashMap.newKeySet<Int>()

    fun of(device: UsbDevice): Progress? = progress[device.deviceId]

    fun owns(device: UsbDevice) = of(device)?.isActive == true || held.containsKey(device.deviceId)

    fun forgetMissing(present: Collection<UsbDevice>) {
        val ids = present.map { it.deviceId }.toSet()
        held.keys.filter { it !in ids }.forEach { held.remove(it)?.close() }
        progress.entries.removeIf { it.key !in ids && !it.value.isActive }
    }

    fun cancel(deviceId: Int) {
        if (progress[deviceId] is Progress.Waiting) cancelled += deviceId
    }

    fun start(
        manager: UsbManager,
        device: UsbDevice,
        force: Boolean,
        isMounted: () -> Boolean,
        savePendingFiles: (timeoutSeconds: Long) -> Boolean,
        onChange: () -> Unit,
        onResult: (Progress) -> Unit,
    ) {
        val id = device.deviceId
        synchronized(this) {
            if (owns(device)) {
                if (force && of(device) is Progress.Waiting) forced += id
                return
            }
            if (force) forced += id else forced -= id
            cancelled -= id
            progress[id] = Progress.Waiting
        }
        workers.execute {
            fun publish(value: Progress?) {
                if (value == null) progress.remove(id) else progress[id] = value
                onChange()
            }
            val result = try {
                if (waitForUnmount(manager, id, isMounted)) {
                    publish(Progress.Working(Step.FLUSHING))
                    val mounted = isMounted()
                    val saved = savePendingFiles(if (mounted) SAVE_MOUNTED_SECONDS else SAVE_UNMOUNTED_SECONDS)
                    if (mounted && !saved) throw IOException("Android is still writing files")
                    Progress.Finished(shutDown(manager, device) { publish(Progress.Working(it)) })
                } else {
                    null
                }
            } catch (e: Exception) {
                Progress.Failed(e.message ?: e.javaClass.simpleName, e is FlushException)
            }
            publish(result)
            if (result != null) onResult(result)
        }
    }

    private fun shutDown(manager: UsbManager, device: UsbDevice, onStep: (Step) -> Unit): Outcome {
        val pipe = UsbDiskPipe.open(manager, device)
        var keep = false
        try {
            val outcome = DiskShutdown(pipe, onStep).run()
            keep = outcome != Outcome.NO_MEDIA
            if (keep) held[device.deviceId] = pipe
            return outcome
        } finally {
            if (!keep) pipe.close()
        }
    }

    private fun waitForUnmount(manager: UsbManager, id: Int, isMounted: () -> Boolean): Boolean {
        if (id in forced || !isMounted()) return true
        val deadline = SystemClock.elapsedRealtime() + WAIT_LIMIT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            if (id in cancelled || manager.deviceList.values.none { it.deviceId == id }) return false
            if (id in forced) return true
            val mounted = isMounted()
            Thread.sleep(POLL_MS)
            if (!mounted) return true
        }
        return false
    }
}
