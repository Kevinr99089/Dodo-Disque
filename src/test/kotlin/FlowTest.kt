import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.usb.*
import android.os.Looper
import io.github.kevinr99089.dododisque.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "fr")
class FlowTest {
    private val app = RuntimeEnvironment.getApplication()
    private val usb = mock(UsbManager::class.java)
    private val plugged = LinkedHashMap<String, UsbDevice>()
    private val volume = mock(android.os.storage.StorageVolume::class.java)
    private val notes get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private var controller = Robolectric.buildService(StopService::class.java).also { it.create() }
    private val service get() = controller.get()
    private var starts = 0

    private fun systemVolumes(vararg volumes: android.os.storage.VolumeInfo) {
        val storage = mock(android.os.storage.StorageManager::class.java)
        `when`(storage.getVolumes()).thenReturn(volumes.toList()); `when`(storage.storageVolumes).thenReturn(listOf(volume))
        shadowOf(app).setSystemService(Context.STORAGE_SERVICE, storage)
        shadowOf(service.application).setSystemService(Context.STORAGE_SERVICE, storage)
    }
    private fun systemVolume(diskFlag: Int, mountState: Int) = android.os.storage.VolumeInfo(
        "public:8,1", android.os.storage.VolumeInfo.TYPE_PUBLIC, android.os.storage.DiskInfo("disk:8,0", diskFlag), null,
    ).apply { state = mountState }
    private val sd = android.os.storage.DiskInfo.FLAG_SD
    private val usbFlag = android.os.storage.DiskInfo.FLAG_USB

    @Before fun setUp() {
        PendingFiles.command = "/bin/sync"
        `when`(usb.deviceList).thenAnswer { HashMap(plugged) }
        shadowOf(app).setSystemService(Context.USB_SERVICE, usb)
        `when`(volume.isRemovable).thenReturn(true); `when`(volume.state).thenReturn("mounted")
        shadowOf(app.getSystemService(android.os.storage.StorageManager::class.java)).addStorageVolume(volume)
    }

    private fun device(id: Int, vararg protocols: Int): UsbDevice {
        fun ep(dir: Int, address: Int) = mock(UsbEndpoint::class.java).also {
            `when`(it.type).thenReturn(UsbConstants.USB_ENDPOINT_XFER_BULK); `when`(it.direction).thenReturn(dir); `when`(it.address).thenReturn(address)
        }
        val list = protocols.map { p ->
            val a = ep(UsbConstants.USB_DIR_IN, 0x81); val b = ep(UsbConstants.USB_DIR_OUT, 2)
            mock(UsbInterface::class.java).also {
                `when`(it.interfaceClass).thenReturn(8); `when`(it.interfaceProtocol).thenReturn(p); `when`(it.endpointCount).thenReturn(2)
                `when`(it.getEndpoint(0)).thenReturn(a); `when`(it.getEndpoint(1)).thenReturn(b)
            }
        }
        return mock(UsbDevice::class.java).also { d ->
            `when`(d.deviceId).thenReturn(id); `when`(d.interfaceCount).thenReturn(list.size)
            `when`(d.getInterface(anyInt())).thenAnswer { list[it.getArgument(0)] }
            `when`(d.manufacturerName).thenReturn("Seagate"); `when`(d.productName).thenReturn("Expansion $id")
        }
    }

    private fun note(id: Int) = notes.getNotification(id)
    private fun title(id: Int) = note(id)?.extras?.getString("android.title")
    private fun buttons(id: Int) = note(id).actions.orEmpty().map { it.title.toString() }
    private fun broadcast(action: String) { UsbReceiver().onReceive(app, Intent(action)); app.sendBroadcast(Intent(action)); idle(0) }
    private fun idle(ms: Long = 700) { Thread.sleep(ms); shadowOf(Looper.getMainLooper()).idle() }
    private fun press(id: Int, button: Int) {
        note(id).actions[button].actionIntent.send(); shadowOf(Looper.getMainLooper()).idle()
        shadowOf(app).nextStartedService?.let {
            if (shadowOf(service).isStoppedBySelf) { controller.destroy(); controller = Robolectric.buildService(StopService::class.java).also { c -> c.create() } }
            service.onStartCommand(it, 0, ++starts)
        }; idle()
    }
    private fun connect(d: UsbDevice, fake: FakeDisk): UsbDeviceConnection {
        val c = mock(UsbDeviceConnection::class.java)
        `when`(usb.hasPermission(d)).thenReturn(true); `when`(usb.openDevice(d)).thenReturn(c)
        `when`(c.claimInterface(any(), eq(true))).thenReturn(true); `when`(c.setInterface(any())).thenReturn(true)
        `when`(c.bulkTransfer(any(), any(), anyInt(), anyInt())).thenAnswer {
            val e = it.getArgument<UsbEndpoint>(0); val b = it.getArgument<ByteArray>(1)
            if (e.direction == UsbConstants.USB_DIR_OUT) fake.send(b, 0) else fake.receive(b, 0)
        }
        return c
    }

