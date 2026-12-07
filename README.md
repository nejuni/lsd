# lsd

lsd is a small, quiet file manager for Android inspired by mt-manager but its open-source. It shows two folders side by side and has a video player built in.

It has 23 colour themes (**Pure Liquid** OLED dark is the default, alongside **Pure Liquid Light**, **Gruvbox**, and 20 more palettes) with Liquid Glass UI and no ads. It is written in Kotlin, the package name is
`com.nejuni.lsd`, and it is made by [nejuni](mailto:ume@aster.cx). It runs on arm64 and armv7 phones, and it works
with Android's 16 KB page size.

The idea is simple: open two folders, then move things between them.

---

## What it can do

- Show two folders at the same time. Tap a pane to make it the active one.
- Copy or cut from one pane into the other. You see a progress bar inside the app and a notification too.
- Delete, rename, create files and folders, search and sort.
- Look inside ZIP and TAR files, extract them, or make new ones.
- Open text and code files in a small editor with syntax colours.
- Play video, audio and online streams in the built-in mpv player styled with Liquid Glass controls (using mpv-android's core stream and decoder settings).
- Show embedded chapters in the player: a chapter chip above the seek bar shows the current chapter and its timestamp, and tapping it opens the full chapter list so you can jump to any part (also under Player settings → Chapters).
- Receive files that you share from other apps.
- Show thumbnails for images, videos and APK icons. You can install an APK with one tap.
- Browse the private Termux folder, SD cards and USB drives.
- Show hidden files by default.

What it cannot do: it cannot make compressed TAR files like `.tar.gz`. The internet permission is only used to
stream links in the player.

---

## How to use it

### Dual-pane switching & Swipes

Touching or scrolling either pane activates it immediately.

| What you do | What happens |
| --- | --- |
| Swipe left on a file or folder | Opens the file information right away |
| Swipe right (a short swipe is enough) | Opens a menu: Cut, Copy, Add to, Rename, Delete, File information |
| Long-press | Starts selecting many items |

- ZIP and TAR files also show "Extract to" in the right-swipe menu.
- "Rename" only shows when one item is picked.
- If the row is part of a selection, the action is done for the whole selection.

### Copy and move

Choose Cut or Copy and lsd starts straight away. It does not ask you to confirm.

A bar above the bottom dock shows the name of the job, the file it is working on and the percentage, in the
colours of your theme. Copies on the same storage use the system's fast copy, and moves inside one storage are
instant renames.

The place where files go is always the folder in the other pane. So open the target folder there first. The
Mirror button can help you with that.

### The bottom dock

From left to right inside the floating pill and detached `+` droplet:

- **Stream**: type or paste a link to stream audio or video in the player.
- **Places**: shows your last nine folders and your bookmarks.
- **Mirror**: make the other pane jump to the folder you are in. If you are searching, the same search runs
  in the other pane too, so both panes show the results.
- **Up**: go to the parent folder.
- **`+` button**: tap it to make a new file or folder in the active pane. Long-press it to type a folder path and
  open that folder in the active pane. When you make something new, type a name for a file, or end the name with
  `/` to make a folder. Names like `a/b/c/` and `a/b.txt` also create any missing parent folders.

You can bookmark any file or folder from the right-swipe menu. To remove a bookmark, swipe it to the left or remove it from Places.

### The three-dot menu (top right)

- **Search**: choose File names or In-file text. It looks in the current folder and every folder under it. In-file
  search skips binary files and files over 8 MB, reads files in parallel and shows matching results live while
  searching. In-file search does not work inside the Termux folder.
- **Sort**: switch Left or Right pane and sort by Name, Size, Date or Type, with Reverse order. Folders always stay on top.
- **Set as Home**: this pane will always start in this folder, with this sort order, when the app opens. Choose
  "Remove home" to go back to normal.
- **Shared files**: the folder where shared files land (more on this below).
- **Settings**: pick from 23 themes (Pure Liquid default, Pure Liquid Light, Lsd Gruvbox, and more), adjust glass blur, pill color strength with live UI preview, compact density, Disable animations (battery & RAM savings), and Code Editor options.

### The menu button (top left)

Opens a compact floating storage card with internal storage, connected SD cards or USB drives, the Termux private folder, folder shortcuts added with "Add local storage", a scratch Text Editor shortcut, and Settings.

Tap the folder path at the top to copy it.

---

## The player

Tap a video or audio file and it opens in the built-in player. It is powered by mpv.

Controls:

- A seek bar that shows the time played and the time left.
- One slim bar with audio track, subtitle track, play and pause, hardware decoder, speed and screen rotation.
- At the top right: lock the screen, picture-in-picture, and settings (audio and subtitle delay, adding an
  outside audio or subtitle file, and more).
- Long-press the audio or subtitle button to switch tracks quickly.

Gestures:

- Tap once to show or hide the controls.
- Double-tap the left or right edge to jump 10 seconds back or forward. Double-tap the middle to play or pause.
- Swipe sideways to scrub through the video.
- Swipe up or down on the left side to change brightness, and on the right side to change volume. Both follow
  Android's own settings, so they stay the way you left them. Brightness sync needs the "Modify system
  settings" permission. lsd asks for it one time.

Good to know:

- It tries hardware decoding first (MediaCodec) and uses software decoding if that fails. You can switch it in
  the bar.
- It uses little memory and writes no logs.
- The rotate button switches between portrait and landscape. Inside each mode the screen follows your phone, so
  you can turn it to either side.
- Media inside the Termux folder does not play. Copy it to shared storage first.
- Streams use a built-in certificate bundle, so secure links just work.

---

## Files from other apps

"Send to lsd" shows up in the share sheet of other apps. "Copy to lsd temp" shows up in the "Open with" list.
Both do the same thing. They work with any file type, one file or many.

The files are copied into a private temp folder (`<app cache>/shared`) and the active pane opens it. Cut or copy
them out of there if you want to keep them. If you share plain text with no file, it is saved as
`shared_text.txt`.

This is a cache folder, so Android can clear it when the phone is low on space. Move out anything you want to
keep. You can always get back to this folder from the three-dot menu, under "Shared files".

---

## Archives

- Open: tap a `.zip` or `.tar` file to see the names inside. lsd only reads the list of names. Nothing is
  extracted. Big lists load in the background and are limited in size so the pane stays smooth.
- Add to: swipe right on a file or folder, choose "Add to", pick ZIP or TAR and type a name. The archive is made
  in the current folder, with no compression. If the name is already taken, a number is added.
- Extract to: swipe right on one or more archives, choose "Extract to" and confirm. Everything is unpacked into
  the folder in the other pane. Files that already exist are kept. Unsafe paths and TAR links are skipped.

---

## Text editor

Tap a text or code file, a shell dotfile like `.bashrc`, or any file with no extension. Many formats work, such
as `.txt`, `.md`, `.sh`, `.py`, `.kt`, `.java`, `.json`, `.js`, `.html`, `.css`, `.xml`, `.yaml`, `.toml`, `.sql`
and more.

- Files open in view mode, so scrolling and tapping do not bring up the keyboard.
- Double-tap the text, or tap the pencil, to start editing. Tap the pencil again to go back.
- Hold a word to select it, in view mode or edit mode, then drag the handles. The pop-up bar has Copy, Select
  all and, when you are editing, Cut, Paste and Line for line actions. "Copy selection" is also in the
  three-dot menu.
- Pinch with two fingers to change the text size. lsd remembers it.
- Find and replace: it searches as you type. Use the up and down buttons to jump between matches, "Aa" to match
  case, and replace one or all (in edit mode).
- The top bar has Undo, Redo, Save, Pencil, Jump (start or end of the file) and a three-dot menu (Select all,
  Copy, Find and replace, Paste).
- The menu button has Go to line, Find and replace, Syntax, previous and next cursor position, Soft wrap and
  Read-only.
- You get line numbers, wrap markers, a highlighted current line, and a dot next to the file name when you have
  unsaved changes.
- Files bigger than about 400 KB open without colours so they stay fast.

---

## File information

You see the name, parent folder, type, size, modified time, permissions (like `drwxrws---(2770)`), owner, group
and, for folders, how many files and folders are inside. Tap any value to copy it.

"MORE" shows even more: the real path, link target, accessed and changed times, inode, link count, access flags
and, for files, the MD5, SHA-1 and SHA-256 checksums (tap one to copy it).

If you select many items, you see the combined numbers instead: counts, total size, parent, newest date and
oldest date.

---

## Termux

Termux keeps its files in a place that other apps cannot open directly, so lsd asks Termux for permission.

1. Open the menu button at the top left and choose "Termux private folder (connect)".
2. In the picker, choose Termux (its home folder) and tap "Use this folder".
3. After that, it opens in one tap, with the real paths (`/data/data/com.termux/files/home/...`).

Browsing, copy and cut in both directions, rename, delete, making files and folders, file information and the
editor all work there. If you delete a symlink (like `~/storage/shared`), only the link is removed, never the
thing it points to.

Limits: you cannot preview, extract or create ZIP and TAR files inside Termux (copy them to shared storage
first). There are no thumbnails, media does not play from there, and files you open in other apps are given to
them as a temporary copy. Termux must be installed, and you can take the permission back any time in Android's
settings.

---

## Good to know

- If a name is already taken when you paste, lsd renames the new one automatically, like `name (1).ext`.
- Delete is permanent. There is no trash, and it never follows symlinks.
- Hidden files are shown by default. You can turn that off in the menu at the top left.

---

## Building the app

The easiest way is GitHub Actions.

1. Push the project to GitHub. Keep the `.github` folder and the `buildscripts` folder.
2. Push to `main` or `master`, open a pull request, or run "Build & Release lsd APKs" from the Actions tab. You
   get three downloads: `arm64-v8a`, `armeabi-v7a` and `universal`.
3. To make a release, push a version tag like `v1.2.0`, or type one in when you run the workflow by hand.
4. For releases, add these repository secrets so every release is signed with the same key and can update an
   app that is already installed: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Builds
   without a tag use the debug key if no secrets are set.

There is no Gradle wrapper in the repo. The workflow installs Gradle 9.8.0 by itself. It first builds mpv and
its native libraries (on Ubuntu), then packs them into the APKs and checks them with `zipalign -P 16`.

Building on your own computer? You need the generated native libraries in `app/src/main/libs`. Then run
`gradle wrapper --gradle-version 9.8.0` one time. The mpv build scripts work on Linux and macOS, not on Windows
or WSL.

### Versions

| Part | Version |
| --- | --- |
| Gradle | 9.8.0 |
| Android Gradle Plugin | 9.5.1 (built-in Kotlin) |
| compileSdk and targetSdk | 36 (Android 16) |
| minSdk | 30 |
| JDK | 17 |

AGP 9 needs Gradle 9.6 or newer, JDK 17 and build-tools 36.0.0. It compiles Kotlin by itself, so the separate
`org.jetbrains.kotlin.android` plugin is not used. Keep Gradle 9 and AGP 9 together.

---

### Appearance, Liquid Glass, and Disable animations (Settings)

Open **Settings** from the menu drawer or top-right More menu:

- **Theme:** Pick **Pure Liquid** (default), **Pure Liquid Light**, **Lsd Gruvbox (original)**, or any of the 20 built-in palettes. The dual panes, top/bottom glass dock, dialogs, text editor, media player, and home-screen icon all switch to match.
- **Liquid Glass intensity & Pill color strength:** Adjust panel translucency (`0%–200%`) and button/pill accent saturation & contrast (`35%–150%`) with an interactive **Live UI preview** card updating in real time.
- **Dual-pane typography & density:** Adjust file name font size (`12sp–20sp`) or toggle compact rows while keeping both panes full-width so long filenames stay readable.
- **Disable animations (battery and RAM saver):** Turn off all animations at once or disable individual effects (dock lens springs, switch droplet shaders, touch bounce & drag, window blur & backdrop orbs) and toggle **Reduce thumbnail RAM usage** (downscales thumbnails to `96px` and lowers the in-memory thumbnail cache limit).
- **File Manager & Code Editor controls:** Toggle hidden files, inspect or clear left/right home folders, manage custom storage shortcuts, connect/open Termux storage, configure editor soft wrap & font size, and clear thumbnail cache / history / bookmarks.

---

## Themes

Open the three-dot menu, choose "Themes" and tap one. The whole app changes at once: the file manager, dialogs,
menus, the text editor, the audio, video and stream player, and the launcher icon too.

- "Lsd Gruvbox (original)" has yellow folders. You also get all 20 themes from like
  Black, White, Default, Catppuccin (Latte, Frappe,
  Macchiato, Mocha), Dracula, Frosty, Gruvbox (Dark, Light), Kanagawa (Dragon, Lotus, Wave), One Dark, Rose Pine
  (Dawn, Moon, regular), Solarized Dark and Tokyo Night.
- Folder, text and accent colours come from each theme's file. The themes only colour text, so the
  backgrounds are chosen to match each theme's own colours.
- lsd remembers your choice. Both panes stay in the folders they were in.
- The launcher icon is changed with Android's component aliases. Some launchers redraw the icon, and a shortcut
  you pinned to the home screen may disappear after a switch. Just pin it again.

For developers: `app/src/main/res/values/themes.xml`, `attrs.xml`, the launcher icon for each theme and
`Themes.kt` are generated from the YAML files. To add a theme, add it to the table in the generator and run it
again.

---

## Credits and licence

- Video and audio playback uses the [mpv-android](https://github.com/mpv-android/mpv-android) JNI bridge. Its
  licence is in `MPV-ANDROID-LICENSE`.
- The code is GPLv3 (see `LICENSE`). Icons and branding are not covered by it. See `TRADEMARK.md`.
- Please be kind to each other. See `CODE_OF_CONDUCT.md`.
