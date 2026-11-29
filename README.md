<p align="center">
  <img src="images/notes_banner.svg" alt="Notes" width="84%" />
</p>

[![Download](https://img.shields.io/badge/Download-Latest_APK-A6E3A1?style=for-the-badge&logo=android&logoColor=1E1E2E)](https://github.com/jegly/Notes/releases/latest)
![Downloads](https://img.shields.io/github/downloads/jegly/Notes/total)
[![License](https://img.shields.io/badge/License-GPL%203.0-8BE9FD.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-13%2B-50FA7B.svg?logo=android&logoColor=white)](https://developer.android.com)

Notes is a private notes app for Android. Everything is encrypted on the device with a key
held in the phone's secure hardware, and the app has no internet permission, so nothing can
be sent anywhere.

It is a fork of [EasyNotes](https://github.com/Kin69/EasyNotes) with the cloud features
removed and the security model rebuilt.

## Install

Download the APK from the [latest release](https://github.com/jegly/Notes/releases/latest),
or add the repository to Obtainium. Requires Android 13 or newer, and a screen lock
(PIN, pattern or password) must be set on the phone.

Check the download against the hashes in [Verifying a download](#verifying-a-download)
before you install it.

## How your notes are protected

Each note is encrypted with AES-256-GCM using its own random data key. That data key is
wrapped by a master key stored in the Android Keystore, in the TEE or in StrongBox on phones
that have it. The master key is created inside the hardware and cannot be exported. Only the
32 byte data key ever goes through the secure chip, which keeps large notes fast. The data
key sits in app memory only while that note is being read or written, and is useless without
the hardware key.

The master key can only be used while the phone is unlocked.

Because the key never leaves the device, it cannot follow you to a new phone. Uninstalling
the app destroys it, and nothing can recover notes encrypted under it. If you want your notes
to survive a reinstall or a new phone, make an encrypted backup first.

| | |
|---|---|
| Note encryption | AES-256-GCM, one random data key per note |
| Key storage | Android Keystore (TEE or StrongBox), master key only |
| Unlock | Password hashed with Argon2id (64 MB, 3 iterations), or biometric |
| Auto-lock | 1, 5, 15, 30 minutes, or never |
| On lock | Decrypted note content is cleared from memory |
| Backup | Passphrase protected, Argon2id and AES-256-GCM, works on any device |
| Network | None. No `INTERNET` permission |

## Backups

The encrypted backup is protected by a passphrase you choose, not by the hardware key. That
is what lets you restore it on another phone. Keep the passphrase somewhere safe, because
there is no way to recover it. You can also export and import notes as plain text.

## Limits

Android caps a single database row at 2 MB, and Base64 makes stored notes about 1.37 times
larger. A note over roughly 1.4 MB of text, around 30,000 lines, will not load. Split very
large notes before they get there.

## What is different from EasyNotes

Removed: cloud and NextCloud sync, vault mode, donation and support links, the gallery sync
toggle, the tools section, and the home screen widget.

Changed: passwords are hashed with Argon2id instead of SHA-256, the encryption key now lives
in the Android Keystore instead of the app, and biometric unlock goes through
`BiometricPrompt`.

Added: a required device screen lock, configurable auto-lock, memory clearing on lock,
encrypted backups, plain text import and export, and autosave that skips writes when nothing
has changed.

## Building

```bash
./gradlew assembleRelease
```

The release build is unsigned. The version is taken from `-PappVersionName` and
`-PappVersionCode`.

## Verifying a download

Release APKs are signed with a hybrid scheme (APK Signature Scheme v3.2): the original app
key, an EC P-384 key and an ML-DSA-87 post-quantum key. Android 17 and newer check the
hybrid block, where the ML-DSA-87 key is the signer. Older versions check the original key.

| File | SHA-256 |
|---|---|
| `Notes-2.3.6-PQC-signed.apk` | `d20afbb6e5b773556ed745dc9a30a93d35b0879a1fbb1f51111db80b04a89254` |

Signing certificate SHA-256 (original key, for tools like
[Obtainium AppVerifier](https://github.com/ImranR98/Obtainium)):

```
98d324d4106a368c62729a0a24d9ac9a6b47f8ac4c6585348531f0ee4eb6a04c
```

| v3.2 signer | Certificate SHA-256 |
|---|---|
| ML-DSA-87 (post-quantum) | `5f99de5b3195753d4fe8ddabebd2fb27356b2109d6fbb2471fcbbdf21a9e76a6` |
| EC P-384 (classical) | `fa8f4a07e6a4f2b7dc6e5ab31fc05592b1414ab9436d1e2e39b35ce3bb2e33a2` |

To check a file, use `apksigner` from build-tools 37.0.0 on JDK 25. It prints all three keys.

```bash
sha256sum Notes-2.3.6-PQC-signed.apk
apksigner verify --print-certs Notes-2.3.6-PQC-signed.apk | grep SHA-256
```

## Credits

Fork of [EasyNotes by Kin69](https://github.com/Kin69/EasyNotes). The changes here are not
sent upstream, because the goals differ too much.
