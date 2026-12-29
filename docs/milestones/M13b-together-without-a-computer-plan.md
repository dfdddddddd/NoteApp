# Milestone 13b: writing together without a computer (plan)

Nothing of it is built yet. In [milestone 13](M13-writing-together.md) a computer has to be the server. Here a tablet or phone becomes the
meeting place, and the others scan a QR code. Read in the code of version 0.13.0; nothing here has been tried on a device.

## What it does

1. In a note's menu, *Write together…*, then *Host on this device*. Only a name is asked for, and only the first time.
2. A QR code appears. *Copy invitation* stays, for computers without a camera.
3. The others choose *Join*, then *Scan*. The note comes to them and opens.

* It needs no internet and no password. Everyone must be on the same Wi-Fi or on one device's hotspot.
* While hosting, the screen stays on and the note's bar shows it. It ends with *Stop hosting* or when the app is closed.
* If the host goes away, everyone keeps the whole note and can write on alone. What they wrote is brought together at the
  next meeting. Anyone who has the note can host the next one.
* A device often gets a new address on another Wi-Fi. The others then scan the new code once. It is the same note, not a copy.
* A computer as the server, as in milestone 13, stays as it is.

Not in it: finding a host by itself, without a code; more than 12 people in a note.

## How

| Part | Change |
|---|---|
| Server code | `Relay` and `RelayServer` stay as they are. The Android app includes module `server`, as the Windows and Linux app does. `MeetingPlace` gets an Android version beside `OwnServer` |
| Hosting | The host makes up a new password each time and keeps it to itself, so nobody else on the Wi-Fi can use the tablet as a server. Those with an invitation need none, as today |
| Invitation | The same `noteapp-live://…` text, drawn as a QR code. A new address keeps the note's secret, so old copies still match |
| Which address | A tablet can have several, such as Wi-Fi, hotspot and mobile data. The one others can reach has to be picked |
| Drawing the code | ZXing (Apache 2.0) on Android and computers, the system on an iPad. To be entered in DEPENDENCIES.md |
| Scanning it | On Android [Google's code scanner](https://developers.google.com/ml-kit/code-scanner), which needs no camera permission but needs Google Play services. On an iPad the system's camera |

**To put right first:** the app keeps one server password and uses it for every server. Someone who once saved a password and
then joins a device that is not hosting yet is told "wrong password", and the app stops trying. Passwords must be kept per
server, and the proof of one sent only to the server it belongs to.

## What was checked

| Question | Answer |
|---|---|
| Does the server run on Android? | Likely: it is ordinary Kotlin for Java 17 and the app already uses Ktor. Not built or run there yet, and the shrunk release has to be tried too |
| And on an iPad? | Ktor's server is published for iPad in the version used here (3.3.3). `Relay` uses some Java parts that need replacing |
| Must the host keep the app open? | **iPad: yes.** The system suspends an app in the background, and Apple [advises](https://developer.apple.com/forums/thread/840808) to stop listening then. **Android:** an app in the background can be [frozen](https://source.android.com/docs/core/perf/cached-apps-freezer) after about ten seconds. A permanent notification can prevent that. The first version keeps the app on screen, and stage 3 shows whether that is enough |
| Does a short break matter? | Devices try again by themselves, at most 30 seconds apart |
| Permissions | None new now. Once the app targets Android 17, host and guests must allow [access to the local network](https://developer.android.com/privacy-and-security/local-network-permission). An iPad already asks its guests |
| Do schools block it? | Many can: [separating devices](https://documentation.meraki.com/Wireless/Operate_and_Maintain/How_Tos/Firewall_and_Traffic_Shaping/Wireless_Client_Isolation) is a standard setting, recommended for guest networks. A hotspot is the way around it |

## Stages

Each ends with passing tests and can be used by itself.

0. **Try what exists between two real devices**, with a computer as the server: writing at once, Wi-Fi off and on, a tablet
   put to sleep, a large picture. This has never been done, and everything below depends on it.
1. **Android hosts**, with the invitation copied as text. Passwords are kept per server.
2. **QR code**, showing and scanning.
3. **Try it for real:** home Wi-Fi, a hotspot, a school's Wi-Fi, the host leaving, an hour's battery. Then decide about the notification.
4. **An iPad hosts.** Last, because it is the most work. Until then an iPad can join.

## Done when

* Two Android devices write together on a hotspot, with no computer, no internet and nothing typed but a name.
* Tests: joining before the host is there, a new address for the same note, a saved password for another server, the host
  leaving, another device hosting next, a stranger without an invitation.
* All texts are there in English and Czech, and `WRITE-TOGETHER.md`, `KNOWN_ISSUES.md`, `DEPENDENCIES.md` and `README.md` are up to date.
