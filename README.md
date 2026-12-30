<div align="center">

<img src="docs/icon.png" alt="Dodo Disque icon" width="140">

# Dodo Disque

**Put your USB hard drive to sleep before you unplug it from your Android phone.**

[🇬🇧 English](README.md) · [🇫🇷 Français](READMEfr.md)

⬇️ **[Download the latest version](https://github.com/Kevinr99089/Dodo-Disk/releases/latest)**

</div>

---

## Why?

When you unmount a USB drive on Android, the system stops using it, but the motor can keep spinning. Pulling the cable at that moment is a rough way to stop a mechanical drive.

Dodo Disque tells the drive to write out its cache and stop its motor, then keeps it off until you unplug it. *"Dodo"* is what French children call going to sleep.

## What it looks like

<img src="docs/notification-en.png" alt="Illustration of the three notifications: disk connected, waiting for the unmount, asleep" width="480">

*Illustration: the exact look depends on your phone.*

There is no icon and no screen. Everything happens in one notification.

## Features

- **Automatic notification** when a USB disk is plugged in, with an **Eject the disk** button.
- **Waits for Android**: if the disk is still mounted, Dodo Disque waits until you unmount it, then turns it off by itself.
- **Keeps the disk off**: Android cannot take the disk back and wake it up while it is still plugged in.
- **Several disks** at once, each with its own notification.
- **No root, no ads, no account, no internet access.**
- **46 languages**, chosen from the phone's language.

## Requirements

- Android 8.0 or later.
- A phone or tablet that supports USB OTG.
- A USB disk or enclosure that supports the standard *Bulk-Only* protocol, which is the case for most of them.

## Installation

1. Download the `.apk` from the [Releases page](https://github.com/Kevinr99089/Dodo-Disk/releases/latest) and install it. No icon appears: this is normal.
2. Plug in your disk. Android offers to open Dodo Disque: accept, and tick **Always** so that you are not asked again for this disk.
3. Allow notifications when asked.

To uninstall it, go to **Settings > Apps > Dodo Disque**.

## How to use it

1. Plug in the disk. The notification appears.
2. When you are done, tap **Eject the disk**.
3. If the disk is still mounted, tap **Unmount** (or **Eject**) in Android's own USB notification. Only Android is allowed to do this step.
4. Wait for **It is asleep**, and until the disk no longer vibrates. Then unplug it.

To wake the disk up, unplug it and plug it back in.

## Good to know

- **Beta**: tested on very few phones and disks so far. Please report problems in the [Issues tab](https://github.com/Kevinr99089/Dodo-Disk/issues), with the text after "Detail" and the model of your disk or enclosure.
- **USB sticks** have no motor and may refuse the stop command. Dodo Disque still empties their cache and tells you when they can be unplugged.
- **Phones with an SD card**: Android does not say which storage is on USB, so Dodo Disque also waits for the SD card to be unmounted.
- **The notification no longer appears?** Your phone may have put the app to sleep. On Samsung, add it to the apps that are never put to sleep.

## Permissions

| Permission | Why |
| --- | --- |
| Notifications | The notification is the whole app. |
| Foreground service (connected device) | To keep the disk off until it is unplugged. |
| Change network state | Android requires a permission from a fixed list for this type of service. Dodo Disque never touches the network. |

## Translations

The translations were made with AI and have not been reviewed by native speakers. Corrections are welcome: each language has its own file, `app/res/values-<language>/strings.xml`.

## Build it yourself

You need Java 21. Nothing else to install, not even Android Studio.

```sh
./gradlew apk test
```

The APK is created in `build/apk/`. It is signed with a temporary key, so it cannot be installed over the version from the Releases page.

## License

[MIT](LICENSE). AI-assisted (Claude).
