package io.github.kevinr99089.dododisque

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast

class StopService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val usb by lazy { getSystemService(UsbManager::class.java) }
    private val notifier by lazy { DiskNotifier(this) }
    private var foregroundId = NONE
    private var lastStartId = NONE
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = sync()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(unplugged, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(unplugged, filter)
        }
    }

    override fun onDestroy() {
        unregisterReceiver(unplugged)
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        @Suppress("DEPRECATION")
        val device: UsbDevice? = intent?.getParcelableExtra(EXTRA_DEVICE)
        if (device == null) {
            sync()
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_CANCEL) {
            ShutdownSession.cancel(device.deviceId)
            sync()
            return START_NOT_STICKY
        }
        ShutdownSession.start(
            manager = usb,
            device = device,
            force = intent.action == ACTION_FORCE,
            isMounted = { isUsbStorageMounted() },
            savePendingFiles = PendingFiles::save,
            onChange = { handler.post { sync() } },
            onResult = { handler.post { showResult(it) } },
        )
        goForeground(device)
        sync()
        return START_NOT_STICKY
    }

    private fun showResult(result: Progress) {
        val message = when {
            result !is Progress.Finished -> R.string.eject_failed
            result.outcome == Outcome.NO_MEDIA -> R.string.no_media_title
            else -> R.string.unplug_now
        }
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
    }

    private fun sync() {
        val present = usb.storageDevices()
        ShutdownSession.forgetMissing(present)
        val owned = present.filter(ShutdownSession::owns)
        if (owned.isEmpty()) {
            val stillPlugged = present.any { it.deviceId == foregroundId }
            stopForeground(if (stillPlugged) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE)
            foregroundId = NONE
        } else if (owned.none { it.deviceId == foregroundId }) {
            goForeground(owned.first())
        }
        present.forEach(notifier::show)
        notifier.hideMissing()
        if (owned.isEmpty()) stopSelf(lastStartId)
    }

    private fun goForeground(device: UsbDevice) {
        foregroundId = device.deviceId
        val notification = notifier.build(device)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(foregroundId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(foregroundId, notification)
        }
    }

    companion object {
        private const val NONE = -1
        private const val ACTION_CANCEL = "io.github.kevinr99089.dododisque.CANCEL"
        private const val ACTION_FORCE = "io.github.kevinr99089.dododisque.FORCE"
        private const val EXTRA_DEVICE = "device"

        fun intent(context: Context, device: UsbDevice): Intent =
            Intent(context, StopService::class.java).putExtra(EXTRA_DEVICE, device)

        fun forceIntent(context: Context, device: UsbDevice): Intent =
            intent(context, device).setAction(ACTION_FORCE)

        fun cancelIntent(context: Context, device: UsbDevice): Intent =
            intent(context, device).setAction(ACTION_CANCEL)
    }
}
