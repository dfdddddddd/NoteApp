# Writing in one note together

Two or more people write in the same note and see each other's lines as they are drawn. They meet on **your own server**:
a computer of yours that passes on what they write. There is no NoteApp server and no account.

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

## Meeting from different places

The address `192.168.…` only works in one network, at home or at school. School and café networks often keep devices
from reaching each other; a phone's hotspot does not. From further away you need one of these:

* **A private network of your own** such as WireGuard or Tailscale on every device. Use the server's address in it. This
  is what I would do.
* **A server on the internet** with a name and a certificate: a web server such as Caddy passes `wss://notes.example.org`
  on to port 8474. Enter `https://notes.example.org` as the address.

Opening port 8474 of your router to the internet works too, but anyone can then knock on it.

## Who can see what

* The note's changes, pictures and names are **sealed on your device** (AES-256-GCM) with a key made from the invitation,
  and opened on the other's. The server, and whoever listens in on the network, sees that somebody writes and how much, not what.
* **Whoever has the invitation can read and change the note** for as long as somebody shares it. There is no way to take it
  back from one person: choose *Stop writing together*, start again and send the others the new one.
* The server's password only decides who may begin a meeting there. It is never sent, and a wrong one costs a second.
* The server keeps nothing. When the last one leaves, it knows nothing any more.
* A **locked** note cannot be written together. Locking one ends it.
