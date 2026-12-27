# The AI helper

It sums up and explains notes, makes practice questions, writes them out neatly, answers a question about them, reads
handwritten maths and turns a word problem into equations. **It is off until you set it up**, and it is a language model of
your choice: one on your own computer, Claude, or any other provider you have a key to. NoteApp has no service of its own in between.

Checking your maths, hints and worked solutions need none of this. They are worked out on the device.

## What leaves the device

Nothing until you press a button. The sheet shows the picture or the text that would be sent, and where to. A locked note
cannot be asked about at all. The address and the keys stay on the device: they are not synced and in no backup.

An answer is only shown. It gets into the note when you press *Put into the note*, and *Undo* takes it out again.

## With your own computer

What you ask about goes from the tablet to your computer and no further. You need a program that runs language models there.

**The app explains all of it, with pictures:** the **?** next to *My own computer* in *Settings, AI helper*. It goes step by step for
Ollama, LM Studio and OpenClaw, on Windows, Linux and macOS, with Tailscale, so that it works away from home too, and says what
to look at if it does not.

Below are the same steps in short. Those for the home network only are for [Ollama](https://ollama.com); llama.cpp and others that offer the
same interface work too.

### At home only, with Ollama

1. Install Ollama. On Windows with its installer from ollama.com. On Kali Linux:

   ```bash
   curl -fsSL https://ollama.com/install.sh | sh
   ```

2. Fetch a model. It has to be one that **can look at pictures**, as handwriting is sent as a picture. Ollama's library marks
   them with *vision*. For example:

   ```bash
   ollama pull qwen2.5vl:7b
   ```

   That one wants a graphics card with about 8 GB. The larger the model, the better it reads handwriting.

3. Let the tablet reach it. By itself Ollama only listens to the computer it runs on.

   *Kali Linux:* this opens a file.

   ```bash
   sudo systemctl edit ollama
   ```

   Put these lines in it, and save:

   ```
   [Service]
   Environment="OLLAMA_HOST=0.0.0.0"
   ```

   ```bash
   sudo systemctl restart ollama
   ```

   *Windows:* right-click Ollama next to the clock and quit it. Search for *environment variables* in the Start menu, add a new
   one for your account called `OLLAMA_HOST` with the value `0.0.0.0`, and start Ollama again. When Windows asks, allow it for
   **private** networks only.

   Whoever is in the same network can then ask it too: Ollama has no password. Do not do this in a network of strangers.

4. In NoteApp: *Settings, AI helper, My own computer*. Enter the computer's address, such as `192.168.1.20`, and press
   *Connect and find models*. Choose the model you fetched.

`ip addr` on Linux and `ipconfig` on Windows show the address. A program on another port is written `192.168.1.20:1234`
(1234 is LM Studio's). If you run NoteApp on that same computer, the address is `localhost`, and step 3 is not needed.

### Anywhere, with Tailscale

[Tailscale](https://tailscale.com) joins your own devices by an encrypted line. Install it on the computer and on the tablet, and sign in on both with
the same account. The computer then has an address that begins with `100.` and stays the same. No port has to be opened in the router,
and none should be.

| Program | What to switch on | Address in NoteApp | Key |
|---|---|---|---|
| Ollama | `OLLAMA_HOST`, as in step 3 above | `100.x.y.z` | none |
| LM Studio | *Developer*: the server, and in *Server Settings* *Serve on Local Network* and *Require Authentication* | `100.x.y.z:1234` | *Manage Tokens*, *Create Token* |
| OpenClaw | the lines below | `https://….ts.net`, as `tailscale serve status` shows it | `openclaw gateway auth-token --show` |

```bash
openclaw config set gateway.http.endpoints.chatCompletions.enabled true
```

```bash
openclaw config set gateway.bind loopback
```

```bash
openclaw config set gateway.tailscale.mode serve
```

```bash
openclaw gateway restart
```

On Linux `sudo tailscale set --operator=$USER` comes first. In OpenClaw choose the model `openclaw/default`.
**The key of OpenClaw is the key to everything it can do on your computer**, and it reads what you send: text in a note that somebody
else wrote could try to make it do something. For notes alone Ollama or LM Studio is the safer choice.

## With Claude

1. Make a key at [platform.claude.com](https://platform.claude.com). Each question costs a little, paid to Anthropic.
2. *Settings, AI helper, Claude*. Enter the key and press *Connect and find models*. Choose one; the newest comes first.

What you ask about is then sent to Anthropic, over an encrypted connection.

## With another provider

*Settings, AI helper, Add a provider*. You can add as many as you like and switch between them. Each keeps its own key and its own model.

- **From the list** (OpenAI, Google Gemini, OpenRouter, Mistral, Groq, xAI): only the key is missing. Enter it, press
  *Connect and find models* and choose one.
- **Another one**, such as a service that resells several models: take three things from its instructions.
  1. *The address of the API*, often called base URL, such as `https://api.example.com/v1`. With or without `/v1` or the rest is the same.
     It has to start with `https`, as your key is sent there.
  2. *The way it is asked:* **OpenAI** when its instructions mention `/chat/completions`, **Claude** when they mention `/v1/messages` or
     `ANTHROPIC_BASE_URL`. Many offer both, also for Claude's models.
  3. *The key* it gave you. A key of one provider does not work with another.

If it has no list of models to be asked for, type the model's name as the provider writes it. For handwriting the model has to be able to
see pictures. What you ask about goes to that provider, and from there possibly to whoever runs the model: choose one you trust with it.

## Using it

- **A page:** the menu of the note, *AI helper…*. In a note without pages it is what you see on the screen.
- **A part of it:** select it with the lasso, then ⋮ and *AI helper…*.
- **The whole note:** in the same sheet, *The text of the whole note*. That is what is typed, and the handwriting that has been
  read. It needs no model that can see.
- **A word problem:** *Solve a word problem*. The model only turns the words into equations. The app solves them itself and
  shows each step. Check that the equations fit the problem: nobody else can.
- **Handwritten maths the app reads wrongly:** select it, *Read maths*, *Read with AI*. Checking, hints and solving then work with
  that reading.

A language model can be wrong and sound sure of it.
