package io.github.kevinr99089.dododisque

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

interface UsbPipe {
    fun send(data: ByteArray, timeoutMs: Int): Int
    fun receive(buffer: ByteArray, timeoutMs: Int): Int
    fun maxLun(): Int
    fun clearHaltIn()
    fun clearHaltOut()
    fun massStorageReset()
    fun isConnected(): Boolean
}

class TransportException(message: String) : IOException(message)

data class Sense(val key: Int, val asc: Int, val ascq: Int) {
    override fun toString() = "%02X/%02X/%02X".format(key, asc, ascq)
}

class BulkOnlyTransport(private val pipe: UsbPipe) {
    private var tag = 0

    fun execute(lun: Int, cdb: ByteArray, data: ByteArray = NO_DATA, timeoutMs: Int = 5_000): Boolean {
        tag++
        val command = ByteBuffer.allocate(COMMAND_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(COMMAND_SIGNATURE)
            .putInt(tag)
            .putInt(data.size)
            .put(if (data.isEmpty()) 0 else DIRECTION_IN)
            .put(lun.toByte())
            .put(cdb.size.toByte())
            .put(cdb)
            .array()
        if (pipe.send(command, WRAPPER_TIMEOUT_MS) != COMMAND_SIZE) {
            recover()
            throw TransportException("command 0x%02X not accepted".format(cdb[0]))
        }
        if (data.isNotEmpty() && pipe.receive(data, timeoutMs) < 0) pipe.clearHaltIn()

        val status = ByteArray(STATUS_SIZE)
        var received = pipe.receive(status, timeoutMs)
        if (received <= 0) {
            if (received < 0) pipe.clearHaltIn()
            received = pipe.receive(status, timeoutMs)
        }
        val reply = ByteBuffer.wrap(status).order(ByteOrder.LITTLE_ENDIAN)
        val valid = received == STATUS_SIZE && reply.getInt(0) == STATUS_SIGNATURE && reply.getInt(4) == tag
        if (!valid || status[12] !in 0..1) {
            recover()
            throw TransportException("no valid reply to 0x%02X".format(cdb[0]))
        }
        return status[12].toInt() == 0
    }

    fun requestSense(lun: Int): Sense {
        val data = ByteArray(18)
        if (!execute(lun, byteArrayOf(0x03, 0, 0, 0, data.size.toByte(), 0), data)) return Sense(0, 0, 0)
        val descriptor = data[0].toInt() and 0x7F >= 0x72
        return if (descriptor) {
            Sense(data[1].toInt() and 0x0F, data[2].toInt() and 0xFF, data[3].toInt() and 0xFF)
        } else {
            Sense(data[2].toInt() and 0x0F, data[12].toInt() and 0xFF, data[13].toInt() and 0xFF)
        }
    }

    private fun recover() {
        pipe.massStorageReset()
        pipe.clearHaltIn()
        pipe.clearHaltOut()
    }

    private companion object {
        val NO_DATA = ByteArray(0)
        const val COMMAND_SIZE = 31
        const val STATUS_SIZE = 13
        const val COMMAND_SIGNATURE = 0x43425355
        const val STATUS_SIGNATURE = 0x53425355
        const val DIRECTION_IN = 0x80.toByte()
        const val WRAPPER_TIMEOUT_MS = 5_000
    }
}
