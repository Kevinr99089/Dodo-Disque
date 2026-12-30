package io.github.kevinr99089.dododisque

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

private fun Context.announceDisks() {
    val notifier = DiskNotifier(this)
    getSystemService(UsbManager::class.java).storageDevices().forEach(notifier::show)
}

class UsbReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            UsbManager.ACTION_USB_DEVICE_ATTACHED -> context.announceDisks()
            UsbManager.ACTION_USB_DEVICE_DETACHED -> DiskNotifier(context).hideMissing()
        }
    }
}

abstract class WakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (canNotify()) {
            announceDisks()
            onReady()
            finish()
        } else if (savedInstanceState == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        if (canNotify()) {
            announceDisks()
            onReady()
        } else {
            Toast.makeText(this, R.string.notifications_needed, Toast.LENGTH_LONG).show()
            onRefused()
        }
        finish()
    }

    protected open fun onReady() = Unit

    protected open fun onRefused() = Unit

    private fun canNotify() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

class PlugActivity : WakeActivity()

class SetupActivity : WakeActivity() {
    override fun onReady() {
        if (getSystemService(UsbManager::class.java).storageDevices().isNotEmpty()) return
        Toast.makeText(this, R.string.ready, Toast.LENGTH_LONG).show()
    }

    override fun onRefused() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
        )
    }
}

class AccessActivity : Activity() {
    private val usb by lazy { getSystemService(UsbManager::class.java) }
    private var device: UsbDevice? = null
    private val answer = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = ejectAndFinish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
        device = usb.storageDevices().firstOrNull { it.deviceId == id }
        val filter = IntentFilter(ACTION_ANSWER)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(answer, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(answer, filter)
        }
        val target = device
        if (target == null || usb.hasPermission(target)) {
            ejectAndFinish()
        } else if (savedInstanceState == null) {
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val reply = Intent(ACTION_ANSWER).setPackage(packageName)
            usb.requestPermission(
                target, PendingIntent.getBroadcast(this, 0, reply, mutable or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
    }

    override fun onDestroy() {
        unregisterReceiver(answer)
        super.onDestroy()
    }

    private fun ejectAndFinish() {
        device?.takeIf(usb::hasPermission)?.let { startForegroundService(StopService.intent(this, it)) }
        finish()
    }

    companion object {
        private const val ACTION_ANSWER = "io.github.kevinr99089.dododisque.USB_PERMISSION"
        private const val EXTRA_DEVICE_ID = "device_id"

        fun intent(context: Context, device: UsbDevice): Intent =
            Intent(context, AccessActivity::class.java)
                .putExtra(EXTRA_DEVICE_ID, device.deviceId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
