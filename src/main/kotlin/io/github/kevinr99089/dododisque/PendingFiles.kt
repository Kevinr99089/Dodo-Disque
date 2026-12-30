package io.github.kevinr99089.dododisque

import java.io.IOException
import java.util.concurrent.TimeUnit

object PendingFiles {
    internal var command = "/system/bin/sync"

    fun save(timeoutSeconds: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        repeat(2) {
            if (!syncOnce(deadline - System.nanoTime())) return false
        }
        return true
    }

    private fun syncOnce(remainingNanos: Long): Boolean {
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (_: IOException) {
            return false
        }
        if (process.waitFor(remainingNanos, TimeUnit.NANOSECONDS)) return process.exitValue() == 0
        process.destroyForcibly()
        return false
    }
}
