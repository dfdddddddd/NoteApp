# Setting up sync

NoteApp keeps your notes in **your own** Google Drive or OneDrive. There is no NoteApp server. The
price of that is one job, done once per service: telling Google or Microsoft that this app exists, so
that they let it ask you to sign in. Until that is done, signing in fails and says so.

You need a computer with a browser. It costs nothing with Google. You do **not** need to change any
code. Google and Microsoft rename their buttons now and then; if a name here does not match, look for
the closest one.

An Android tablet, a computer and an iPad are registered separately, in the same Google project. For Windows and
Linux see [A computer](#a-computer-windows-or-linux), for the iPad [An iPad or iPhone](#an-ipad-or-iphone).

For Android, what gets registered is the app *as it is signed*. These are the values for the builds made so far:

| | |
|---|---|
| Package name | `com.example.noteapp.debug` |
| SHA-1 | `D2:89:89:ED:1F:FD:49:16:02:84:F7:C1:5D:DE:62:7A:F6:97:28:AC` |

A build signed with another key, or with another package name, has to be registered again. To see the
values of any build: `./gradlew :androidApp:signingReport`.

## Google Drive

1. Open <https://console.cloud.google.com>, sign in with any Google account, and make a new project
   (the project list is at the top). Call it `NoteApp`. The project is only where the app is
   registered; the notes go to whichever account you later sign in with on the tablet.
2. Search for **Google Drive API**, open it and press **Enable**.
3. In the menu, open **Google Auth platform** and press **Get started** if it is offered. App name
   `NoteApp`, your address as the support and contact address, audience **External**.
4. Under **Data access**, press **Add or remove scopes** and tick `.../auth/drive.file`. This lets the
   app see the files it made itself and nothing else in your Drive.
5. Under **Audience**, press **Publish app**, so that it says **In production**. Do not skip this: while
   it says *Testing*, Google signs you out again every seven days.
6. Under **Clients**, press **Create client**, application type **Android**. Give it any name, and
   the package name and SHA-1 from the table above.

That is all. There is no key to copy: Google recognises the app by its package name and signature. It
can take a while before a new client works.

On each device: **Settings ▸ Sync ▸ Sign in to Google Drive**, with the same Google account, and leave
the box about files ticked. Your Drive gets a folder called `NoteApp`.

## OneDrive

Registering an app with Microsoft needs a Microsoft **Azure** account, which can ask for a phone
number and a payment card to check who you are. If Google Drive is enough, you can leave this out.

1. Open <https://entra.microsoft.com> or <https://portal.azure.com>, go to **App registrations** and press **New registration**.
2. Name `NoteApp`. Under supported account types choose the one for **personal Microsoft accounts
   only**. (Work and school accounts are not supported.) Register.
3. Open **Authentication**, add a platform, and choose **Mobile and desktop applications** - not
   *Android*, which is for Microsoft's own library. As the custom redirect URI enter
   `com.example.noteapp.debug://oauth`.
4. On the overview page, copy the **Application (client) ID**.
5. In the project, copy `config/app-config.example.properties` to `config/app-config.properties` and
   put the ID in it: `onedrive.clientId=...`. It is not a secret, but the file is not committed.
6. Build the app again. **OneDrive appears in Settings ▸ Sync only in a build that has the ID.**

## A computer (Windows or Linux)

Nothing has to be built again. Each service ends with one file, which goes into a folder that the app shows under
**Settings ▸ Sync ▸ Open folder**. On Windows it is `%APPDATA%\NoteApp\sync-setup`, on Linux
`~/.local/share/noteapp/sync-setup`. Signing in appears on that screen by itself a second later.

**Google Drive**

1. Open <https://console.cloud.google.com> and choose **the same project** as for the tablet. This matters: Google
   shows an app only the files made by apps of its own project, so with another project the computer would not
   see the tablet's notes and would start a second `NoteApp` folder.
2. If there is no project yet, do steps 1 to 5 under *Google Drive* above first.
3. **Google Auth platform ▸ Clients ▸ Create client**, application type **Desktop app**, any name, **Create**.
4. Press **Download JSON** in the window that appears. Google shows the file only then; if it was closed, make another client.
5. Put the file (`client_secret_....json`) into the folder. Its name does not matter, the ending `.json` does.

**OneDrive**

1. Open the registration made for the tablet (or make one: steps 1 and 2 under *OneDrive*).
2. **Authentication ▸ Mobile and desktop applications ▸ Add URI**: `http://localhost`. Save.
3. Make a text file called `onedrive.txt` with the **Application (client) ID** in it and put it into the folder.

Then **Sign in**: the browser opens, you choose the account, leave the box about files ticked, and go back to the
app. Do not share the Google file: with it another program can call itself your NoteApp. It does not open anybody's Drive.

Whoever builds the app can put the same values into `config/app-config.properties`; then nobody needs a file.

Do not let another program (OneDrive's or Google's own) sync the folder `Documents/NoteApp` as well.

## An iPad or iPhone

As on a computer, each service ends with one file. It goes into **Files ▸ On My iPad ▸ NoteApp ▸ Sync setup**, a folder
that is there once the app has been started. Nothing has to be built again.

**Google Drive**

1. Open <https://console.cloud.google.com> and choose **the same project** as for the other devices, for the reason above.
2. **Google Auth platform ▸ Clients ▸ Create client**, application type **iOS**, any name, bundle ID `com.example.noteapp`.
3. Press **Download plist** and put that file into the folder. A text file with the client ID in it does as well.

**OneDrive**

1. Open the registration made for the other devices (or make one: steps 1 and 2 under *OneDrive*).
2. **Authentication ▸ Mobile and desktop applications ▸ Add URI**: `com.example.noteapp://oauth`. Save.
3. Put a text file with the **Application (client) ID** in it into the folder.

Whoever builds the app can put both into `config/app-config.properties` (`google.ios.clientId`, `onedrive.clientId`).

## What to expect

* A computer does not know whether its connection costs anything, so it has no choice about mobile data. When the
  window is closed, it goes away at once and the app stays for up to half a minute to send what is new.

* **Sync over** decides about mobile data: *Wi-Fi only*, *Big files on Wi-Fi only* (the default), or
  *Wi-Fi and mobile data*. Big files are pictures, PDFs and recordings over 5 MB. A phone's hotspot
  counts as mobile data.
* It syncs when the app is opened, when a note is left, every three minutes while the app is on
  screen, and once more after the app is left. To not wait for that: the cloud in the library's top bar
  (on a phone, **Sync now** in the library's menu) syncs everything, and **Sync this note** in a note's
  menu only that note. Both appear once you are signed in. It is not live: two people do not see each other write.
* Write on both devices without a connection and both sets of writing are kept. Only when the **same
  typed paragraph** was changed on both does the app ask which text you want.
* The files in the `NoteApp` folder are not meant to be opened, renamed or removed by hand.
* Notes are **not encrypted** by the app in your cloud, so Google or Microsoft could read them. The exception
  is a **locked note**: only its title, dates and size can be seen there. Another device shows it by its title
  and gets what is in it once the password has been typed there.
* Locking a note that was synced before replaces its files in the cloud, but **the old ones may stay in
  the cloud's bin** for some weeks. Empty the bin if that matters.
* Sync is **not a backup**: what you delete for good is deleted everywhere.
* **Stop syncing on this device** leaves every note where it is, here and in the cloud.

## When it does not work

| It says | It is usually |
|---|---|
| *This build of NoteApp is not registered with the service yet* | The package name or the SHA-1 does not match the build on the device (Google), or the client ID is wrong (Microsoft). |
| *... Google Drive API has not been used in project ...* | Step 2 of Google Drive. |
| *redirect_uri_mismatch* in the browser, on a computer | The Google client is not of the type *Desktop app*, or `http://localhost` is missing at Microsoft. |
| A computer signs in but does not show the tablet's notes | Another account, or a Google client from another project. |
| *You need to sign in again*, every week | Step 5 of Google Drive. |
| The browser does not return to the app after signing in to OneDrive | The redirect URI in step 3. |

## A NAS, later

A Synology or any other NAS will be one more storage beside these two. Everything above the storage -
merging, folders, conflicts, the settings - is already the same for all of them: what has to be written
is one implementation of `SyncStorage` (list, read, write, delete) over WebDAV, and its sign-in.
