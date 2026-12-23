package com.meirbenin.clip;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MultiAutoCompleteTextView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static java.nio.charset.StandardCharsets.UTF_8;

/** A small dialog over the app you share from. Appends one line to the vault file through the GitHub API. */
public class ClipActivity extends Activity {
    SharedPreferences prefs;
    EditText title, url, note, token, repo, path, voicePath;
    MultiAutoCompleteTextView tags;
    TextView status, domain;
    ImageView thumb;
    LinearLayout chips;
    Button save;
    View settings;
    final LinkedHashSet<String> picked = new LinkedHashSet<>();
    final ExecutorService bg = Executors.newCachedThreadPool();
    final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.clip);
        getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prefs = getSharedPreferences("cfg", MODE_PRIVATE);
        title = findViewById(R.id.title);
        url = findViewById(R.id.url);
        note = findViewById(R.id.note);
        tags = findViewById(R.id.tags);
        status = findViewById(R.id.status);
        domain = findViewById(R.id.domain);
        thumb = findViewById(R.id.thumb);
        chips = findViewById(R.id.chips);
        save = findViewById(R.id.save);
        settings = findViewById(R.id.settings);
        token = findViewById(R.id.token);
        repo = findViewById(R.id.repo);
        path = findViewById(R.id.path);
        voicePath = findViewById(R.id.voicePath);
        findViewById(R.id.card).setClipToOutline(true); // round the thumbnail corners

        token.setText(cfg("token"));
        repo.setText(cfg("repo"));
        path.setText(path());
        voicePath.setText(voicePath());
        findViewById(R.id.gear).setOnClickListener(v -> settings.setVisibility(settings.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        findViewById(R.id.saveCfg).setOnClickListener(v -> {
            String p = path.getText().toString().trim(), vp = voicePath.getText().toString().trim();
            prefs.edit().putString("token", token.getText().toString().trim()).putString("repo", repo.getText().toString().trim())
                    .putString("path", p.isEmpty() ? "Clippings.md" : p)
                    .putString("voicePath", vp.isEmpty() ? "Voice notes.md" : vp).apply();
            settings.setVisibility(View.GONE);
            say("Connected. Pick your tags and save.");
            loadTags();
        });
        domain.setOnClickListener(v -> { url.setVisibility(View.VISIBLE); url.requestFocus(); });
        url.setOnFocusChangeListener((v, has) -> { if (!has) showLink(Lib.cleanUrl(url.getText().toString().trim())); });

        tags.setTokenizer(new MultiAutoCompleteTextView.CommaTokenizer());
        tags.setOnClickListener(v -> tags.showDropDown());
        setTags(new ArrayList<>());
        save.setOnClickListener(v -> save());

        // Share (YouTube, Chrome, any app) or "Clip" in the text-selection menu.
        Intent i = getIntent();
        String text = Intent.ACTION_PROCESS_TEXT.equals(i.getAction())
                ? String.valueOf(i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)) : i.getStringExtra(Intent.EXTRA_TEXT);
        String subject = i.getStringExtra(Intent.EXTRA_SUBJECT);
        String u = Lib.extractUrl(text);
        title.setText(Lib.cleanTitle(subject));
        String rest = text == null ? "" : text.replace(u, "").trim();
        if (!rest.isEmpty() && !rest.equals(subject)) note.setText(rest); // e.g. highlighted text from Chrome
        showLink(Lib.cleanUrl(u));

        if (cfg("token").isEmpty() || cfg("repo").isEmpty()) {
            settings.setVisibility(View.VISIBLE);
            say("First, connect your vault below.");
        } else loadTags();
    }

    /** Opened from the launcher: take a link from the clipboard. Android allows that only once the window has focus. */
    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has || !wantsLink() || url.length() > 0) return;
        ClipData c = ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).getPrimaryClip();
        String u = c == null || c.getItemCount() == 0 ? "" : Lib.extractUrl(String.valueOf(c.getItemAt(0).getText()));
        if (!u.isEmpty()) showLink(Lib.cleanUrl(u));
    }

    boolean wantsLink() { return true; }

    String cfg(String k) { return prefs.getString(k, ""); }

    String path() { return prefs.getString("path", "Clippings.md"); }

    String voicePath() { return prefs.getString("voicePath", "Voice notes.md"); }

    void say(String s) { status.setText(s); }

    int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    /** Card shows the site name (tap to edit the link) and, for YouTube, the thumbnail. No link yet: show the link box. */
    void showLink(String u) {
        String old = url.getText().toString();
        url.setText(u);
        String d = Lib.domain(u);
        domain.setText(d + "  ✎");
        domain.setVisibility(d.isEmpty() ? View.GONE : View.VISIBLE);
        url.setVisibility(d.isEmpty() ? View.VISIBLE : View.GONE);
        if (u.isEmpty() || u.equals(old) && title.length() > 0) return;
        String id = Lib.ytId(u);
        thumb.setVisibility(View.GONE);
        if (!id.isEmpty()) bg.execute(() -> {
            try (InputStream in = new URL("https://i.ytimg.com/vi/" + id + "/mqdefault.jpg").openStream()) {
                Bitmap bmp = BitmapFactory.decodeStream(in);
                if (bmp != null) ui.post(() -> { thumb.setImageBitmap(bmp); thumb.setVisibility(View.VISIBLE); });
            } catch (Exception ignored) { }
        });
        if (title.length() == 0 || !id.isEmpty()) fetchTitle(u);
    }

    // --- tags: chips for the ones you use most, the box for the rest or a new one ---
    List<String> recent() {
        String s = cfg("recent");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split("\n")));
    }

    void setTags(List<String> fromFile) {
        LinkedHashSet<String> all = new LinkedHashSet<>(recent());
        all.addAll(fromFile);
        tags.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, new ArrayList<>(all)));
        chips.removeAllViews();
        int n = 0;
        for (String t : all) {
            if (n++ == 15) break;
            TextView c = new TextView(this);
            c.setText("#" + t);
            c.setTextSize(14);
            c.setTextColor(0xFF3F2F1D);
            c.setBackgroundResource(R.drawable.chip);
            c.setPadding(dp(14), dp(7), dp(14), dp(7));
            c.setSelected(picked.contains(t));
            c.setOnClickListener(v -> {
                if (!picked.remove(t)) picked.add(t);
                v.setSelected(picked.contains(t));
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            chips.addView(c, lp);
        }
    }

    void loadTags() {
        bg.execute(() -> {
            try {
                String text = read(path())[0];
                if (!voicePath().equals(path())) text += "\n" + read(voicePath())[0];
                List<String> t = Lib.parseTags(text); // one tag list for clips and voice notes
                ui.post(() -> setTags(t));
            } catch (Exception e) { ui.post(() -> say(friendly(e))); }
        });
    }

    // --- network ---
    static String body(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0 && out.size() < 2_000_000; ) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }

    static String get(String u) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Chrome Mobile");
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        return body(c.getInputStream());
    }

    void fetchTitle(String u) {
        bg.execute(() -> {
            try {
                String t = Lib.isYouTube(u)
                        ? new JSONObject(get("https://www.youtube.com/oembed?format=json&url=" + Uri.encode(u))).getString("title")
                        : Lib.titleFromHtml(get(u));
                if (!t.isEmpty()) ui.post(() -> title.setText(t));
            } catch (Exception ignored) { } // no title: you can type one
        });
    }

    HttpURLConnection github(String sub, String method) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + cfg("repo") + sub).openConnection();
        c.setRequestMethod(method);
        c.setUseCaches(false);
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Authorization", "Bearer " + cfg("token"));
        c.setRequestProperty("Accept", "application/vnd.github+json");
        return c;
    }

    HttpURLConnection file(String path, String method) throws IOException {
        return github("/contents/" + Uri.encode(path, "/"), method);
    }

    static IOException fail(HttpURLConnection c) throws IOException {
        int code = c.getResponseCode();
        if (code == 401) return new IOException("GitHub did not accept the key. Check it in settings (⚙).");
        if (code == 403) return new IOException("The key cannot write to this vault. Give it Contents “Read and write”.");
        if (code == 404) return new IOException("Vault not found. Check the repository name in settings (⚙).");
        String m = "";
        try { m = new JSONObject(body(c.getErrorStream())).optString("message"); } catch (Exception ignored) { }
        return new IOException("GitHub error " + code + ": " + m);
    }

    static String friendly(Exception e) {
        return e instanceof UnknownHostException || e instanceof SocketTimeoutException
                ? "No connection. Try again in a moment." : String.valueOf(e.getMessage());
    }

    /** {text, sha}; sha is null when the file does not exist yet. */
    // ponytail: one file, read whole. The contents API stops returning content past 1 MB (~10k clips); switch to the blobs API then.
    String[] read(String path) throws Exception {
        HttpURLConnection c = file(path, "GET");
        int code = c.getResponseCode();
        if (code == 404 && github("", "GET").getResponseCode() == 200) return new String[]{"", null}; // repo is fine, file is new
        if (code != 200) throw fail(c);
        JSONObject j = new JSONObject(body(c.getInputStream()));
        return new String[]{new String(Base64.getMimeDecoder().decode(j.getString("content")), UTF_8), j.getString("sha")};
    }

    void save() {
        if (cfg("token").isEmpty()) { settings.setVisibility(View.VISIBLE); return; }
        String u = url.getText().toString().trim();
        if (u.isEmpty()) { say("Paste a link first."); url.setVisibility(View.VISIBLE); return; }
        List<String> chosen = chosenTags();
        String t = title.getText().toString().replaceAll("\\s+", " ").trim();
        String line = Lib.formatLine(LocalDate.now().toString(), t, u, note.getText().toString().replaceAll("\\s+", " "), chosen);
        send(path(), line, "clip: " + (t.isEmpty() ? u : t), chosen);
    }

    List<String> chosenTags() {
        LinkedHashSet<String> all = new LinkedHashSet<>(picked);
        all.addAll(Lib.splitTags(tags.getText().toString()));
        return new ArrayList<>(all);
    }

    /** Runs before the line is added, off the UI thread. */
    void upload() throws Exception { }

    /** Runs after the line is in the vault, off the UI thread. */
    void saved() { }

    void send(String file, String line, String message, List<String> chosen) {
        save.setEnabled(false);
        save.setText("Saving…");
        say("");
        bg.execute(() -> {
            try {
                upload();
                for (int i = 0; ; i++) { // retry once if the file changed under us (409)
                    String[] f = read(file);
                    String text = f[0];
                    String body = text + (text.isEmpty() || text.endsWith("\n") ? "" : "\n") + line + "\n";
                    JSONObject j = new JSONObject().put("message", message)
                            .put("content", Base64.getEncoder().encodeToString(body.getBytes(UTF_8)));
                    if (f[1] != null) j.put("sha", f[1]);
                    HttpURLConnection c = file(file, "PUT");
                    c.setDoOutput(true);
                    c.getOutputStream().write(j.toString().getBytes(UTF_8));
                    int code = c.getResponseCode();
                    if (code == 200 || code == 201) break;
                    if (code != 409 || i > 0) throw fail(c);
                }
                saved();
                LinkedHashSet<String> r = new LinkedHashSet<>(chosen);
                r.addAll(recent());
                prefs.edit().putString("recent", String.join("\n", new ArrayList<>(r).subList(0, Math.min(100, r.size())))).apply();
                ui.post(() -> {
                    save.setText("Saved to your vault ✓");
                    save.setTextColor(0xFFFFFFFF);
                    save.setBackgroundResource(R.drawable.button_done);
                    ui.postDelayed(this::finish, 900);
                });
            } catch (Exception e) {
                ui.post(() -> { say(friendly(e)); save.setText("Save"); save.setEnabled(true); });
            }
        });
    }
}
