# lsd

**A small, quiet file manager for Android, with two folders side by side and a video player built in.**

lsd comes in 21 colour themes (Gruvbox dark by default) and has no ads. It is written in Kotlin
(package `com.nejuni.lsd`, by [nejuni](mailto:ume@aster.cx)), runs on arm64 and armv7, and is ready for Android's 16 KB page size.

> Open two folders. Move things between them. That's the whole idea.

---

## ✦ What it does

- Shows **two folders at once** (tap a pane to make it the active one)
- **Copy / Cut** from one pane into the other, with a themed progress bar inside the app and a notification
- Delete, rename, create files and folders, search, sort
- Look inside **ZIP and TAR** files, extract them, or make new ones
- Open text and code files in a small **editor** with syntax colours
- Play **video, audio and streams** in the built-in MPV player
- Receive files shared from other apps
- Show thumbnails for images, videos and APK icons, and install an APK with one tap
- Browse **Termux's private folder**, SD cards and USB drives
- Show hidden files by default

**What it doesn't do:** it can't make compressed TARs such as `.tar.gz`. The internet permission is only there
for streaming links in the player.

---

## ✦ Getting around

### Swipes

| Gesture | What happens |
| --- | --- |
| **Swipe left** on a file or folder | Opens its **File information** straight away |
| **Swipe right** (a short swipe is enough) | Opens the menu: Cut, Copy, Add to, Rename, Delete, File information |
| **Long-press** | Starts selecting several items |

- ZIP and TAR files also get **Extract to** in the right-swipe menu.
- **Rename** only shows up when one item is targeted.
- If the row is part of a selection, the action applies to the **whole selection**.

### Copy and move

Pick **Cut** or **Copy** and lsd does it straight away, with no confirmation.
A bar above the bottom toolbar shows the job name, the file being handled and the percentage, in the colours of your theme.
Copies on the same storage are handed to the system's fast file copy, and moves inside one storage are instant renames.

The destination is always the folder in the **other pane**. So open the target folder there first
(the mirror arrows help). 

### The bottom bar

From left to right:

- **V**: type or paste a link and stream audio or video in the player
- **H**: your last nine folders and your bookmarks
- **+**: tap to create a file or folder in the active pane. **Long-press** it to type a folder path and open it in the left pane.
  To create: type a name for a file, end it with `/` for a folder.
  `a/b/c/` and `a/b.txt` create the missing parent folders too.
- **Mirror arrows**: make the *other* pane jump to the folder you're in. While you are searching, it runs the same search in the other pane too, so both panes list the results
- **Up**: go to the parent folder

Bookmark any file or folder from the right-swipe menu. Swipe a bookmark left to remove it.

### The ⋮ menu (top right)

- **Search**: pick **File** (names containing your text) or **In-file** (text inside files), in the current folder
  and everything below it. In-file search skips binary and very large (over 8 MB) files, reads several files at once
  and shows the first matching line number. Results appear while it is still looking, and the header says
  "searching…" until it is done. In-file search is not available inside the Termux folder.
- **Select all**
- **Sort**: by name, size, date or type, with a reverse option. Folders always stay on top.
- **Set as Home**: the pane starts in this folder, with this sort order, every time the app opens.
  Choose **Remove home** to go back to normal.
- **Shared files**: the folder where shared files land (more below)
- **Themes**: pick one of 21 colour themes (see below)

### The ☰ menu (top left)

Internal storage, every SD card or USB drive that's plugged in, the Termux private folder,
a hidden-files switch, Select all, and any shortcuts you've added with **Add local storage…**.

Tap the folder path at the top to copy it.

---

## ✦ Player

Tap a video or audio file and it opens in the built-in player (powered by mpv).

**Controls**

- Seek bar with elapsed and remaining time
- Audio track, subtitle track, play / pause, hardware decoder, speed and screen rotation, all in one slim bar
- Top right: **lock** the screen, **picture-in-picture**, and **settings** (audio and subtitle delay, add an external audio or subtitle file, and more)
- Long-press the audio or subtitle button to cycle through tracks quickly

