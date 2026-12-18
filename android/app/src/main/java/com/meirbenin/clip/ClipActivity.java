package com.meirbenin.clip;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.MultiAutoCompleteTextView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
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
    EditText title, url, note, token, repo, path;
    MultiAutoCompleteTextView tags;
    TextView status;
    Button save;
    View settings;
    final ExecutorService bg = Executors.newSingleThreadExecutor();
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
        save = findViewById(R.id.save);
        settings = findViewById(R.id.settings);
        token = findViewById(R.id.token);
        repo = findViewById(R.id.repo);
        path = findViewById(R.id.path);

        token.setText(prefs.getString("token", ""));
        repo.setText(prefs.getString("repo", ""));
        path.setText(prefs.getString("path", "Clippings.md"));
        findViewById(R.id.gear).setOnClickListener(v -> settings.setVisibility(settings.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        findViewById(R.id.saveCfg).setOnClickListener(v -> {
            String p = path.getText().toString().trim();
            prefs.edit().putString("token", token.getText().toString().trim()).putString("repo", repo.getText().toString().trim())
                    .putString("path", p.isEmpty() ? "Clippings.md" : p).apply();
            settings.setVisibility(View.GONE);
            say("Settings saved.");
            loadTags();
        });

        tags.setTokenizer(new MultiAutoCompleteTextView.CommaTokenizer());
        tags.setThreshold(1);
        tags.setOnClickListener(v -> tags.showDropDown());
        tags.setOnFocusChangeListener((v, has) -> { if (has) tags.post(tags::showDropDown); });
        setTags(new ArrayList<>());
        save.setOnClickListener(v -> save());

        // Share (YouTube, Chrome, any app) or "Clip" in the text-selection menu.
        Intent i = getIntent();
        String text = Intent.ACTION_PROCESS_TEXT.equals(i.getAction())
                ? String.valueOf(i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)) : i.getStringExtra(Intent.EXTRA_TEXT);
        String subject = i.getStringExtra(Intent.EXTRA_SUBJECT);
        String u = Lib.extractUrl(text);
        url.setText(Lib.cleanUrl(u));
        title.setText(Lib.cleanTitle(subject));
        String rest = text == null ? "" : text.replace(u, "").trim();
        if (!rest.isEmpty() && !rest.equals(subject)) note.setText(rest); // e.g. highlighted text from Chrome
        if (!u.isEmpty() && (title.length() == 0 || Lib.isYouTube(u))) fetchTitle(Lib.cleanUrl(u));

        if (cfg("token").isEmpty() || cfg("repo").isEmpty()) {
            settings.setVisibility(View.VISIBLE);
            say("Add your GitHub settings first.");
        } else loadTags();
    }

    /** Opened from the launcher: take a link from the clipboard. Android allows that only once the window has focus. */
    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has || url.length() > 0) return;
        ClipData c = ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).getPrimaryClip();
        String u = c == null || c.getItemCount() == 0 ? "" : Lib.extractUrl(String.valueOf(c.getItemAt(0).getText()));
        if (!u.isEmpty()) { url.setText(Lib.cleanUrl(u)); fetchTitle(Lib.cleanUrl(u)); }
    }

    String cfg(String k) { return prefs.getString(k, ""); }

    void say(String s) { status.setText(s); }

    // --- tags: used on this phone first, then all tags found in the vault file ---
    List<String> recent() {
        String s = cfg("recent");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split("\n")));
    }

    void setTags(List<String> fromFile) {
        LinkedHashSet<String> all = new LinkedHashSet<>(recent());
        all.addAll(fromFile);
        tags.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, new ArrayList<>(all)));
    }

    void loadTags() {
        bg.execute(() -> {
            try {
                List<String> t = Lib.parseTags(read()[0]);
                ui.post(() -> setTags(t));
            } catch (Exception e) { ui.post(() -> say(e.getMessage())); }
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

    HttpURLConnection github(String method) throws IOException {
        String p = Uri.encode(cfg("path").isEmpty() ? "Clippings.md" : cfg("path"), "/");
        HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + cfg("repo") + "/contents/" + p).openConnection();
        c.setRequestMethod(method);
        c.setUseCaches(false);
        c.setRequestProperty("Authorization", "Bearer " + cfg("token"));
        c.setRequestProperty("Accept", "application/vnd.github+json");
        return c;
    }

    static IOException fail(HttpURLConnection c) throws IOException {
        String m = "";
        try { m = new JSONObject(body(c.getErrorStream())).optString("message"); } catch (Exception ignored) { }
        return new IOException("GitHub " + c.getResponseCode() + ": " + m);
    }

    /** {text, sha}; sha is null when the file does not exist yet. */
    // ponytail: one file, read whole. The contents API stops returning content past 1 MB (~10k clips); switch to the blobs API then.
    String[] read() throws Exception {
        HttpURLConnection c = github("GET");
        int code = c.getResponseCode();
        if (code == 404) return new String[]{"", null};
        if (code != 200) throw fail(c);
        JSONObject j = new JSONObject(body(c.getInputStream()));
        return new String[]{new String(Base64.getMimeDecoder().decode(j.getString("content")), UTF_8), j.getString("sha")};
    }

    void save() {
        String u = url.getText().toString().trim();
        if (u.isEmpty()) { say("No link to save."); return; }
        List<String> picked = Lib.splitTags(tags.getText().toString());
        String t = title.getText().toString();
        String line = Lib.formatLine(LocalDate.now().toString(), t, u, note.getText().toString(), picked);
        save.setEnabled(false);
        say("Saving…");
        bg.execute(() -> {
            try {
                for (int i = 0; ; i++) { // retry once if the file changed under us (409)
                    String[] f = read();
                    String text = f[0];
                    String all = text + (text.isEmpty() || text.endsWith("\n") ? "" : "\n") + line + "\n";
                    JSONObject j = new JSONObject().put("message", "clip: " + (t.isEmpty() ? u : t))
                            .put("content", Base64.getEncoder().encodeToString(all.getBytes(UTF_8)));
                    if (f[1] != null) j.put("sha", f[1]);
                    HttpURLConnection c = github("PUT");
                    c.setDoOutput(true);
                    c.getOutputStream().write(j.toString().getBytes(UTF_8));
                    int code = c.getResponseCode();
                    if (code == 200 || code == 201) break;
                    if (code != 409 || i > 0) throw fail(c);
                }
                LinkedHashSet<String> r = new LinkedHashSet<>(picked);
                r.addAll(recent());
                prefs.edit().putString("recent", String.join("\n", new ArrayList<>(r).subList(0, Math.min(100, r.size())))).apply();
                ui.post(() -> { say("Saved ✓"); ui.postDelayed(this::finish, 700); });
            } catch (Exception e) {
                ui.post(() -> { say(e.getMessage()); save.setEnabled(true); });
            }
        });
    }
}
