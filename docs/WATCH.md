# NoteApp on a Galaxy Watch

Looking at chosen notes on the wrist. For a Galaxy Watch 4 or newer, or any other watch with Wear OS 3 or later. Made first of all for the
screen of a Galaxy Watch Ultra.

## Using it

1. In the menu of a note, on the phone or on a tablet that syncs with it, choose **Show on watch**. Only such notes go to the watch.
2. Open NoteApp on the watch. The note that was changed last is at the top.

| On the watch | |
|---|---|
| Tap on a page | Zooms in there |
| Drag | Moves the page while it is zoomed in |
| Double tap | Shows the whole page again |
| Finger round the edge of the screen (the touch bezel), a turning bezel or a crown | The next page or the one before; zoomed in, down and up the page |
| Swipe up or down on a whole page | The next page or the one before, also with the touch bezel switched off |
| Swipe to the right on a whole page, or the Back button | Back to the list |

The Galaxy Watch Ultra has neither a crown nor a ring that turns, only the touch bezel. If nothing happens on it, look in the watch's own settings
whether it is switched on.

The notes stay on the watch and can be read with the phone away. What is switched off, thrown away or locked goes from the watch when the phone next reaches it.

## Installing it over Wi-Fi

You need the computer that NoteApp is built on, with [Android's platform tools](https://developer.android.com/tools/releases/platform-tools) (`adb`)
30 or newer, and the watch and the computer on **the same Wi-Fi**.

> **Build both apps on the same computer, and the same kind of both.** The watch takes notes only from a phone app with the same id, signed with the
> same key. The test key is made separately on every computer. *tablet* goes with *tablet*, *release* with *release*.

### 1. Build, and update the phone first

```bash
./gradlew :androidApp:assembleTablet :watchApp:assembleTablet
```

Install `androidApp/build/outputs/apk/tablet/androidApp-tablet.apk` on the phone as always. An older NoteApp there does not know of the watch.

### 2. Let the watch be reached (once)

On the watch:

1. **Settings > About watch > Software information**, and tap **Software version** five times. It says that developer mode is on.
2. **Settings > Developer options**: switch on **ADB debugging**, and **Turn off automatic Wi-Fi** if it is there, or the watch leaves the Wi-Fi while the phone is near.
3. There, **Wireless debugging**: switch it on and allow it on this network.
4. In *Wireless debugging*, **Pair new device**. It shows a code, and an address with a port, such as `192.168.1.20:37123`.

On the computer, with the address and port that the watch shows **at that moment**:

```bash
adb pair 192.168.1.20:37123
```

It asks for the code.

### 3. Connect and install

The *Wireless debugging* screen itself shows an address with **another port** than the one for pairing. With that one:

```bash
adb connect 192.168.1.20:41234
adb devices
adb -s 192.168.1.20:41234 install -r watchApp/build/outputs/apk/tablet/watchApp-tablet.apk
```

`-s` says that the watch is meant and not a phone that is connected too. (A phone refuses the watch app.) The port changes now and then; look at it again if it does not connect.

### 4. Afterwards

Switch **Wireless debugging** and **ADB debugging** off again: they cost battery, and let a paired computer into the watch.

For your own release: `./gradlew :watchApp:assembleRelease`, signed with the key of [RELEASE](RELEASE.md), and
`watchApp/build/outputs/apk/release/watchApp-release.apk`.

## If nothing comes

- Open NoteApp on the watch: it asks the phone to look.
- Open NoteApp once on the phone after updating it, and look whether *Show on watch* has its tick.
- Is the watch connected in the Galaxy Wearable app?
- Were both apps built on the same computer, both *tablet* or both *release*? If not, the system keeps them apart and says nothing.

## To try on a real watch

No automatic test can tell these. Google's part between phone and watch has not run yet either.

1. Choose a note of a few pages. Does it arrive, and how long does it take?
2. Is handwriting easy to read after one tap? Is it too large or too small?
3. Does dragging feel smooth? Does the sharp picture come fast enough after zooming in?
4. Touch bezel: one page for each click? The right way round? How is it while zoomed in?
5. Does a swipe to the right on a whole page always go back, and never while zoomed in?
6. Does the screen go dark too soon while reading?
7. Phone switched off or away: can the notes still be read?
8. Change a page, switch a note off, lock one, throw one away: does the watch follow?
9. Choose a note on the tablet: does it reach the watch by way of the phone?
10. A very large endless note: is it sharp enough?
11. The battery of the watch and of the phone, over a day with and a day without.
