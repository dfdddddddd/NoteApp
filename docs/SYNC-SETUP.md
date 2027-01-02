# Setting up sync

NoteApp keeps your notes in **your own** Google Drive or OneDrive, or on [your own NAS](#a-nas-or-a-server-of-your-own).
There is no NoteApp server. A NAS needs nothing registered; go straight to that part. With Google and Microsoft the
price of that is one job, done once per service: telling Google or Microsoft that this app exists, so
that they let it ask you to sign in. Until that is done, signing in fails and says so.

You need a computer with a browser. It costs nothing with Google. You do **not** need to change any
code. Google and Microsoft rename their buttons now and then; if a name here does not match, look for
the closest one.

With Google, an Android tablet, a computer and an iPad are registered separately, in the same project; with Microsoft
one registration does for all. For Windows and Linux see [A computer](#a-computer-windows-or-linux), for the iPad [An iPad or iPhone](#an-ipad-or-iphone).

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

One registration does for every device. If Google Drive is enough, you can leave this out.

**What Microsoft asks for first.** Since June 2024 an app can only be registered inside a *directory*, and a personal
Microsoft account has none to begin with. A free **Azure** account makes one, called *Default Directory*. Signing up
for it takes a phone number and a credit or debit card, not a prepaid one. Microsoft says that it only checks the
card, perhaps with a hold of 1 dollar that it gives back, and charges nothing unless you move to *pay-as-you-go*.
NoteApp needs nothing that is paid for, so do not move to it. After 30 days Microsoft switches the Azure
*subscription* off. The registration belongs to the directory and not to the subscription, so it should go on
working, but Microsoft does not promise that anywhere we could find.

1. Open [App registrations](https://portal.azure.com/#view/Microsoft_AAD_RegisteredApps/ApplicationsListBlade) and sign in
   with your personal Microsoft account. Press **New registration**. If a form opens, go on with step 3.
2. If it says that creating applications outside of a directory is deprecated, open
   <https://azure.microsoft.com/pricing/purchase-options/azure-account>, press **Try Azure for free**, and sign up with the
   same account. Then do step 1 again.
3. Name `NoteApp`. Under **Supported account types** choose **Personal accounts only**. (Work and school accounts are
   not supported.) Leave the redirect URI empty and press **Register**.
4. On the **Overview** page, copy the **Application (client) ID**. It is not a secret. The app needs no client secret and
   nothing under *API permissions*.
5. Open **Authentication**, and on the tab **Redirect URI configuration** press **Add Redirect URI**. Choose **Mobile and
   desktop applications** - not *Android* or *iOS / macOS*, which are for Microsoft's own library and ask for a signature
   hash. Under **Custom redirect URIs** enter the address for each kind of device you use, and press **Configure**. If
   there is room for one only, do this step once for each:

   | Device | Redirect URI |
   |---|---|
   | Android tablet or phone | `com.example.noteapp.debug://oauth` |
   | Windows or Linux | `http://localhost` |
   | iPad or iPhone | `com.example.noteapp://oauth` |

**On Android** the ID has to be built into the app:

1. In the project, copy `config/app-config.example.properties` to `config/app-config.properties` and
   put the ID in it: `onedrive.clientId=...`. Git ignores that file, so it is not committed.
2. Build the app again and install it. **OneDrive appears in Settings ▸ Sync only in a build that has the ID.**

A computer and an iPad need no new build: see below. In OneDrive the notes are in `Apps/NoteApp`, the only folder the app can open.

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

1. Make the registration under *OneDrive* above, if there is none yet.
2. See that `http://localhost` is among its redirect URIs (step 5 there).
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

1. Make the registration under *OneDrive* above, if there is none yet.
2. See that `com.example.noteapp://oauth` is among its redirect URIs (step 5 there).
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
* Sync is **not a backup**: what you delete for good is deleted everywhere. For that there is [a second place](#a-backup-in-a-second-place).
* **Stop syncing on this device** leaves every note where it is, here and in the cloud.

## A backup in a second place

*Settings, Sync, Backup in a second place* keeps a copy of every note somewhere else: another service, another account of the
same one, or a NAS. It needs the same setup as sync above, has a sign-in of its own, and works with sync on or off.

**It is a copy in one direction, not a second sync.** Sync makes all devices the same, so what is deleted or spoiled on one is
deleted or spoiled on all. The backup only receives. What you delete stays there until you remove it there yourself.

* **When:** shortly after the app is opened, every five minutes while it is on screen, and once more after it is left. A note you
  are writing in is copied at most every quarter of an hour. **Back up now** copies everything at once. **Sync over** counts for it too.
* **What is kept of each note:** the newest three copies, the last of each day for two weeks, and about one a month for a year.
* **Last complete copy** moves only when everything was copied, so an old date there means that something is missing. The line above it says what.
* **Get notes back** lists what is there, also from your other devices and on a new one. A note you no longer have comes back with
  its folder. One that you still have is never changed: the copy becomes a second note beside it.
* If the backup has a fault, sync goes on, and the other way round.
* It cannot be the place that is synced with. On a NAS take another folder, and better another NAS: one broken disk would take both.
* **Not in it:** the earlier versions in a note's history, tags and the colours of covers.
* Notes there are **not encrypted** by the app, except locked ones. Of those, title, folder, dates and size can be seen. A note you lock is copied
  again at once and its readable copies are deleted, but the service's own bin may keep them for some weeks.
* A locked note comes back locked, with the password it had then.
* Pictures, PDFs and recordings of 1 MB or more are stored once. One that you take out of a note stays in the backup until the note's copies are removed.
* On a NAS its files begin with `b~`.

To try, with real places, before you rely on it:

1. Sign in, press *Back up now*, and wait for *Last complete copy: just now*.
2. Delete a note you do not need for good, and sync. Get it back from the backup.
3. Write in a note, back up, and get its older copy back. Both notes are there.
4. Do the same with a locked note, and with one that has a PDF or a recording.
5. Switch the NAS off, or sign the app out at the service. Sync goes on, and the settings say what is wrong with the backup.

## When it does not work

| It says | It is usually |
|---|---|
| *This build of NoteApp is not registered with the service yet* | The package name or the SHA-1 does not match the build on the device (Google), or the client ID is wrong (Microsoft). |
| *... Google Drive API has not been used in project ...* | Step 2 of Google Drive. |
| *redirect_uri_mismatch* in the browser, on a computer | The Google client is not of the type *Desktop app*, or `http://localhost` is missing at Microsoft. |
| A computer signs in but does not show the tablet's notes | Another account, or a Google client from another project. |
| *You need to sign in again*, every week | Step 5 of Google Drive. |
| *Nothing answers at that address*, from a NAS | Another network than the NAS, the wrong port, or WebDAV or its port shut off by the NAS's firewall. |
| *Something answers there, but not WebDAV* | The port of the NAS's web page (such as 5000 or 5001) in place of the one for WebDAV. |
| *The folder for the notes cannot be found on the NAS* | Its disk is not there, or the folder was renamed. NoteApp does not begin a new one by itself. |
| *The NAS shows another certificate than before* | It made itself a new one, or this is another device. Sign in again and compare the fingerprint. |
| The browser does not return to the app after signing in to OneDrive | The redirect URI in step 5 of OneDrive. |
| Microsoft says *The ability to create applications outside of a directory has been deprecated* | Your account has no directory yet: step 2 of OneDrive. |

## A NAS, or a server of your own

Any NAS or server will do that speaks **WebDAV**, an open standard that nearly all of them have. NoteApp uses nothing
that only one make has. Tried so far, on one computer: Apache, nginx and WsgiDAV. **No real NAS yet.** The steps for each
make below come from the makers' own pages where these could be read, and names of buttons change: look for the closest one.

### What you need from any of them

1. **WebDAV switched on**, best with **https**, and its port. It is not the port of the NAS's web page.
2. **A user** who may read and write in one shared folder. One made just for NoteApp, with rights to nothing else, is
   safest: the app keeps the password on each device.
3. **Settings ▸ Sync ▸ Use your own NAS** on each device, with the same address, folder and user everywhere:

| Field | For example |
|---|---|
| Address | `https://192.168.1.20:5006` |
| Folder for the notes | `home/NoteApp`: a shared folder first, then one that NoteApp makes by itself |
| User name, password | those of the user on the NAS |

NoteApp then tries out with a small file whether the server can do all it needs, and only then begins. Give the NAS a
fixed address in your router, or use its name, so that the address stays the same.

### Synology

1. **Package Center**: install **WebDAV Server**, and open it.
2. Tick **Enable HTTPS**. The port is **5006** (5005 is the one without https).
3. For the folder `home/NoteApp`, the home folders have to be on: **Control Panel ▸ User & Group ▸ Advanced ▸ Enable user
   home service**. Without that, use a shared folder of yours, such as `documents/NoteApp`.
4. The user needs the right to use it: **Control Panel ▸ User & Group**, edit the user, **Applications ▸ WebDAV Server**.
5. If the firewall under **Control Panel ▸ Security** is on, let port 5006 through. A QuickConnect name does not work as the address.

### QNAP

1. **Control Panel ▸ Applications ▸ Web Server**: enable the web server, and **WebDAV** on its own tab.
2. **Control Panel ▸ Privilege ▸ Shared Folders**, edit the permissions of the folder, choose the type **WebDAV access**, and allow
   the user to read and write.
3. The address has the web server's port: `https://192.168.1.20:443` for example, if https is on there.

### Asustor

**Services ▸ WebDAV ▸ Enable secured WebDAV service (SSL)**. The port is **9802** (9800 without https).

### Nextcloud, on any machine

Address `https://your.server/remote.php/dav/files/USERNAME`, folder `NoteApp`. As the password make an **app password** under
**Personal settings ▸ Security**; with a second step at sign-in it does not work otherwise.

### Others

TrueNAS and Unraid have WebDAV as an app to install. A web server does as well: Apache with `mod_dav`, or nginx with
its `dav-ext` module, which has to allow `PUT DELETE MKCOL MOVE` and `PROPFIND`. The sign-in has to be of the kind *Basic*. If
another program does the https in front of it, it must let files of any size through (`client_max_body_size 0` in nginx).

### Certificates and https

* **A certificate the NAS made itself** is usual at home, and nobody vouches for it. NoteApp shows its **SHA-256 fingerprint** before it
  sends the password. Compare it with the one the NAS shows (in its settings under certificates, or in a browser under the
  padlock) and press **Trust this one**. From then on only that very certificate is accepted at that address. When it is
  renewed, sync stops and asks again. Accepting any certificate would be easier, but then
  anyone in the network could pretend to be the NAS.
* **A real certificate** (most NAS can get a free one from Let's Encrypt) is never asked about, if you use the name it is for.
* **Without https** (`http://`) NoteApp connects only within your own network: addresses such as `192.168.…`, `10.…` and
  names such as `nas` or `nas.local`. There, others in the same network could read the password and the notes on their way, and
  the app says so. To an address on the internet it refuses, because then anybody along the way could.

### From outside your home

Use a VPN to your home (many routers and NAS have one). Opening the NAS's port to the internet works too, but invites
others to try passwords. When the NAS cannot be reached, you go on writing; the notes are sent once it can.

### What is on the NAS

One folder with many small files, whose names begin with `n~`, `a~`, `l~` and `i~`, or with `b~` for a backup. They are not notes to open, and should
not be renamed or removed. Files called `arriving~…` are on their way and clear themselves up. Other files in the folder are left alone.

* If the folder is emptied, or the NAS gets a new disk, no note is removed from any device. They are all sent again.
* Snapshots or backups of the folder on the NAS are fine. After an older one is put back, the devices send what is missing.
* Do not let another program sync that folder at the same time.

### To try, with a real NAS

With notes you also have elsewhere:

1. Connect a tablet, then a computer, with the same address and folder. The notes of each appear on the other.
2. Switch Wi-Fi off on both, write in the same note on both, switch it on again. Both writings are there after a minute or two.
3. Add a PDF or a recording of over 100 MB, and switch Wi-Fi off in the middle of sending. It arrives after Wi-Fi is back.
4. Switch the NAS off, write, switch it on again.
5. Leave the house, or use mobile data only: the settings say that the NAS cannot be reached, and nothing else changes.
6. If the disks go to sleep: the first sync after a night.