**Gestures**

- Tap once to show or hide the controls
- Double-tap the **left or right edge** to jump 10 seconds back or forward, or the **middle** to play / pause
- Swipe **sideways** to scrub through the video
- Swipe **up or down** on the left side for brightness, on the right side for volume. Both follow Android's own settings, so they stay as you left them. Brightness sync needs the "Modify system settings" permission, which lsd asks for once.

**Good to know**

- It tries **hardware decoding** first (MediaCodec), then falls back to software. You can switch in the bar.
- It keeps memory use low and writes **no logs**.
- The rotate button switches between portrait and landscape. Inside each mode the screen follows the phone,
  so you can flip it to either side.
- Media stored inside the Termux folder isn't played. Copy it to shared storage first.
- Streams use a built-in certificate bundle, so secure links just work.

---

## ✦ Files from other apps

**Send to lsd** appears in other apps' share sheets. **Copy to lsd temp** appears in the "Open with" list.
Both do the same thing, for any file type, one file or many.

Files are copied into a private temp folder (`<app cache>/shared`) and the active pane opens it.
Cut or Copy them out to keep them. Plain shared text with no file is saved as `shared_text.txt`.

It's a cache folder, so Android may clear it when storage runs low. Move out whatever you want to keep.
You can always get back to it from the ⋮ menu → **Shared files**.

---

## ✦ Archives

- **Open:** tap a `.zip` or `.tar` to see the names inside. lsd only reads the file list; nothing is extracted.
  Big listings load in the background and are capped so the pane stays smooth.
- **Add to:** swipe right on a file or folder, choose **Add to**, pick ZIP or TAR and name it.
  The archive is made in the current folder with no compression. If the name already exists, a number is added.
- **Extract to:** swipe right on one or more archives, choose **Extract to** and confirm. Everything is
  unpacked into the folder in the other pane. Existing files are kept, and unsafe paths and TAR links are skipped.

---

## ✦ Text editor

Tap a text or code file, a shell dotfile such as `.bashrc`, or any file with no extension.
Common formats (`.txt`, `.md`, `.sh`, `.py`, `.kt`, `.java`, `.json`, `.js`, `.html`, `.css`, `.xml`, `.yaml`,
`.toml`, `.sql` and many more) are supported.

- Files open in **view mode**, so scrolling and tapping don't pop up the keyboard
- **Double-tap** the text or tap the **pencil** to edit. Tap the pencil again to go back.
- **Hold** a word to select it, in view mode and in edit mode, then drag the handles. The pop-up bar has Copy, Select all and (when editing) Cut, Paste and **Line…** for line actions. **Copy selection** is also in the ⋮ menu.
- **Pinch** with two fingers to change the text size (it is remembered)
- **Find & replace**: search as you type, jump with ▲ ▼, match case with **Aa**, and replace one or all (in edit mode)
- Top bar: Undo, Redo, Save, Pencil, Jump (start / end of file) and a ⋮ menu (Select all, Copy, Find & replace, Paste)
- The ☰ menu has Go to line, Find & replace, Syntax, previous / next cursor position, Soft wrap and Read-only
- Line numbers, wrap markers, a highlighted current line, and a dot next to the file name when you have unsaved changes
- Files over about 400 KB open without colours to stay fast

---

## ✦ File information

Name, Parent, Type, Size, Modified, Permissions (like `drwxrws---(2770)`), Owner, Group and, for folders,
how many files and folders are inside. Tap any value to copy it.

**MORE** adds the real path, link target, accessed and changed times, inode, link count, access flags and,
for files, MD5, SHA-1 and SHA-256 checksums (tap one to copy it).

If you select several items, you get the combined totals instead: counts, total size, parent, newest and oldest date.

---

## ✦ Termux

Termux keeps its files in a place no other app can open directly, so lsd asks Termux politely.