    @Test fun ejectKeepsControlUntilUnplugged() {
        val d = device(7, 0x50, 0x62); plugged["a"] = d
        val fake = FakeDisk(); val c = connect(d, fake)
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        assertEquals("Seagate Expansion 7 branché", title(7)); assertEquals(listOf("Éjecter le disque"), buttons(7)); assertNull(note(7).contentIntent)
        press(7, 0)
        assertEquals("En attente du démontage", title(7)); assertEquals(listOf("Ouvrir le stockage", "Forcer", "Annuler"), buttons(7)); assertTrue(fake.log.isEmpty())
        press(7, 2); idle()
        assertEquals("Seagate Expansion 7 branché", title(7)); assertTrue(fake.log.isEmpty())
        press(7, 0); `when`(volume.state).thenReturn("unmounted"); idle(1500)
        assertEquals("Il dort", title(7)); assertTrue(buttons(7).isEmpty())
        assertEquals(listOf("0:00", "0:35", "0:1B"), fake.log)
        verify(c, never()).close(); verify(c, never()).releaseInterface(any())
        assertFalse(shadowOf(service).isStoppedBySelf); assertFalse(shadowOf(service).isForegroundStopped)
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); assertEquals("Il dort", title(7))
        plugged.clear(); broadcast(UsbManager.ACTION_USB_DEVICE_DETACHED)
        assertNull(note(7)); verify(c).close(); verify(c, never()).releaseInterface(any())
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test fun twoDisksAreIndependent() {
        `when`(volume.state).thenReturn("unmounted")
        val a = device(11, 0x50); val b = device(12, 0x50); plugged["a"] = a; plugged["b"] = b
        val ca = connect(a, FakeDisk()); val cb = connect(b, FakeDisk())
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        press(11, 0); idle(); assertEquals("Il dort", title(11)); assertEquals("Seagate Expansion 12 branché", title(12))
        press(12, 0); idle(); assertEquals("Il dort", title(11)); assertEquals("Il dort", title(12))
        plugged.remove("b"); broadcast(UsbManager.ACTION_USB_DEVICE_DETACHED)
        assertNull(note(12)); assertEquals("Il dort", title(11)); verify(cb).close(); verify(ca, never()).close()
        assertFalse(shadowOf(service).isStoppedBySelf)
        plugged.clear(); broadcast(UsbManager.ACTION_USB_DEVICE_DETACHED); verify(ca).close(); assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test fun failureOffersRetry() {
        `when`(volume.state).thenReturn("unmounted")
        val d = device(21, 0x62); plugged["a"] = d; `when`(usb.hasPermission(d)).thenReturn(true)
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); press(21, 0)
        assertEquals("Raté", title(21)); assertEquals(listOf("Réessayer"), buttons(21)); assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test fun missingUsbAccessIsAskedFirst() {
        `when`(volume.state).thenReturn("unmounted")
        val d = device(31, 0x50); plugged["a"] = d
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        assertTrue(shadowOf(note(31).actions[0].actionIntent).isActivityIntent)
        val screen = Robolectric.buildActivity(AccessActivity::class.java, AccessActivity.intent(app, d)).create().get()
        verify(usb).requestPermission(eq(d), any()); assertFalse(screen.isFinishing); assertNull(shadowOf(app).nextStartedService)
        `when`(usb.hasPermission(d)).thenReturn(true)
        app.sendBroadcast(Intent("io.github.kevinr99089.dododisque.USB_PERMISSION").setPackage(app.packageName)); idle(0)
        assertTrue(screen.isFinishing); assertNotNull(shadowOf(app).nextStartedService)
    }

    @Test fun plugScreenAsksForNotificationsThenVanishes() {
        plugged["a"] = device(41, 0x50)
        val asking = Robolectric.buildActivity(PlugActivity::class.java).create().get()
        assertFalse(asking.isFinishing); assertNull(note(41))
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        asking.onRequestPermissionsResult(0, arrayOf(), intArrayOf()); assertTrue(asking.isFinishing); assertNotNull(note(41))
        assertTrue(Robolectric.buildActivity(PlugActivity::class.java).create().get().isFinishing)
    }

    @Test fun samsungFilesButtonUsesItsOwnName() {
        val info = android.content.pm.PackageInfo().apply {
            packageName = "com.sec.android.app.myfiles"
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "com.sec.android.app.myfiles"; nonLocalizedLabel = "Mes fichiers" }
        }
        val packages = shadowOf(app.packageManager); packages.installPackage(info)
        val main = android.content.ComponentName(info.packageName, "Main"); packages.addActivityIfNotPresent(main)
        packages.addIntentFilterForActivity(main, android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        val d = device(51, 0x50); plugged["a"] = d; connect(d, FakeDisk())
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); press(51, 0)
        assertEquals(listOf("Ouvrir Mes fichiers", "Forcer", "Annuler"), buttons(51)); press(51, 2)
    }

