# The paid server on the internet

**Not running, and not for sale yet.** In the app there is a button for it that cannot be pressed, marked *Coming soon*. This page says
what is built, how the server would be set up, and what has to be decided before anybody can pay.

## How it is meant to work

* **The host pays. Those who are invited join free**, without an account.
* The host has a **pass**: a line of text entered once in the app, in place of a server's password. It runs for a time and can be extended.
* The server passes on what is written, sealed. It cannot read it and keeps nothing.

## What is built

| | |
|---|---|
| Passes | `server/…/Passes.kt`. A file with one line for each pass: its number, until when, on or stopped, and a note such as an order number. The file holds no secret |
| The secret of a pass | Made from its number and a key only the server has (`NOTEAPP_PASS_KEY`). The app proves that it has it without sending it |
| Limits | 5 meetings at once for each pass, 2,000 on the server, 40 connections and 120 attempts a minute for each address |
| In the app | `core/…/live/ServerPass.kt` reads a pass. The button is `InternetServerRow` in `TogetherUi.kt`, and does nothing |
| Setting it up | `server/deploy`: a service for Linux and a configuration for Caddy, which looks after the certificate |

Passes and limits are tested on one computer only. The files for systemd and Caddy, and the commands below, have not been run. It has never stood on a rented server, and nobody has measured how many people one server can carry.

## Setting it up

On a rented Linux server with Java 17 or newer and [Caddy](https://caddyserver.com/docs/install), with a name such as `notes.example.org` that
leads to it. Ports 80 and 443 are open, 8474 is not.

1. Here, make the program: `./gradlew :server:installDist`. Copy `server/build/install/noteapp-server` to `/opt/noteapp-server` there.
2. Make the key, once. **Keep a copy somewhere safe: without it every pass stops working.**

   ```bash
   sudo mkdir -p /etc/noteapp
   echo "NOTEAPP_PASS_KEY=$(openssl rand -hex 32)" | sudo tee /etc/noteapp/server.env > /dev/null
   sudo chmod 600 /etc/noteapp/server.env
   ```

3. Copy `server/deploy/noteapp-server.service` to `/etc/systemd/system/` and `server/deploy/Caddyfile` to `/etc/caddy/`, with your own name in it.
4. `sudo systemctl enable --now noteapp-server` and `sudo systemctl reload caddy`.

Passes are made on the server, for 30 days here. The program must be able to read the file afterwards, so it is run as the service is:

```bash
sudo systemd-run --pipe --wait -p DynamicUser=yes -p User=noteapp-server -p StateDirectory=noteapp \
  -p EnvironmentFile=/etc/noteapp/server.env \
  /opt/noteapp-server/bin/noteapp-server pass /var/lib/noteapp/passes new 30 "order 1"
```

`list`, `show`, `stop` and `extend` in place of `new` do what they say; the program's `--help` has them all. A change counts at once, without a restart.

## To be decided before it opens

1. **Who takes the money.** Google and Apple usually ask that something used in an app is bought through their shops, and keep a share. On the web it is a
   payment service. What sells the pass then calls `pass … new`; that connection is not built.
2. **The price**, and whether it is by the month or the year.
3. **Who sells it.** Selling needs a business, tax on sales in the buyer's country, terms and a way to give money back.
4. **Data protection.** The server sees addresses and when somebody writes. Little, but it needs a privacy notice and a contract with whoever rents out the server.
5. **Where it stands**, and how much traffic a pass includes. Pictures and PDFs pass through too.