1. Open the ☰ menu and choose **Termux private folder (connect)**
2. In the picker, choose Termux (its home folder) and tap **Use this folder**
3. From then on it opens in one tap, with the real paths (`/data/data/com.termux/files/home/...`)

Browsing, Copy / Cut in both directions, Rename, Delete, creating files and folders, file information and the
editor all work there. Deleting a symlink (like `~/storage/shared`) removes only the link, never what it points to.

**Limits:** no ZIP / TAR preview, extract or create inside Termux (copy them to shared storage first), no thumbnails,
no playing media from it, and files opened in other apps are handed over as a temporary copy.
Termux has to be installed, and you can revoke the permission any time in Android's settings.

---

## ✦ Good to know

- Name clashes when pasting are renamed automatically, like `name (1).ext`
- **Delete is permanent.** There's no trash, and it never follows symlinks.
- Hidden files are shown by default. You can switch them off in the ☰ menu.

---

## ✦ Building it

The easiest way is GitHub Actions.

1. Push the project to GitHub, with the `.github` folder and `buildscripts` included.
2. Push to `main` or `master`, open a pull request, or run **Actions → Build & Release lsd APKs**.
   You'll get three downloads: `arm64-v8a`, `armeabi-v7a` and `universal`.
3. To publish a release, push a version tag like `v1.2.0` (or enter one when running the workflow by hand).
4. For releases, add these repository secrets so every release is signed with the same key and can update
   an existing install: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
   Untagged builds use the debug key when no secrets are set.

There's no Gradle wrapper in the repo. The workflow installs Gradle 9.8.0 itself. It builds mpv and its
native libraries first (on Ubuntu), then packs them into the APKs and runs `zipalign -P 16` checks.

**Building locally?** You need the generated native libraries under `app/src/main/libs`, then run
`gradle wrapper --gradle-version 9.8.0` once. The mpv build scripts support Linux and macOS, not Windows or WSL.

### Versions

| Piece | Version |
| --- | --- |
| Gradle | 9.8.0 |
| Android Gradle Plugin | 9.5.1 (built-in Kotlin) |
| compileSdk / targetSdk | 36 (Android 16) |
| minSdk | 30 |
| JDK | 17 |

AGP 9 needs Gradle 9.6 or newer, JDK 17 and build-tools 36.0.0. It compiles Kotlin itself, so the separate
`org.jetbrains.kotlin.android` plugin isn't used. Keep Gradle 9 and AGP 9 together.

---

## ✦ Themes

Open the ⋮ menu → **Themes** and tap one. The whole app changes at once: file manager, dialogs, menus,
the text editor, the audio / video / stream player, and the **launcher icon** too.

- **Lsd Gruvbox (original)** with yellow folders, plus all 20 themes from
  [eza-themes](https://github.com/eza-community/eza-themes): Black, White, Default, Catppuccin
  (Latte, Frappé, Macchiato, Mocha), Dracula, Frosty, Gruvbox (Dark, Light), Kanagawa (Dragon, Lotus, Wave),
  One Dark, Rosé Pine (Dawn, Moon, regular), Solarized Dark and Tokyo Night.
- Folder, text and accent colours come from each theme's file. eza themes only colour text, so the
  backgrounds are matched to each theme's own palette.
- Your choice is remembered. Both panes stay in the folders they were in.
- The launcher icon is switched with Android's component aliases. Some launchers redraw the icon, and a
  shortcut you pinned to the home screen may disappear after a switch. Just pin it again.

**For developers:** `app/src/main/res/values/themes.xml`, `attrs.xml`, the per-theme launcher icons and
`Themes.kt` are generated from the YAML files. To add a theme, add it to the table in the generator and re-run it.

---

## ✦ Credits and licence

- Video and audio playback uses the [mpv-android](https://github.com/mpv-android/mpv-android) JNI bridge.
  Its licence is in `MPV-ANDROID-LICENSE`.
- The code is **GPLv3** (see `LICENSE`). Icons and branding are not covered by it; see `TRADEMARK.md`.
- Please be kind. See `CODE_OF_CONDUCT.md`.
