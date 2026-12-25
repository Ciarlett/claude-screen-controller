<p align="center"><img src="docs/copertina.svg" alt="Claude Screen Controller: Claude finds the way home in the phone's maps app, one step at a time" width="100%"></p>

<p align="center"><a href="https://ciarlett.github.io/claude-screen-controller/"><b>Website</b></a> · <a href="https://github.com/Ciarlett/claude-screen-controller/releases"><b>Download</b></a> · <a href="README.md">Italiano</a></p>

An Android app that lets Claude use your phone: it reads the screen, taps, types and opens apps. The MCP server runs inside the phone, and only works while you have it switched on. The app itself is in Italian.

> [!NOTE]
> Independent personal project. Not made, endorsed or sponsored by Anthropic. "Claude" is a trademark of Anthropic.

**Website and download: [ciarlett.github.io/claude-screen-controller](https://ciarlett.github.io/claude-screen-controller/)**

> [!WARNING]
> This gives an AI broad control of your phone. It is experimental and has been tested on a single device. Claude can make mistakes, and text on screen can try to trick it.

![Main screen, approval by number, and permissions](docs/schermate.svg)

## Getting started

1. Install the APK from the [releases](https://github.com/Ciarlett/claude-screen-controller/releases). You need Android 11 or later on a 64-bit (arm64) phone.
2. Tap **Accendi** (turn on) and complete the items listed under "Da completare".
3. Tap **Copia indirizzo** (copy address) and add it on claude.ai as a custom connector.
4. Approve in the app only if the number matches the one on the page Claude opened.

The default address changes when the app closes or the phone restarts. For a fixed one, choose **Fisso** under **Indirizzo** and paste a free ngrok key.

## How it works

![Claude goes through the tunnel, the phone asks for your approval and then acts](docs/flusso.en.svg)

## Safety

- Every login must be approved by hand in the app and can be revoked.
- **Spegni** (turn off) is always in the notifications and stops everything at once.
- Banking, payment and password apps recognised by name are blocked. The list is not complete, so check it.
- Password fields are hidden. One-time codes are masked in text, **not in screenshots**.
- SMS, calls and overwriting files ask for confirmation on the phone. Messages sent by tapping inside other apps, such as WhatsApp, **do not**.
- What Claude reads goes to Claude through a Cloudflare or ngrok tunnel.

## Building

You need Android SDK 35 with the NDK, JDK 17, Go and Gradle 8.14.

```bash
ANDROID_NDK_HOME=/path/to/ndk bash scripts/prepara.sh   # builds the tunnels, downloads the font
gradle :app:assembleDebug
```

## License

Copyright © 2026 Ciarlett.

Free software under the [GNU Affero General Public License v3.0](LICENSE) (`AGPL-3.0-only`), with no warranty. If you distribute it, modified or not, you must also provide the source code under the same license. If you modify it and others use it over a network, you must offer them the source too. Version 2.1 and code published before 25 December 2026 also remain available under the MIT license they were released with.

Bundled third-party software keeps its own [licenses](app/src/main/assets/licenze.txt); the libraries inside the two tunnels are listed in [part 1](app/src/main/assets/licenze-terzi-1.txt) and [part 2](app/src/main/assets/licenze-terzi-2.txt).