    @Test fun everyLanguageIsComplete() {
        val locales = java.io.File("app/res").list()!!.filter { it.startsWith("values-") }.map { it.removePrefix("values-") }
        val english = app.createConfigurationContext(android.content.res.Configuration().apply { setLocale(java.util.Locale.ENGLISH) })
        val fields = R.string::class.java.fields.filter { it.name != "app_name" }
        val d = device(61, 0x50); plugged["a"] = d
        locales.forEach { tag ->
            val locale = java.util.Locale.forLanguageTag(tag.replace("-r", "-").replace(Regex("^iw"), "he").replace(Regex("^in"), "id"))
            val local = app.createConfigurationContext(android.content.res.Configuration().apply { setLocale(locale) })
            val same = fields.filter { local.getString(it.getInt(null), "X") == english.getString(it.getInt(null), "X") }.map { it.name }
            assertTrue("$tag: $same", same.size <= 1)
            val n = DiskNotifier(local).build(d)
            assertTrue(tag, n.extras.getString("android.title")!!.contains("Seagate Expansion 61"))
            assertEquals(tag, local.getString(R.string.eject), n.actions[0].title)
        }
        println("LANGUAGES " + locales.size)
    }

    @Test fun mountedSdCardDoesNotBlock() {
        systemVolumes(systemVolume(sd, 2), systemVolume(usbFlag, 0))
        val d = device(71, 0x50); plugged["a"] = d; val fake = FakeDisk(); connect(d, fake)
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); press(71, 0); idle()
        assertEquals("Il dort", title(71)); assertTrue(fake.log.contains("0:1B"))
    }

    @Test fun mountedUsbDiskStillWaits() {
        systemVolumes(systemVolume(sd, 2), systemVolume(usbFlag, 2))
        val d = device(72, 0x50); plugged["a"] = d; val fake = FakeDisk(); connect(d, fake)
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); press(72, 0); idle()
        assertEquals("En attente du démontage", title(72)); assertTrue(fake.log.isEmpty())
        press(72, 2)
    }

    @Test fun forceSavesFilesThenStopsAndKeepsControl() {
        val d = device(73, 0x50); plugged["a"] = d; val fake = FakeDisk(); val c = connect(d, fake)
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); press(73, 0)
        assertTrue(note(73).extras.getCharSequence("android.bigText").toString().contains("« Forcer »"))
        press(73, 1); idle(2000)
        assertEquals("Il dort", title(73)); assertEquals(listOf("0:00", "0:35", "0:1B"), fake.log); verify(c, never()).close()
        plugged.clear(); broadcast(UsbManager.ACTION_USB_DEVICE_DETACHED); verify(c).close()
    }

    @Test fun forceStopsNothingWhenFilesCannotBeSaved() {
        PendingFiles.command = "/bin/false"
        val d = device(74, 0x50); plugged["a"] = d; val fake = FakeDisk(); connect(d, fake)
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); press(74, 0); press(74, 1); idle(1000)
        assertEquals("Raté", title(74)); assertTrue(fake.log.isEmpty())
        press(74, 0); assertEquals("En attente du démontage", title(74)); press(74, 2)
    }

    @Test fun canBeOpenedOnceWithoutHavingAnIcon() {
        assertEquals("SetupActivity", app.packageManager.getLaunchIntentForPackage(app.packageName)!!.component!!.shortClassName.trimStart('.'))
        val icons = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName)
        assertTrue(app.packageManager.queryIntentActivities(icons, 0).isEmpty())
    }

    @Test fun setupScreenAsksThenAnnouncesTheDiskAlreadyPlugged() {
        plugged["a"] = device(81, 0x50)
        val setup = Robolectric.buildActivity(SetupActivity::class.java).create().get()
        assertFalse(setup.isFinishing); assertNull(note(81))
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        setup.onRequestPermissionsResult(0, arrayOf(), intArrayOf())
        assertTrue(setup.isFinishing); assertEquals("Seagate Expansion 81 branché", title(81))
        plugged.clear(); assertTrue(Robolectric.buildActivity(SetupActivity::class.java).create().get().isFinishing)
        assertTrue(org.robolectric.shadows.ShadowToast.getTextOfLatestToast().startsWith("Dodo Disque est prêt"))
    }

    @Test fun diskTakenByAnotherAppStillGetsANotification() {
        `when`(volume.state).thenReturn("unmounted")
        val d = device(91, 0x50); plugged["a"] = d
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        assertEquals("Seagate Expansion 91 branché", title(91)); assertTrue(shadowOf(note(91).actions[0].actionIntent).isActivityIntent)
        val c = connect(d, FakeDisk()); `when`(c.claimInterface(any(), eq(true))).thenReturn(false)
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); press(91, 0)
        assertEquals("Raté", title(91)); assertTrue(note(91).extras.getCharSequence("android.bigText").toString().contains("another app"))
    }

    private val toasts get() = shadowOf(app).shownToasts.size
    private val lastToast get() = org.robolectric.shadows.ShadowToast.getTextOfLatestToast()

    @Test fun toastSaysWhenTheDiskCanBeUnplugged() {
        val d = device(101, 0x50); plugged["a"] = d; connect(d, FakeDisk())
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); press(101, 0)
        assertEquals("En attente du démontage", title(101)); assertEquals(0, toasts)
        press(101, 2); idle(); assertEquals(0, toasts)
        press(101, 0); `when`(volume.state).thenReturn("unmounted"); idle(1500)
        assertEquals("Il dort", title(101)); assertEquals("Dodo ! Vous pouvez débrancher le disque.", lastToast); assertEquals(1, toasts)
        plugged.clear(); broadcast(UsbManager.ACTION_USB_DEVICE_DETACHED); assertEquals(1, toasts)
    }

    @Test fun toastWarnsWhenEjectionFails() {
        `when`(volume.state).thenReturn("unmounted")
        val d = device(102, 0x50); plugged["a"] = d
        connect(d, FakeDisk { _, op -> if (op == 0x35) Triple(3, 0x0C, 0) else null })
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); press(102, 0); idle()
        assertEquals("Raté", title(102)); assertEquals("Le disque n’a pas pu être éjecté. Voir la notification.", lastToast); assertEquals(1, toasts)
    }

    @Test fun toastAlsoCoversSticksThatRefuseToStop() {
        `when`(volume.state).thenReturn("unmounted")
        val d = device(103, 0x50); plugged["a"] = d
        connect(d, FakeDisk { _, op -> if (op in listOf(0x35, 0x1B, 0x85)) Triple(5, 0x20, 0) else null })
        broadcast(UsbManager.ACTION_USB_DEVICE_ATTACHED); press(103, 0); idle()
        assertEquals("Cache vidé, moteur têtu", title(103)); assertEquals("Dodo ! Vous pouvez débrancher le disque.", lastToast)
    }
}
