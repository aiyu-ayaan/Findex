<img src="development/docs/brand/app-icon.svg" alt="Findex logo" width="72" />

# Findex

[![Last commit](https://badgen.net/github/last-commit/aiyu-ayaan/Findex)](https://github.com/aiyu-ayaan/Findex/commits/master)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)
[![Release](https://badgen.net/github/release/aiyu-ayaan/Findex)](https://github.com/aiyu-ayaan/Findex/releases)
![Downloads](https://img.shields.io/github/downloads/aiyu-ayaan/Findex/total?label=downloads&color=brightgreen)

![Kotlin](https://img.shields.io/badge/language-Kotlin-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)
![Material 3 Expressive](https://img.shields.io/badge/design-Material%203%20Expressive-0D9488?logo=materialdesign&logoColor=white)
![Min SDK](https://img.shields.io/badge/minSdk-26-3DDC84?logo=android&logoColor=white)

<p>
  <a href="https://github.com/aiyu-ayaan/Findex/releases/latest"><img src="https://img.shields.io/badge/Download-latest%20APK-1E6A62?style=for-the-badge&logo=android&logoColor=white" alt="Download the latest APK" height="40" /></a>
  &nbsp;
  <a href="https://aiyu-ayaan.github.io/Findex/"><img src="https://img.shields.io/badge/Website-Findex-A9F0E5?style=for-the-badge&logoColor=065C54" alt="Findex website" height="40" /></a>
</p>

A modern, native Android file explorer built with **Jetpack Compose** and **Material 3 Expressive** design. Findex combines fluid motion, expressive shape morphing, multi-tab multitasking, deep storage analytics, an encrypted vault, network storage (SMB, WebDAV, FTP, SFTP), and powerful archive utilities into a fast, privacy-respecting file manager. It can also share your phone's files with a computer's browser over Wi-Fi.

---

## 🔗 Findex ecosystem — ❌ Removed

> **Status: removed.** Findex Link (the **Computers** tab, pairing with [Findex for desktop](https://github.com/aiyu-ayaan/Findex-Rust), *Send to computer*, and the phone-side link server) was removed from the Android app. Paired computers are deleted on update. To reach a PC, add it as an SMB, WebDAV, FTP or SFTP share, or use **Share this phone** from the PC's browser.

---

## 🎬 Intro video

<p align="center">
  <a href="intro-video.mp4"><img src="intro-video.gif" width="30%" alt="Findex intro video (click for the full MP4)" /></a>
</p>

---

## 📸 Screenshots

<p align="center">
  <img src="screenshots/home.png" width="30%" alt="Findex Home Screen" />
  &nbsp;&nbsp;
  <img src="screenshots/drawer.png" width="30%" alt="Findex Push Drawer" />
  &nbsp;&nbsp;
  <img src="screenshots/explorer.png" width="30%" alt="Findex Explorer" />
</p>

<p align="center">
  <img src="screenshots/selection.png" width="30%" alt="Multi-Selection & Floating Toolbar" />
  &nbsp;&nbsp;
  <img src="screenshots/analyzer.png" width="30%" alt="Storage Analyzer" />
  &nbsp;&nbsp;
  <img src="screenshots/photos.png" width="30%" alt="Media Categories" />
</p>

<p align="center">
  <img src="screenshots/sync.png" width="30%" alt="Folder sync" />
  &nbsp;&nbsp;
  <img src="screenshots/sync-rules.png" width="30%" alt="Folder sync rules: direction and conflicts" />
  &nbsp;&nbsp;
  <img src="screenshots/cleaner.png" width="30%" alt="Cleaner hub" />
</p>

---

## ✨ Features

### Explore & organize
- **Explorer**: list/grid, sort and filter (type, size, date modified, date added, extension), hidden files, thumbnails for images, video, PDF, APK and audio art, **New File** creation, a **Home** button next to the path bar, predictive back and shared-axis motion.
- **Multi-tab multitasking**: open many folders at once, copy/cut/paste across tabs through one clipboard, tabs restored on cold start. Can be turned off in Settings.
- **Dual pane**: two folders side by side (stacked on phones). Copy, move and delete across panes. **Folder compare** marks only-here, newer, older, different and same, and can select what the other pane is missing.
- **Selection like Google Photos**: long-press, swipe to range-select, or tap items after the first. Floating toolbar for copy, cut, compress, delete, share.
- **Drag and drop** selected files to a folder, a tab, the other pane or another app.
- **Name conflicts**: merge, replace, keep both or skip when a copied or moved file already exists.
- **Your Home**: folder shortcuts on the storage card; choose and reorder the categories and quick tools.
- **Global search** over the MediaStore index, optionally **inside text, Office and PDF files**, **recent files and folders**, **favorites and colored tags**, shortcuts, recent changes.
- **Batch rename** with preview and conflict checks.
- **Recycle Bin**: per-volume `.FindexTrash`, undo, 30-day purge, and an optional **Delete permanently by default** switch in **Settings → Files**.

### Storage tools
- **Storage analyzer**: circular gauge, category breakdown (Photos, Videos, Audio, Documents, Archives; apps and size per app with usage access), growth history.
- **Large file finder** (files and folders) and **duplicate finder** (staged hashing, keep-one guard), which also finds **similar photos** and burst shots.
- **Storage Cleaner**: junk, obsolete APKs, cache artifacts, empty folder trees and empty files.
- **App Cleaner**: leftover folders of uninstalled apps in `Android/media`, `data`, `obb`, plus reachable app caches.
- **Social media cleaners**: WhatsApp, Telegram and Instagram media by type; WhatsApp also sent or received.
- **Review before cleaning**: open any group, preview files and untick the ones to keep.
- **Image compression** in batch.

### Archives
- Create ZIP (AES-256 password), 7z, TAR, TAR.GZ.
- Extract ZIP, 7z, RAR/RAR5, TAR, TAR.XZ/BZ2.
- Browse an archive and open single entries without full extraction.
- 16 KB page-size compliant native binaries for Android 15+.

### Network & sharing
- **Network storage**: SMB, WebDAV, FTP, SFTP. Shares open as normal Explorer tabs, with live status, thumbnails and video streaming, plus a built-in **How to connect** guide. Passwords are Keystore-encrypted, or session-only.
- **Nearby SMB servers**: the add-server sheet lists SMB servers found on your Wi-Fi (mDNS plus a port 445 scan of your subnet). Tap one to fill the form.
- **Folder sync**: pair a phone folder with a folder on an SMB share. Two-way, phone → server or server → phone. Conflict rules: newer wins, phone wins, server wins, keep both, or skip. Optional mirrored deletions (phone files go to the Recycle Bin, server files to `.findex-deleted`), hidden-file and glob filters, and a schedule (manual, 6 h, daily, weekly) on Wi-Fi and while charging if you like. Runs through WorkManager; *Sync with network* on any folder starts one.
- ~~**Computers (Findex Link)**: pair with Findex for desktop, browse each other, send files and text.~~ **❌ Removed**; see [Findex ecosystem](#-findex-ecosystem--removed).
- **Share this phone**: local web server with address and random 6-digit PIN. Browse, preview, download, upload, rename and delete from a computer's browser. Access presets (View / Download / Full) apply live. Stops itself after an idle timeout. Plain HTTP: trusted networks only.

### Privacy & viewers
- **Usage statistics and feedback**: Findex has no ads. It sends which screens and features are used to [Dwell](https://github.com/aiyu-ayaan/Dwell) on the developer's own server, under a random ID, with the app version and an approximate city that the server works out from the connection. The number of visits, screens and basic device facts also go to Google's Firebase Analytics, without an advertising ID. File names, paths, contents and server addresses are never sent. It is on by default; turn it off in **Settings → Analytics & feedback**. Crash reports go to Firebase Crashlytics, also with statistics off. Feedback you write there goes to the developer's server, also with statistics off, together with your Android version, phone model, processor type, memory, free storage and app language, and the app still asks that server for remote settings under a random install ID.
- **Encrypted Vault**: password and biometric unlock, encrypted at rest, locks when the app leaves the screen.
- **Audio and video**: background playback with a **persistent in-app mini player** and media notification, resume where you stopped, playlists, video speed, 10-second skips, and **landscape-adaptive video controls** on phones.
- **Built-in viewers**: image/video gallery, text/code (with chunked viewing for large files, line wrap, and safe edit limits), PDF, a reading view for Word, Excel and PowerPoint (DOC, DOCX, XLS, XLSX, PPT, PPTX; text, tables and pictures, charts as tables, no page layout), CSV and Markdown, plus a file hash calculator and media metadata inspector.

### Platform & design
- **Material 3 Expressive**: dynamic color, shape morphing (`Cookie`, `Scallop`, `Clover`, `Pill`), wavy progress, push drawer with spring physics.
- **Foreground operation queue**: copy, move, compress, extract, delete and clean run in `FileOperationForegroundService`, cancellable, with notification progress.
- **Adaptive tablet layout**: navigation rail, permanent drawer, list-detail with inspector pane.
- **Multi-language**: 27 languages with an in-app language picker in **Settings → Language**, backed by Android 13+ per-app `LocaleManager` and a `SharedPreferences` + context-wrap fallback on Android 8–12.
- **In-app updates**: daily background check, release notes, Updates screen.

---

## 🧭 How it works

### Modules

```mermaid
graph TD
    app[":app<br/>FindexApp · MainActivity"] --> ui[":ui<br/>Compose screens · ViewModels · strings.xml"]
    ui --> core[":core<br/>repositories · Room · DataStore · operations · network · share server"]
    bp[":baselineprofile<br/>profile generation, not shipped"] -. measures .-> app
```

### Long file operations

```mermaid
sequenceDiagram
    actor User
    participant VM as ViewModel
    participant Mgr as OperationManager
    participant FGS as ForegroundService
    participant Exec as FileOperationExecutor
    User->>VM: Copy / Move / Delete / Compress / Extract / Clean
    VM->>Mgr: enqueue(operation)
    Mgr->>FGS: startForegroundService
    loop until queue empty
        FGS->>Mgr: poll()
        FGS->>Exec: execute (IO dispatcher)
        Exec-->>FGS: progress
        FGS-->>VM: progress banner + result snackbar
    end
```

### Storage sources

```mermaid
graph LR
    Explorer --> Local[Internal / SD card]
    Explorer --> Net[Network drive]
    Net --> SMB & WebDAV & FTP & SFTP
    Explorer --> Vault[(Encrypted Vault)]
    Browser[Computer browser] -- LAN + PIN --> Share[Share this phone server] --> Explorer
```

More diagrams: [ARCHITECTURE.md](development/docs/ARCHITECTURE.md).

---

## 🏗️ Architecture

Findex follows Clean Architecture principles with decoupled Gradle modules:

```
├── app/    # Application entry point, Hilt Android App, MainActivity, Permissions
├── core/   # File engines, Room DB (SQLite), DataStore, network clients, share server, Foreground Services, Repositories
├── ui/     # Jetpack Compose UI, Material 3 Expressive Theme, ViewModels, centralized strings.xml
└── baselineprofile/  # Baseline + startup profile generation (not shipped)
```

| Module | Responsibility | Localization Rule |
| :--- | :--- | :--- |
| `:app` | App manifest, Hilt injection root, application lifecycle | No strings (merges from `:ui`; generates `localeConfig` for all 27 locales) |
| `:core` | Storage engines, SQLite Room DB, background operations | No strings (`AppLocale` handles per-app locale; delegates via `OperationStrings`) |
| `:ui` | Compose screens, expressive components, navigation | **Single source of truth**: `ui/src/main/res/values/strings.xml` + 26 `values-*` translations |

---

## 🚀 Getting Started

### Prerequisites

- Android SDK with platform 37 (compileSdk 37); runs on Android 8.0+ (minSdk 26)
- Java 17+ (or OpenJDK 17)
- Connected Android device or running emulator

### Build & Run

Use the included helper script `run.sh` to build, install, and launch the application directly:

```bash
# Build, install, and launch Findex on your connected device/emulator
./run.sh

# Build, launch, and follow logcat output
./run.sh --logs

# Clean build and launch
./run.sh --clean --logs
```

### Building Release APK

To build an optimized, R8-minified release APK:

```bash
./build-release.sh
```

---

## 🖥️ Emulator Display & DPI Resolution

If your emulator was previously toggled to a tablet resolution or has custom window manager overrides, you may notice black bars or tablet desktop layout on a mobile emulator.

You can instantly restore your emulator to its native physical resolution and density:

```bash
# Option 1: Using run.sh
./run.sh --reset-display

# Option 2: Using adb directly
adb shell wm size reset
adb shell wm density reset
```

> **Note**: `./run.sh` automatically checks for active display overrides and resets them to the device's physical defaults.

---

## 📄 License

This project is licensed under the **Apache License 2.0**, Copyright 2026 **Ayaan**. See [LICENSE](LICENSE) for details.
