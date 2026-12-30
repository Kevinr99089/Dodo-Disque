package io.github.kevinr99089.dododisque

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.VolumeInfo

private const val PROTOCOL_BULK_ONLY = 0x50

private val UsbDevice.interfaces: List<UsbInterface>
    get() = (0 until interfaceCount).map(::getInterface)

val UsbDevice.isStorage: Boolean
    get() = interfaces.any { it.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE }

val UsbDevice.displayName: String
    get() = listOfNotNull(manufacturerName, productName)
        .map(String::trim)
        .filter(String::isNotEmpty)
        .distinct()
        .joinToString(" ")
        .ifEmpty { "USB %04X:%04X".format(vendorId, productId) }

fun UsbManager.storageDevices(): List<UsbDevice> =
    deviceList.values.filter { it.isStorage }.sortedBy { it.deviceId }

fun Context.isUsbStorageMounted(): Boolean {
    val storage = getSystemService(StorageManager::class.java)
    return try {
        storage.getVolumes().any { volume ->
            val disk = volume.getDisk()
            disk != null && !disk.isSd() && volume.getState() in BUSY_VOLUME_STATES
        }
    } catch (_: LinkageError) {
        storage.hasMountedRemovable()
    } catch (_: RuntimeException) {
        storage.hasMountedRemovable()
    }
}

private fun StorageManager.hasMountedRemovable() =
    storageVolumes.any { it.isRemovable && !it.isPrimary && it.state in BUSY_STATES }

private val BUSY_VOLUME_STATES = setOf(
    VolumeInfo.STATE_CHECKING,
    VolumeInfo.STATE_MOUNTED,
    VolumeInfo.STATE_MOUNTED_READ_ONLY,
    VolumeInfo.STATE_FORMATTING,
    VolumeInfo.STATE_EJECTING,
)

private val BUSY_STATES = setOf(
    Environment.MEDIA_MOUNTED,
    Environment.MEDIA_MOUNTED_READ_ONLY,
    Environment.MEDIA_CHECKING,
    Environment.MEDIA_EJECTING,
)

class UsbDiskPipe private constructor(
    private val manager: UsbManager,
    private val device: UsbDevice,
    private val connection: UsbDeviceConnection,
    private val target: UsbInterface,
    private val input: UsbEndpoint,
    private val output: UsbEndpoint,
) : UsbPipe, AutoCloseable {

    override fun send(data: ByteArray, timeoutMs: Int) =
        connection.bulkTransfer(output, data, data.size, timeoutMs)

    override fun receive(buffer: ByteArray, timeoutMs: Int) =
        connection.bulkTransfer(input, buffer, buffer.size, timeoutMs)

    override fun maxLun(): Int {
        val reply = ByteArray(1)
        val received = connection.controlTransfer(0xA1, 0xFE, 0, target.id, reply, 1, CONTROL_TIMEOUT_MS)
        return if (received == 1) reply[0].toInt() else 0
    }

    override fun clearHaltIn() = clearHalt(input)

    override fun clearHaltOut() = clearHalt(output)

    override fun massStorageReset() {
        connection.controlTransfer(0x21, 0xFF, 0, target.id, null, 0, CONTROL_TIMEOUT_MS)
    }

    override fun isConnected(): Boolean {
        repeat(10) {
            if (manager.deviceList.values.none { it.deviceId == device.deviceId }) return false
            Thread.sleep(150)
        }
        return true
    }

    /** releaseInterface() would reattach the kernel driver, which spins the disk up again. */
    override fun close() = connection.close()

    private fun clearHalt(endpoint: UsbEndpoint) {
        connection.controlTransfer(0x02, 0x01, 0, endpoint.address, null, 0, CONTROL_TIMEOUT_MS)
    }

    companion object {
        private const val CONTROL_TIMEOUT_MS = 2_000

        fun open(manager: UsbManager, device: UsbDevice): UsbDiskPipe {
            val target = device.interfaces.firstOrNull {
                it.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE && it.interfaceProtocol == PROTOCOL_BULK_ONLY
            } ?: throw TransportException("unsupported USB storage protocol")
            val bulk = (0 until target.endpointCount).map(target::getEndpoint)
                .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
            val input = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
            val output = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
            if (input == null || output == null) throw TransportException("missing USB endpoints")

            val connection = manager.openDevice(device) ?: throw TransportException("cannot open USB device")
            if (!connection.claimInterface(target, true)) {
                connection.close()
                throw TransportException("another app is using the disk")
            }
            val hasAlternates = device.interfaces.count { it.id == target.id } > 1
            if (hasAlternates && !connection.setInterface(target)) {
                connection.releaseInterface(target)
                connection.close()
                throw TransportException("cannot switch USB mode")
            }
            return UsbDiskPipe(manager, device, connection, target, input, output)
        }
    }
}
