# Obsidian Git Clipper

One folder is two things:
- **A Chrome extension.** It is the popup, the right-click menu, and the keyboard shortcut.
- **An Android app.** It is a PWA that shows up in the Android share menu.

Each clip appends one line to `Clippings.md` in your vault repo:

```
- 2026-12-18 [Video title](https://youtu.be/abc?t=95s) — optional note #ai #to-watch
```

Obsidian shows the `#tags` in the Tags pane. The tag list in the clipper comes from the tags already in that file, so a new tag becomes part of the list after you use it once.

## 1. GitHub token
1. Go to GitHub → Settings → Developer settings → Fine-grained tokens → Generate.
2. Set Repository access to **only your vault repo**.
3. Set Permissions → Contents to **Read and write**.

## 2. Chrome
1. Open `chrome://extensions` and turn on Developer mode.
2. Click **Load unpacked** and select this folder. After an update, click the reload icon on the extension card.
3. Click the icon, open **Settings**, and enter the token, `owner/repo`, and the file path.

How to use it:
- **Toolbar icon** or **Alt+Shift+O**: clip the current tab.
- **Right-click** a page, link, video, or selected text: choose **Save to Obsidian**. Selected text becomes the note.
- **YouTube**: the clipper removes `si=` and `utm_*` from the link and cleans the title. Tick **Start from the current video time** to save `&t=`.
- **Tags**: click the tag box to open the list. Type to filter or create a new tag, then press Enter. Press Enter on an empty box to save. Tags you used on this device come first.

## 3. Android (share menu)
The app is a small dialog that opens over the app you share from.
1. On the phone, download https://github.com/MeirBenin/obsidian-clipper/releases/latest/download/clip.apk
2. Open it and allow the install from this source.
3. Open **Voice note** once, tap ⚙, and enter the settings.
4. In YouTube, Chrome, or any other app, tap **Share** → **Clip to Obsidian**.
5. Select text that contains a link in any app, then tap **Clip to Obsidian** in the selection menu.

The app icon opens the voice recorder. To save a link from the clipboard, long-press the icon and tap **Save a copied link**. Each push to `android/` builds a new APK release, and the APK installs over the old one.

### Voice notes
Tap the app icon, **Voice note**, and it starts to record. Add a title or tags if you want, then tap **Stop and save**.

The recording goes to a `Voice` folder next to the notes file, and one line goes to `Voice notes.md`:

```
- 2026-12-22 14:05 ![[voice-2026-12-22-140533.m4a]] — optional title #ai
```

- Change the file in ⚙ → **File for voice notes**.
- On Android, clips and voice notes share one tag list. The Chrome list reads only the clips file.
- Recording continues when the screen locks or you open another app. The notification has a **Stop** button.
- Without a connection, clips and recordings stay on the phone. Android uploads them in the background when the connection returns.
- Back stops the recording. An unsaved recording stays on the phone, and the next open offers it again.
- Audio adds about 0.4 MB per minute to the vault's Git history.

**Lock screen.** Edit Quick Settings and add the **Voice note** tile. Tap it on the locked phone to record without unlocking. Anyone who holds the phone can then add a voice note and see your tag names, but not the settings.

**Android Auto.**
1. In the Android Auto settings on the phone, tap the version number until developer mode opens. Then turn on **⋮ → Developer settings → Unknown sources**.
2. Open **Voice note** once on the phone, so that the microphone and the vault are set up.
3. In the car, open **Voice note** and tap **Record**. Pause stops the recording and saves it without a title or tags.

The car screen appears as a media app, because Android Auto accepts no other type for this from outside Google Play. It records with the phone's microphone.

Not tested in a real car yet. Android can refuse the microphone to an app in the background. The car then shows **Microphone blocked**, and nothing is recorded.

The web version at https://meirbenin.github.io/obsidian-clipper/ still works as a fallback.

## 4. Obsidian
Install the **Obsidian Git** plugin. Set **Auto pull interval** to a value such as 5 minutes.

Use `Clippings.md` as an inbox. Move lines out of it; do not add lines to its end by hand. This way Git merges stay clean.

## Test
`node test.mjs`

## Security
- The token stays in the browser's localStorage: in the extension for Chrome, and in the PWA for Android.
- Every GitHub Pages project of yours uses the same origin, `<user>.github.io`, so all of them can read that storage. Do not host untrusted pages there. You can also use a custom domain for the PWA.
