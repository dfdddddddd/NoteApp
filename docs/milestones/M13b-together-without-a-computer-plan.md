# Milestone 13b: writing together without a computer (plan)

In [milestone 13](M13-writing-together.md) a computer has to be the server. Here a tablet or phone becomes the meeting place.
Everything but the trying out (stages 0 and 5) is built, and a computer can host as well. None of it has been tried on a real device.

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

Not in it: more than 12 people in a note.

### Remembered devices

* Two devices are paired **once**, by a QR code or a short code typed in. After that each has the other in a list, by its name.
* The host picks a name from the list. The other device asks *Join?* and nothing is opened without a yes. Both have to be on
  the same network with NoteApp open.
* Being remembered gives no access to any note. *Forget* takes a device off the list, and it cannot come back without a new code.
* **A short code** does what the QR code does where there is no camera: about twelve letters, for five minutes and one use.

### Looking through the notes of a remembered device

* In the settings of each remembered device its owner chooses what that one may do with their notes: **nothing**, **read**, or
  **read and edit**. It begins with nothing. Changing it back ends what is going on at once.
* The owner sees who is looking just now, and which note they have open.
* **In each note**: *Editing from other devices* by **nobody**, by **chosen devices**, or by **all**. It begins with all. The stricter of the
  two decides: a device that may only read never edits, and *nobody* stops editing, not reading.
* When editing is not allowed, the note says so and why. The owner's device refuses the changes as well, whatever the other one's app does.
* **Locked notes are never shown**, not even by name.
* **What the other device keeps: nothing.** Notes are lent while they are open and removed when they are closed. The exception is
  a change that has not reached the owner yet, because the connection was lost: it is kept until it has. A note one was *invited*
  to is different, as before: everyone keeps that one.
* An invitation to write in one note together goes on being a decision of its own: it lets those invited edit that note, and the app
  says so if the note is set to *nobody*. One's own devices, which sync by a cloud or a NAS, are not touched by any of this.

## How

| Part | Change |
|---|---|
| Server code | `Relay` and `RelayServer` stay as they are. The Android app includes module `server`, as the Windows and Linux app does. `MeetingPlace` gets an Android version beside `OwnServer` |
| Hosting | The host makes up a new password each time and keeps it to itself, so nobody else on the Wi-Fi can use the tablet as a server. Those with an invitation need none, as today |
| Invitation | The same `noteapp-live://…` text, drawn as a QR code. A new address keeps the note's secret, so old copies still match |
| Which address | A tablet can have several, such as Wi-Fi, hotspot and mobile data. The one others can reach has to be picked |
| Drawing the code | ZXing (Apache 2.0) on Android and computers, the system on an iPad. To be entered in DEPENDENCIES.md |
| Pairing | A code of its own with a secret only the two devices have, never the one of a note, which others know too |
| Finding each other | The host announces itself on the network, in a way that only remembered devices recognise. Where a network does not pass that on, the last address is tried |
| The short code | The address and eight random letters, stretched as a password is. Too few to be a key for good, enough for five minutes |
| Lent notes | The same messages as in writing together, in a place apart from the library. The owner's device checks every change against both settings |
| Scanning it | On Android [Google's code scanner](https://developers.google.com/ml-kit/code-scanner), which needs no camera permission but needs Google Play services. On an iPad the system's camera |

**Put right first:** the app kept one server password and used it for every server. Someone who had once saved a password and
then joined a device that was not hosting yet was told "wrong password", and the app stopped trying. Passwords are now kept per
server, and the proof of one goes only to the server it belongs to.

## What was checked

| Question | Answer |
|---|---|
| Does the server run on Android? | Yes, on a simulated Android 14: two connections, and 300 KB passed on between them. The release can be shrunk with it. Not run on a real device yet. When the port was taken, a fault inside the server would have ended the whole app; that is caught now |
| And on an iPad? | Ktor's server is published for iPad in the version used here (3.3.3). `Relay` uses some Java parts that need replacing |
| Must the host keep the app open? | **iPad: yes.** The system suspends an app in the background, and Apple [advises](https://developer.apple.com/forums/thread/840808) to stop listening then. **Android:** an app in the background can be [frozen](https://source.android.com/docs/core/perf/cached-apps-freezer) after about ten seconds. A permanent notification can prevent that. The first version keeps the app on screen, and stage 3 shows whether that is enough |
| Does a short break matter? | Devices try again by themselves, at most 30 seconds apart |
| Permissions | None new now. Once the app targets Android 17, host and guests must allow [access to the local network](https://developer.android.com/privacy-and-security/local-network-permission). An iPad already asks its guests |
| Do schools block it? | Many can: [separating devices](https://documentation.meraki.com/Wireless/Operate_and_Maintain/How_Tos/Firewall_and_Traffic_Shaping/Wireless_Client_Isolation) is a standard setting, recommended for guest networks. A hotspot is the way around it |

## Stages

Each ends with passing tests and can be used by itself.

0. **Try what exists between two real devices**, with a computer as the server: writing at once, Wi-Fi off and on, a tablet
   put to sleep, a large picture. This has never been done, and everything below depends on it.
1. **Android hosts**, with the invitation copied as text. Passwords are kept per server. **Built.**
2. **QR code**, showing and scanning. **Built.** An iPad reads it with its own camera, and shows one too.
3. **Remembered devices**, and the short code. **Built.**
4. **Looking through each other's notes**, with the settings for a device and for a note. **Built.**
5. **Try it for real:** home Wi-Fi, a hotspot, a school's Wi-Fi, the host leaving, an hour's battery. Then decide about the
   notification. The steps are in [WRITE-TOGETHER.md](../WRITE-TOGETHER.md#trying-it-between-two-devices).
6. **An iPad hosts, and a computer too.** **Built.** The server moved out of `server` into a module of its own, `relay`, which also runs on
   Apple's systems. A computer that hosts makes up a password each time, as a tablet does; *This computer is the server* stays as it is.

## Done when

* Two Android devices write together on a hotspot, with no computer, no internet and nothing typed but a name.
* Tests: joining before the host is there, a new address for the same note, a saved password for another server, the host
  leaving, another device hosting next, a stranger without an invitation.
* Remembered devices: a stranger on the network learns nothing, one that was forgotten cannot come back, nothing opens without a yes.
* Looking through notes: every pairing of the two settings, a setting changed while somebody is looking, a changed app that sends edits
  anyway, a locked note, a connection lost with changes on their way.
* All texts are there in English and Czech, and `WRITE-TOGETHER.md`, `KNOWN_ISSUES.md`, `DEPENDENCIES.md` and `README.md` are up to date.
