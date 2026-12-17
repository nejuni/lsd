<p align="center">
  <img src="icon.png" alt="lsd" width="120">
</p>

<h1 align="center">lsd</h1>

<p align="center">A small, quiet, open-source dual-pane file manager for Android with a built-in video player.</p>

---

## About

lsd shows two folders side by side so you can move things between them quickly. It is inspired by mt-manager, but open source and free of ads.

It uses a Liquid Glass design with **Pure Liquid** (OLED dark) as the default, plus **Pure Liquid Light** and 21 more themes. It runs on arm64 and armv7 phones and supports Android's 16 KB page size.

## Screenshots

<p align="center">
  <img src="screenshots/main.jpg" width="30%" alt="Dual-pane view">
  <img src="screenshots/menu.jpg" width="30%" alt="File actions">
  <img src="screenshots/properties.jpg" width="30%" alt="File information">
</p>
<p align="center">
  <img src="screenshots/drawer.jpg" width="30%" alt="Storage menu">
  <img src="screenshots/appearance.jpg" width="30%" alt="Appearance settings">
  <img src="screenshots/settings.jpg" width="30%" alt="File manager settings">
</p>

## Features

- Two panes at once. Copy or cut from one into the other, with progress shown in the app and in a notification
- Delete, rename, create, search and sort
- Open, extract and create ZIP and TAR archives
- Text and code editor with syntax colors, find and replace, and line numbers
- Built-in mpv player for video, audio and online streams, with chapters and gestures
- "Open with" lsd on a video (for example Enter / Ctrl+O in yazi) plays it straight in the built-in player
- Thumbnails for images, videos and APK icons, with one-tap APK install
- Browse Root (`/`), Shizuku (`Android/data`, `/data`, `/system`), private Termux folder, SD cards and USB drives
- Receive files shared from other apps
- File information with POSIX permissions (`chmod`), owner/group and MD5, SHA-1 and SHA-256 checksums
- 23 themes, adjustable glass effect, and an option to turn off animations to save battery

## Basics

| Action | Result |
| --- | --- |
| Swipe left on a file | Show file information |
| Swipe right on a file | Menu: Cut, Copy, Add to, Rename, Delete |
| Long-press | Select many items |

Files always go to the folder in the other pane, so open the target folder there first. The **Mirror** button makes the other pane jump to your current folder.

The bottom dock has **Stream**, **Places**, **Mirror**, **Up**, and a **+** button to create files or folders.

## Termux folder

Termux keeps its files private, so lsd asks for permission once.

1. Open the menu at the top left and choose **Termux private folder (connect)**.
2. Pick the Termux home folder and tap **Use this folder**.

After that it opens in one tap. Previews, ZIP and TAR extraction, thumbnails and media playback do not work inside Termux. Copy those files to shared storage first.

## Good to know

- Delete is permanent. There is no trash.
- It cannot create compressed TAR files such as `.tar.gz`.
- The internet permission is only used to stream links in the player.
- Hidden files are shown by default. You can turn this off in Settings.

## Build

The easiest way is GitHub Actions.

1. Push the project to GitHub and keep the `.github` and `buildscripts` folders.
2. Push to `main`, or run **Build & Release lsd APKs** from the Actions tab.
3. Download the `arm64-v8a`, `armeabi-v7a` or `universal` APK.
4. For signed releases, push a tag like `v1.0.0` and add the secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.

Requirements: JDK 17, Gradle 9.8.0, Android SDK 36, minSdk 30. Building locally also needs the mpv native libraries, which the build scripts create on Linux or macOS.

## Credits

- Playback uses the [mpv-android](https://github.com/mpv-android/mpv-android) JNI bridge.
- Licensed under GPL-3.0. See [LICENSE](LICENSE).

