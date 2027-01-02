# The iPad and iPhone app: building it and putting it on an iPad

> **Built, and it writes in a simulated iPad.** GitHub's Mac puts the app together, makes a note in it, draws a line and
> finds it again after the app was ended. Nearly every button, pen, eraser, lasso choice and setting has been pressed there
by a script, see [below](#trying-every-button-in-a-simulated-ipad). **Nobody has run it on a real iPad yet**, with a real Pencil.

Only a Mac can make the app, but you do not need to own one: GitHub lends them. What it makes is put on the iPad
from Windows or Linux.

## 1. Let GitHub build it

1. The file `.github/workflows/ipad.yml` has to be on the repository's **main branch**, or GitHub does not show it.
   Until then, a push that changes `iosApp/BUILD-REQUEST` on a `claude/` branch starts it, and no other push does.
2. On GitHub: **Actions ▸ iPad ▸ Run workflow**. Choose what to do:

   | | What it does |
   |---|---|
   | `app` | Makes the app for a real iPad. |
   | `tests` | Runs the shared tests on Apple's side, starts the app in a simulated iPad, writes a line and takes pictures. |
   | `both` | Both, side by side. |

3. When it is done, open the run and download **ipad** at the bottom. `NoteApp-Release-unsigned.ipa` in it is the app.

**What it costs.** Nothing in a public repository. In a private one Macs count tenfold, so the 2000 free minutes a
month are about 200 on a Mac. That is why it **starts only when asked** and is stopped after two hours. The app takes about 50 minutes,
on a Mac with an Intel processor: the newer ones GitHub lends have too little memory for it. When GitHub has no Mac free, a run ends as *cancelled* after a while: start it again.

### Trying every button in a simulated iPad

**Actions ▸ iPad tour ▸ Run workflow** goes through the whole app as a person would: it presses the buttons, draws with
every pen, erases, selects, sets every setting, and looks at the screen after each step. Seven parts run side by side,
up to half an hour each: pens and tools, things that are inserted, the library, the menu of a note, the settings, what those pass by, and reading
handwriting. On a
`claude/` branch a push that changes `iosApp/TOUR-REQUEST` starts it.

Each part says at the end which steps failed and why, and which buttons it saw and never pressed. The pictures are in
the files at the bottom of the run, for seven days. The steps themselves are in `iosApp/Tour`.

### Google's reader of handwriting

*Turn into typed text* and the search in handwriting use Google's ML Kit, which comes through CocoaPods only. `iosApp/Podfile` names it, and
`ipad.yml` puts it into the app for a real iPad. Google has no part of it for simulators on Macs with Apple's processor, so there the app is
made without it and has a stand-in that reads every line as "standin". The code goes by whether the library is there (`canImport`).

**Actions ▸ iPad reader ▸ Run workflow** tries the real library: a small app in `iosApp/Reader` fetches all four languages on an Intel Mac, reads a
line in each and deletes them again. Beside it the whole app is put together with the library, without keeping it. On a
`claude/` branch a push that changes `iosApp/READER-REQUEST` starts it.

CocoaPods takes no new versions since December 2026. What is there stays, but a newer ML Kit will have to come another way.

## 2. Put it on the iPad

Apple lets an app onto an iPad only when it is signed by somebody it knows. A free Apple account is enough, for
**seven days** at a time; then it has to be signed again, and the notes stay. A paid developer account (about
99 US dollars a year) makes it a year, and is needed for the App Store.

### From Linux (Debian, Ubuntu, Kali)

With [iloader](https://github.com/nab138/iloader), which is free and open and can install any `.ipa`. It is made by
others, asks for your Apple account, and has not been tried with this app. Apple changes its sign-in now and then, and
such programs then stop working until they are updated: always take the newest from its
[releases](https://github.com/nab138/iloader/releases). For Kali on an ordinary PC that is `iloader-linux-amd64.deb`.

```bash
sudo apt install usbmuxd ~/Downloads/iloader-linux-amd64.deb
```

```bash
sudo systemctl start usbmuxd
```

**If the code does not come, stop after the first try.** Apple locks an account by itself after too many. Take the newest iloader: versions
before 2.4.1 had trouble with codes by SMS. The code need not come by SMS: with the account signed in on the iPad itself, the iPad shows it,
or you find one under **Settings ▸ your name ▸ Sign-In & Security ▸ Get Verification Code**. A locked account is unlocked only by Apple, by
[resetting its password](https://iforgot.apple.com); [Apple's instructions](https://support.apple.com/en-us/102640).
Use an account made for this, not the one your photos and purchases are in.

Connect the iPad by cable, unlock it and tap **Trust**. Start iloader, sign in, choose the iPad, choose **Import IPA** and
give it `NoteApp-Release-unsigned.ipa`. Then go on with steps 2 and 3 below.

### From Windows

With a program that signs and installs, such as [Sideloadly](https://sideloadly.io) or
[AltStore](https://altstore.io). They are made by others, ask for your Apple account, and have not been tried with
this app. An Apple account made only for this is the careful choice.

1. Connect the iPad by cable and open the program. Give it `NoteApp-Release-unsigned.ipa` and the Apple account.
2. On the iPad, **Settings ▸ General ▸ VPN & Device Management**: trust the account.
3. **Settings ▸ Privacy & Security ▸ Developer Mode**: turn it on. The iPad starts again.

Always sign with the same account. With another one it is another app to the iPad, and does not find the notes.
**Deleting the app deletes its notes**, unless they are synced.

## On a Mac

```bash
brew install xcodegen
```

```bash
cd iosApp && xcodegen && open NoteApp.xcodeproj
```

That is the app for a simulator. For a real iPad, with the reader of handwriting, also:

```bash
brew install cocoapods && pod install && open NoteApp.xcworkspace
```

Choose your team under **Signing & Capabilities**, choose the iPad, press Run. It needs a JDK (17 or newer) as well.

## Where things are

| | |
|---|---|
| Notes | Files app ▸ On My iPad ▸ NoteApp ▸ Notes |
| What the clouds know the app by | Files app ▸ On My iPad ▸ NoteApp ▸ Sync setup: see [SYNC-SETUP.md](SYNC-SETUP.md#an-ipad-or-iphone) |
| The app's start, in Swift | `iosApp/iosApp` |
| Everything else that is Apple's | `androidApp/src/iosMain`, `core/src/iosMain` |
