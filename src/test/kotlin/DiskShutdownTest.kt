import io.github.kevinr99089.dododisque.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FakeDisk(
    private val luns: Int = 1,
    private val answer: FakeDisk.(lun: Int, op: Int) -> Triple<Int, Int, Int>? = { _, _ -> null },
) : UsbPipe {
    val log = mutableListOf<String>()
    var connected = true
    var stall = false
    var dropStatusOnce = false
    var silentOn = -1
    private var sense = Triple(0, 0, 0)
    private val inbox = ArrayDeque<ByteArray>()

    override fun send(data: ByteArray, timeoutMs: Int): Int {
        if (!connected) return -1
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(31, data.size); assertEquals(0x43425355, b.getInt(0))
        val lun = data[13].toInt(); val op = data[15].toInt() and 0xFF
        assertEquals(mapOf(0x00 to 6, 0x03 to 6, 0x35 to 10, 0x1B to 6, 0x85 to 16)[op], data[14].toInt())
        log += "%d:%02X".format(lun, op)
        if (op == silentOn) return 31
        var status = 0
        if (op == 0x03) {
            inbox += ByteArray(18).also { it[0] = 0x70; it[2] = sense.first.toByte(); it[12] = sense.second.toByte(); it[13] = sense.third.toByte() }
        } else answer(lun, op)?.let { sense = it; status = 1 }
        if (connected) inbox += ByteBuffer.allocate(13).order(ByteOrder.LITTLE_ENDIAN).putInt(0x53425355).putInt(b.getInt(4)).putInt(0).put(status.toByte()).array()
        return 31
    }
    override fun receive(buffer: ByteArray, timeoutMs: Int): Int {
        if (stall) return -1
        if (dropStatusOnce && buffer.size == 13) { dropStatusOnce = false; stall = true; return -1 }
        val m = inbox.removeFirstOrNull() ?: return -1
        m.copyInto(buffer); return m.size
    }
    override fun maxLun() = luns - 1
    override fun clearHaltIn() { stall = false }
    override fun clearHaltOut() {}
    override fun massStorageReset() { log += "RESET"; inbox.clear() }
    override fun isConnected() = connected
}

class DiskShutdownTest {
    private fun run(d: FakeDisk) = DiskShutdown(d) { d.log += it.name }.run()

    @Test fun healthyDisk() {
        val d = FakeDisk()
        assertEquals(Outcome.STOPPED, run(d))
        assertEquals(listOf("0:00", "FLUSHING", "0:35", "STOPPING", "0:1B"), d.log)
    }
    @Test fun unitAttentionThenOk() {
        var n = 0
        val d = FakeDisk { _, op -> if (op == 0 && n++ < 2) Triple(6, 0x29, 0) else null }
        assertEquals(Outcome.STOPPED, run(d))
    }
    @Test fun stopRefusedUsesAta() {
        val d = FakeDisk { _, op -> if (op == 0x1B) Triple(5, 0x20, 0) else null }
        assertEquals(Outcome.STOPPED, run(d)); assertEquals("0:85", d.log.last())
    }
    @Test fun usbStick() {
        val d = FakeDisk { _, op -> if (op in listOf(0x35, 0x1B, 0x85)) Triple(5, 0x20, 0) else null }
        assertEquals(Outcome.FLUSHED_ONLY, run(d))
    }
    @Test fun flushErrorNeverStops() {
        val d = FakeDisk { _, op -> if (op == 0x35) Triple(3, 0x0C, 0) else null }
        assertThrows(FlushException::class.java) { run(d) }
        assertFalse(d.log.any { it.endsWith("1B") || it.endsWith("85") })
    }
    @Test fun emptyReader() = assertEquals(Outcome.NO_MEDIA, run(FakeDisk(2) { _, op -> if (op == 0) Triple(2, 0x3A, 0) else null }))
    @Test fun twoBayDockFlushesAllBeforeStopping() {
        val d = FakeDisk(2)
        assertEquals(Outcome.STOPPED, run(d))
        assertEquals(listOf("0:35", "1:35", "STOPPING", "0:1B", "1:1B"), d.log.drop(3))
    }
    @Test fun diskCutsUsbOnStop() {
        val d = FakeDisk { _, op -> if (op == 0x1B) connected = false; null }
        assertEquals(Outcome.STOPPED, run(d))
    }
    @Test fun silentOnStopIsAnError() {
        val d = FakeDisk().apply { silentOn = 0x1B }
        assertThrows(TransportException::class.java) { run(d) }; assertTrue("RESET" in d.log)
    }
    @Test fun unpluggedDuringFlushIsAnError() {
        val d = FakeDisk { _, op -> if (op == 0x35) connected = false; null }
        assertThrows(TransportException::class.java) { run(d) }
    }
    @Test fun stalledStatusIsRecovered() = assertEquals(Outcome.STOPPED, run(FakeDisk().apply { dropStatusOnce = true }))
}
