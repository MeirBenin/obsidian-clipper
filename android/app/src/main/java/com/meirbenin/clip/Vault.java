package com.meirbenin.clip;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.Base64;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;

/** The vault repo, through the GitHub contents API. Call it off the UI thread. */
final class Vault {
    final SharedPreferences prefs;

    Vault(Context c) { prefs = c.getSharedPreferences("cfg", Context.MODE_PRIVATE); }

    String cfg(String k) { return prefs.getString(k, ""); }

    boolean connected() { return !cfg("token").isEmpty() && !cfg("repo").isEmpty(); }

    String path() { return prefs.getString("path", "Clippings.md"); }

    String voicePath() { return prefs.getString("voicePath", "Voice notes.md"); }

    static String body(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0 && out.size() < 2_000_000; ) out.write(buf, 0, n);
        return out.toString("UTF-8");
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

    void append(String file, String line, String message) throws Exception {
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
            if (code == 200 || code == 201) return;
            if (code != 409 || i > 0) throw fail(c);
        }
    }

    /** Audio first, then its line. The phone copy goes only when both are in the vault. */
    void saveVoice(File audio, String title, List<String> tags) throws Exception {
        String notes = voicePath(), name = audio.getName();
        upload(Lib.voiceFile(notes, name), audio);
        append(notes, Lib.voiceLine(name, title, tags), "voice: " + name);
        audio.delete();
    }

    private void upload(String path, File audio) throws Exception {
        byte[] head = ("{\"message\":\"voice: " + audio.getName() + "\",\"content\":\"").getBytes(UTF_8), tail = "\"}".getBytes(UTF_8);
        long left = audio.length();
        HttpURLConnection c = file(path, "PUT");
        c.setReadTimeout(60000);
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(head.length + (left + 2) / 3 * 4 + tail.length);
        try (DataInputStream in = new DataInputStream(new FileInputStream(audio)); OutputStream out = c.getOutputStream()) {
            out.write(head);
            while (left > 0) { // chunks divide by 3, so only the last one has base64 padding
                byte[] buf = new byte[(int) Math.min(left, 3 * 65536)];
                in.readFully(buf);
                out.write(Base64.getEncoder().encode(buf));
                left -= buf.length;
            }
            out.write(tail);
        }
        int code = c.getResponseCode();
        // 422 on a retry: the audio arrived last time and only the line is missing.
        if (code == 200 || code == 201 || code == 422 && file(path, "GET").getResponseCode() == 200) return;
        throw fail(c);
    }
}
