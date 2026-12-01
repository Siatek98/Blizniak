# Bliźniak

[![CI](https://github.com/Siatek98/Blizniak/actions/workflows/ci.yml/badge.svg)](https://github.com/Siatek98/Blizniak/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

[Wersja polska](README.pl.md)

Bliźniak is a two-pane Android file manager for moving files between a phone or tablet and a computer over SFTP.
It knows several addresses of the same computer and uses the one that answers, so the same panel works on home
Wi-Fi and over WireGuard. The computer only needs an SSH server. The interface is in Polish.

## Architecture

```mermaid
flowchart LR
    UI[Compose UI<br/>two panes, drag and drop] --> VM[ExplorerVm]
    VM --> FS{{FileSource}}
    VM --> T[Transfers<br/>foreground service]
    T --> E[Engine<br/>conflicts, merge, move]
    E --> FS
    FS --> L[LocalSource<br/>phone and SD card]
    FS --> U[UriSource<br/>files shared by apps]
    FS --> R[SftpSource]
    R --> C[SshConn<br/>host order, host key check]
    C -->|LAN, then VPN| S[(sshd)]
    K[Android Keystore] -. encrypts .-> C
```

## Features

- Two panes in landscape; one pane with source tabs in portrait.
- Drag and drop between panes, into folders and onto tabs.
- Background transfers with progress, speed and cancellation. Conflicts: overwrite, skip or keep both.
- Folder merge, preserved modification times, and removal of partial files after a failed write.
- Copies within the computer run there (`cp -a`) instead of passing through the phone.
- Live refresh: `FileObserver` on the phone, polling every 2.5 s over SFTP.
- Image viewer, thumbnails and a text editor for local and remote files.
- Accepts files shared from other apps.

## Security model

- The server key fingerprint is remembered on first connection and checked before credentials are sent.
  A changed key stops the connection. The first connection is trusted, so make it on a network you trust.
- Passwords and private keys are encrypted with an AES-GCM key held in Android Keystore.
- The app can create its own ECDSA key and add it to `authorized_keys`. The password can then be removed.
- Remote paths are quoted before they reach a shell.
- The app needs the "All files access" permission.
- Release builds are signed with the debug key and meant for sideloading.

## Quick Start

Requires JDK 17, Android SDK 34 and Gradle 8.9.

```bash
cp secrets.properties.example secrets.properties   # optional defaults for the connection form
gradle assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

```properties
blizniak.hosts=192.168.1.10, 10.0.0.1
blizniak.user=<ssh user>
```

On first start grant file access, open the menu, add a computer, choose **Testuj** and then
**Zainstaluj klucz telefonu**. Values from `secrets.properties` are compiled into the APK, so do not publish
a build that contains your own.

## Tests

```bash
gradle testDebugUnitTest lintDebug
```

The transfer engine is tested on real files. The SFTP connection is not covered by automated tests.

## Screenshots

Add to `docs/screenshots/` and link here, with addresses and usernames hidden:

1. `landscape.png`: both panes on a tablet, phone and computer.
2. `transfer.png`: a transfer with progress.
3. `portrait.png`: one pane with source tabs on a phone.

## License

[MIT](LICENSE)
