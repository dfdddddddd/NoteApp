# Making a signed release

Every build so far was signed with a **test key** that comes with the project's build tools. A release is
signed with a **key of your own**. Android installs an update only when it is signed with the same key as
the app that is there, so whoever has the key decides what NoteApp is on your tablet.

A release is also smaller than the test build and has another id, `com.example.noteapp`, so Android sees it
as **another app**. How your notes get there is in [step 4](#4-moving-over-from-the-test-app).

> **Before giving it to other people or putting it on Google Play**, decide the final name and app id
> (milestone 15). `com.example.noteapp` is a placeholder that Play
> does not accept, and changing it later means moving over once more.

## 1. Make your key (once)

You need a computer with Java 17 or newer. In a folder **outside** the project, one that you back up:

```bash
keytool -genkeypair -keystore noteapp-release.jks -alias noteapp -keyalg RSA -keysize 4096 -validity 10000
```

It asks for a password and for a name, which anyone who has the app can read; it need not be your own.

**Keep a copy of the file and the password in two safe places.** If either is lost, no later version can
update the app on anyone's device. If somebody else gets both, they can make updates in your name. Never
send them to anyone and never put them in the project.

## 2. Tell the project where it is

```bash
cp config/signing.example.properties config/signing.properties
```

Fill in the four lines of `config/signing.properties`. Git ignores that file. On Windows write the path with `/`.
Without the file a release is built all the same, but unsigned, and Android will not install it.

## 3. Build

Raise `versionCode` and `versionName` in `androidApp/build.gradle.kts`, and `AppInfo.VERSION`, and both numbers in
`watchApp/build.gradle.kts` too ([the watch app](WATCH.md)). Then, for your own
tablet:

```bash
./gradlew :androidApp:assembleRelease
```

The app is `androidApp/build/outputs/apk/release/androidApp-release.apk`. If it is called `-unsigned`, step 2
is missing. For Google Play, a bundle, `androidApp/build/outputs/bundle/release/androidApp-release.aab`:

```bash
./gradlew :androidApp:bundleRelease
```

Google Play signs what people download with a key it keeps, and yours then only proves that an upload is from you
(Play App Signing). An app from Play and one built here are then signed differently, and neither can update the other.

Try a release on a tablet before giving it to anyone: code that seems unused is left out of it, and out of no other build.

## 4. Moving over from the test app

Your notes are in **Documents/NoteApp**, which belongs to neither app. (If Settings > Storage in the test app says
they are somewhere else, press "Store in Documents/NoteApp" there first, and open the app once more.)

1. **Update the test app to 0.9.11 or later and open it once.** From then on it writes your folders, favourites and
   trash beside the notes. A test app older than that keeps them to itself, and they would be lost.
2. If a note is locked, make sure you know the password or have the twelve words.
3. Close the test app: open the recent apps and swipe it away.
4. Install the release, open it, and allow access to all files.
5. It says that another NoteApp uses your notes. Press **Use my notes here**.
6. Look that everything is there. Then uninstall the test app, called "NoteApp test". The notes stay.

Only one of the two uses the notes at a time. Open the other one, and it asks first in the same way.

**What has to be done again**, as Android keeps it for each app: signing in to Google Drive or OneDrive (and
registering the new app, step 5), fingerprint unlock, and the language if you chose one in the app. Equations you wrote for
measuring the maths reader stay in the test app; send them from there first if you want to keep them.

## 5. Sync

Google and Microsoft know the app by its id and its key, so both have to be told of the release: the steps in
[SYNC-SETUP](SYNC-SETUP.md) once more with package name `com.example.noteapp` and the SHA-1 that this prints:

```bash
keytool -list -v -keystore noteapp-release.jks -alias noteapp
```

For an app from Google Play it is the SHA-1 of Play's own key, shown in the Play Console under App signing.
