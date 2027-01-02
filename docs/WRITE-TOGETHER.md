# Writing in one note together

Two or more people write in the same note and see each other's lines as they are drawn. They meet **on the tablet or phone of
one of them**, or on **your own server**: a computer of yours that passes on what they write. There is no NoteApp server and no account.

## Without a computer: one device hosts

For Android tablets and phones, iPads and iPhones, and computers with Windows or Linux. Everyone has to be on the same Wi-Fi, or on the hotspot of one of the devices. No internet is needed.

1. One opens the note, and in its menu *Write together…*. Enter your name and press *Host on this device*. A QR code appears.
2. The others open the menu of their library, *Join with an invitation*, and *Scan the QR code*. The note comes to them and opens.
   An iPad reads the code with its Camera app. A computer has *Copy invitation*, as below.

* **On a computer,** keep the note open in NoteApp's window; the window may be behind others. If Windows asks whether NoteApp may be reached
  from the network, allow it for private networks, or nobody gets in.
* **Keep NoteApp on the screen of the tablet or phone that hosts.** An iPad stops it as soon as you leave the app. While the note is open there the screen stays on. If you leave the app, the
  others are cut off after a moment, and are back by themselves when you are.
* *Stop hosting* ends it. Everyone keeps the whole note and can write on. Next time, *Host again*, or somebody else hosts: whoever has
  the note can. If the address has changed, the others scan the new code once. It stays the same note.
* If the others cannot get there and more than one address is offered, choose the other one. School and café Wi-Fi often keep
  devices from reaching each other; a hotspot does not.
* The first scan on a device needs the internet, because Google Play services fetch their reader for it. Do one at home.

## Remembered devices

Two devices that have met once can invite each other by name, with no code. They are in *Settings, Sync, Remembered devices*.

* **To pair two devices**, press *Add a device* on one and scan the code with the other (*Join with an invitation*). Scanning the QR code
  of a note does the same on the way, unless *Remember the devices I write with* is off.
* **No camera?** *Show a code to type* gives twelve letters, for five minutes and one use. They are typed where an invitation is pasted.
* **To invite**, open *Write together…* in the note and press *Invite* beside the name. The other device asks first; nothing opens without
  a yes. NoteApp has to be open on both, on the same network. If the other one is not there yet, it is asked as soon as it is.
* Being remembered lets nobody see a note. *Forget* takes the device off both lists, and only a new code brings it back.

### Looking through each other's notes

* The owner chooses, for each remembered device, what it may do with their notes: *Nothing* (as it begins), *Read*, or *Read and edit*.
* The other device then has *Notes of …* in the menu of its library. NoteApp has to be on the owner's screen meanwhile.
* While somebody looks, the owner's library shows it, and a tap says who it is and which note they have open. *Stop* ends it at once.
* In a note's menu, *Editing from other devices…* says who may edit that note: *Nobody*, *Chosen devices* or *All* (as it begins). The stricter
  of the two settings counts, and it is the owner's device that sees to it. It stops editing, not reading.
* Those you **invite** into a note can edit it whatever that setting says; the app reminds you. Your own devices that sync are not affected.
* **Locked notes are never shown**, not even by name.
* **Nothing stays on the other device** once the note is closed there, except changes that have not reached the owner. They are sent as soon as
  both are there again, or can be discarded. Whoever may read can of course copy what they see. *Forget* discards such changes too.

## The computer that is the server

Any computer that stays on while you write. There are two ways, and they do the same.

**With the NoteApp app on Windows or Linux.** *Settings, Sync, This computer is the server.* It shows the address and the
password. It is on whenever NoteApp runs. Windows asks once whether NoteApp may be reached from the network: allow it for
private networks.

**With the small server program**, for example on Kali Linux or a Raspberry Pi. It needs Java 17 or newer.

```bash
sudo apt install openjdk-21-jre-headless
```

In the folder with the source code, once:

```bash
./gradlew :server:installDist
```

Then, whenever you want it:

```bash
NOTEAPP_PASSWORD='choose your own' server/build/install/noteapp-server/bin/noteapp-server
```

It says which address to enter in the app. Without `NOTEAPP_PASSWORD` it makes up a password and shows it. `--port 9000`
listens somewhere else than 8474; the address in the app is then `192.168.1.20:9000`. The folder
`server/build/install/noteapp-server` can be copied to any other computer with Java.

## The people who write

1. One opens the note, and in its menu *Write together…*. Enter the server's address, its password and your name, and
   press *Start*.
2. *Copy invitation*, and send it to the others in any way you like.
3. The others open the menu of their library, *Join with an invitation*, and paste it. The note comes to them and opens.

From then on they meet by themselves whenever they have the note open, until somebody chooses *Stop writing together* for
themselves. What was written without the others is caught up on when they meet again. Everyone keeps the whole note.

## Trying it between two devices

1. Both devices on the same Wi-Fi, the new version on both. Host a note on one and scan the code with the other.
2. Write on both at once. Lines should appear on the other as soon as they are finished.
3. Put in a large photo. It should arrive a little after its frame.
4. On the guest, switch Wi-Fi off, write something, and switch it on again. Both should soon have everything.
5. On the host, go to another app for half a minute and come back. The guest should be there again within a minute.
6. Stop hosting, write on both, and host on the *other* device. After a scan both should have everything.
7. The same once more on a hotspot, with the Wi-Fi off, and once at school.
8. Close the note on both. In *Settings, Sync*, each should have the other under *Remembered devices*. Invite it by name into another note.
9. *Forget* it, and pair again with *Show a code to type*.
10. On one, set the other to *Read*. There, open *Notes of …* in the menu of the library, and a note. The owner should see who is looking
    and at what; writing should not be possible.
11. Set it to *Read and edit* and write on both. Then set *Editing from other devices…* of that note to *Nobody*: the other one should
    say so, and only be able to read.
12. While editing, switch Wi-Fi off on the visitor, write a line, close the note, and switch Wi-Fi on. The owner should soon have the line.
13. Let two devices write together for an hour, and note how much battery the host has used.

## Meeting from different places

The address `192.168.…` only works in one network, at home or at school. School and café networks often keep devices
from reaching each other; a phone's hotspot does not. From further away you need one of these:

* **A private network of your own** such as WireGuard or Tailscale on every device. Use the server's address in it. This
  is what I would do.
* **Later, NoteApp's own server**, a paid service. Its button says *Coming soon*: see [what is built](INTERNET-SERVER.md).
* **A server on the internet** with a name and a certificate: a web server such as Caddy passes `wss://notes.example.org`
  on to port 8474. Enter `https://notes.example.org` as the address.

Opening port 8474 of your router to the internet works too, but anyone can then knock on it.

## Who can see what

* The note's changes, pictures and names are **sealed on your device** (AES-256-GCM) with a key made from the invitation,
  and opened on the other's. The server, and whoever listens in on the network, sees that somebody writes and how much, not what.
* **Whoever has the invitation can read and change the note** for as long as somebody shares it. There is no way to take it
  back from one person: choose *Stop writing together*, start again and send the others the new one.
* The server's password only decides who may begin a meeting there. It is never sent, and a wrong one costs a second. The app keeps one
  for each server. A device that hosts makes one up each time, so nobody else can use it for meetings of their own.
* The server keeps nothing. When the last one leaves, it knows nothing any more.
* A **locked** note cannot be written together. Locking one ends it.
