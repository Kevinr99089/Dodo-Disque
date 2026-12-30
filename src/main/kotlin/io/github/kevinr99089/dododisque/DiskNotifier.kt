package io.github.kevinr99089.dododisque

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.provider.Settings

class DiskNotifier(private val context: Context) {
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val usb = context.getSystemService(UsbManager::class.java)

    fun show(device: UsbDevice) = notifications.notify(device.deviceId, build(device))

    fun hideMissing() {
        val ids = usb.storageDevices().map { it.deviceId }.toSet()
        notifications.activeNotifications.filter { it.id !in ids }.forEach { notifications.cancel(it.id) }
    }

    fun build(device: UsbDevice): Notification {
        createChannel()
        val progress = ShutdownSession.of(device)
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.notification))
            .setOnlyAlertOnce(true)
            .setOngoing(ShutdownSession.owns(device))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        when (progress) {
            null -> builder
                .text(context.getString(R.string.plugged_title, device.displayName), R.string.plugged_text)
                .button(R.string.eject, stop(device))
            Progress.Waiting -> builder
                .text(
                    context.getString(R.string.waiting_title),
                    context.getString(R.string.waiting_text) + "\n\n" +
                        context.getString(R.string.waiting_hint, context.getString(R.string.force)),
                )
                .storageButton(device)
                .button(R.string.force, force(device))
                .button(R.string.cancel, cancel(device))
            is Progress.Working -> builder
                .text(
                    context.getString(if (progress.step == Step.FLUSHING) R.string.flushing_title else R.string.stopping_title),
                    R.string.working_text,
                )
                .setProgress(0, 0, true)
            is Progress.Finished -> when (progress.outcome) {
                Outcome.STOPPED -> builder.text(context.getString(R.string.stopped_title), R.string.stopped_text)
                Outcome.FLUSHED_ONLY -> builder.text(context.getString(R.string.flushed_title), R.string.flushed_text)
                Outcome.NO_MEDIA -> builder.text(context.getString(R.string.no_media_title), R.string.no_media_text)
            }
            is Progress.Failed -> builder
                .text(
                    context.getString(R.string.failed_title),
                    if (progress.flushFailed) R.string.flush_failed_text else R.string.failed_text,
                    progress.reason,
                )
                .button(R.string.retry, stop(device))
        }
        return builder.build()
    }

    private fun Notification.Builder.text(title: String, body: Int, vararg values: Any) =
        text(title, context.getString(body, *values))

    private fun Notification.Builder.text(title: String, content: String) =
        setContentTitle(title).setContentText(content).setStyle(Notification.BigTextStyle().bigText(content))

    private fun Notification.Builder.button(label: Int, intent: PendingIntent) = button(context.getString(label), intent)

    private fun Notification.Builder.button(label: String, intent: PendingIntent) =
        addAction(Notification.Action.Builder(null, label, intent).build())

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL, context.getString(R.string.channel_name), NotificationManager.IMPORTANCE_DEFAULT,
        )
        channel.setSound(null, null)
        channel.setShowBadge(false)
        notifications.createNotificationChannel(channel)
    }

    private fun stop(device: UsbDevice): PendingIntent = if (usb.hasPermission(device)) {
        PendingIntent.getForegroundService(context, device.deviceId, StopService.intent(context, device), FLAGS)
    } else {
        PendingIntent.getActivity(context, device.deviceId, AccessActivity.intent(context, device), FLAGS)
    }

    private fun force(device: UsbDevice) =
        PendingIntent.getForegroundService(context, device.deviceId, StopService.forceIntent(context, device), FLAGS)

    private fun cancel(device: UsbDevice) =
        PendingIntent.getService(context, device.deviceId, StopService.cancelIntent(context, device), FLAGS)

    private fun Notification.Builder.storageButton(device: UsbDevice): Notification.Builder {
        val packages = context.packageManager
        val samsung = packages.getLaunchIntentForPackage(SAMSUNG_FILES)
        val label = if (samsung != null) {
            context.getString(R.string.open_app, packages.getApplicationLabel(packages.getApplicationInfo(SAMSUNG_FILES, 0)))
        } else {
            context.getString(R.string.open_storage)
        }
        val target = samsung ?: Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return button(label, PendingIntent.getActivity(context, device.deviceId, target, FLAGS))
    }

    private companion object {
        const val CHANNEL = "disk"
        const val SAMSUNG_FILES = "com.sec.android.app.myfiles"
        const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}
