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
2. Click **Load unpacked** and select this folder.
3. Click the icon, open **Settings**, and enter the token, `owner/repo`, and the file path.

How to use it:
- **Toolbar icon** or **Alt+Shift+O**: clip the current tab.
- **Right-click** a page, link, video, or selected text: choose **Save to Obsidian**. Selected text becomes the note.
- **YouTube**: the clipper removes `si=` and `utm_*` from the link and cleans the title. Tick **Start from the current video time** to save `&t=`.
- **Tags**: type to filter, then press Enter to select a tag or create a new one. Press Enter again on an empty box to save.

## 3. Android (share menu)
The PWA must be on HTTPS. GitHub Pages is free:
1. Push this folder to a **public** repo (it contains no secrets), then turn on Pages.
2. On the phone, open `https://<user>.github.io/<repo>/` in Chrome.
3. Tap ⋮ → **Install app**.
4. Open it once and enter the settings.
5. In YouTube, Chrome, or any other app, tap **Share** → **Clip**.

## 4. Obsidian
Install the **Obsidian Git** plugin. Set **Auto pull interval** to a value such as 5 minutes.

Use `Clippings.md` as an inbox. Move lines out of it; do not add lines to its end by hand. This way Git merges stay clean.

## Test
`node test.mjs`

## Security
- The token stays in the browser's localStorage: in the extension for Chrome, and in the PWA for Android.
- Every GitHub Pages project of yours uses the same origin, `<user>.github.io`, so all of them can read that storage. Do not host untrusted pages there. You can also use a custom domain for the PWA.
