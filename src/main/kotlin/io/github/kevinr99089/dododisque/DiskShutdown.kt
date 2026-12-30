package io.github.kevinr99089.dododisque

import java.io.IOException

enum class Step { FLUSHING, STOPPING }

enum class Outcome { STOPPED, FLUSHED_ONLY, NO_MEDIA }

class FlushException(sense: Sense) : IOException("flush refused ($sense)")

class DiskShutdown(private val pipe: UsbPipe, private val onStep: (Step) -> Unit) {
    private val scsi = BulkOnlyTransport(pipe)

    fun run(): Outcome {
        val luns = (0..pipe.maxLun().coerceIn(0, 15)).filter(::hasMedia)
        if (luns.isEmpty()) return Outcome.NO_MEDIA

        onStep(Step.FLUSHING)
        luns.forEach(::flush)

        onStep(Step.STOPPING)
        return try {
            if (luns.map(::stop).all { it }) Outcome.STOPPED else Outcome.FLUSHED_ONLY
        } catch (e: TransportException) {
            if (pipe.isConnected()) throw e
            Outcome.STOPPED
        }
    }

    private fun hasMedia(lun: Int): Boolean {
        repeat(4) {
            if (scsi.execute(lun, TEST_UNIT_READY)) return true
            val sense = scsi.requestSense(lun)
            if (sense.key == NOT_READY && sense.asc == MEDIUM_NOT_PRESENT) return false
            if (sense.key == ILLEGAL_REQUEST && sense.asc == LUN_NOT_SUPPORTED) return false
        }
        return true
    }

    private fun flush(lun: Int) {
        var sense = Sense(0, 0, 0)
        repeat(2) {
            if (scsi.execute(lun, SYNCHRONIZE_CACHE, timeoutMs = SLOW_COMMAND_MS)) return
            sense = scsi.requestSense(lun)
            if (sense.key == ILLEGAL_REQUEST) return
            if (sense.key == NOT_READY && sense.asc == LUN_NOT_READY && sense.ascq == NEEDS_START) return
        }
        throw FlushException(sense)
    }

    private fun stop(lun: Int): Boolean {
        if (scsi.execute(lun, STOP_UNIT, timeoutMs = SLOW_COMMAND_MS)) return true
        scsi.requestSense(lun)
        if (scsi.execute(lun, ATA_STANDBY_IMMEDIATE, timeoutMs = SLOW_COMMAND_MS)) return true
        scsi.requestSense(lun)
        return false
    }

    private companion object {
        const val SLOW_COMMAND_MS = 30_000
        const val NOT_READY = 0x02
        const val ILLEGAL_REQUEST = 0x05
        const val LUN_NOT_READY = 0x04
        const val NEEDS_START = 0x02
        const val LUN_NOT_SUPPORTED = 0x25
        const val MEDIUM_NOT_PRESENT = 0x3A
        val TEST_UNIT_READY = ByteArray(6)
        val SYNCHRONIZE_CACHE = ByteArray(10).also { it[0] = 0x35 }
        val STOP_UNIT = ByteArray(6).also { it[0] = 0x1B }
        val ATA_STANDBY_IMMEDIATE = ByteArray(16).also {
            it[0] = 0x85.toByte()
            it[1] = 0x06
            it[14] = 0xE0.toByte()
        }
    }
}
