package com.meirbenin.clip;

import android.Manifest;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Records as soon as it opens. The audio stays on the phone until it is in the vault or you discard it. */
public class VoiceActivity extends ClipActivity {
    MediaRecorder rec;
    File tmp;            // being recorded; not playable until stop()
    volatile File audio; // finished, not in the vault yet
    long started;
    TextView timer;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setFinishOnTouchOutside(false);
        timer = findViewById(R.id.timer);
        ((TextView) findViewById(R.id.heading)).setText("Voice note");
        findViewById(R.id.recorder).setVisibility(View.VISIBLE);
        for (int id : new int[]{R.id.url, R.id.note, R.id.divider}) findViewById(id).setVisibility(View.GONE);
        title.setHint("Title (optional)");
        findViewById(R.id.discard).setOnClickListener(v -> {
            if (!save.isEnabled()) return; // upload in progress
            stop();
            if (audio != null) audio.delete();
            finish();
        });

        File[] old = getFilesDir().listFiles((d, n) -> n.startsWith("voice-"));
        if (old != null) for (File f : old) {
            if (f.getName().endsWith(".m4a")) audio = f;
            else f.delete(); // the app died while recording: the file has no index and cannot play
        }
        if (audio != null) {
            timer.setText("Unsaved recording");
            say("This one did not reach your vault. Save or discard it.");
        } else record();
    }

    @Override
    boolean wantsLink() { return false; }

    void record() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        tmp = new File(getFilesDir(), "voice-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss", Locale.US)) + ".tmp");
        rec = new MediaRecorder();
        try {
            rec.setAudioSource(MediaRecorder.AudioSource.MIC);
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            rec.setAudioChannels(1);
            rec.setAudioSamplingRate(44100);
            rec.setAudioEncodingBitRate(48000);
            rec.setOutputFile(tmp.getPath());
            rec.prepare();
            rec.start();
        } catch (Exception e) {
            rec.release();
            rec = null;
            tmp.delete();
            save.setText("Record");
            say("The microphone is not available. Another app may be using it.");
            return;
        }
        started = SystemClock.elapsedRealtime();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        save.setText("Stop and save");
        tick();
    }

    void tick() {
        if (rec == null) return;
        long s = (SystemClock.elapsedRealtime() - started) / 1000;
        timer.setText(String.format(Locale.US, "● %d:%02d", s / 60, s % 60));
        ui.postDelayed(this::tick, 500);
    }

    void stop() {
        if (rec == null) return;
        try {
            rec.stop();
            File done = new File(tmp.getPath().replace(".tmp", ".m4a"));
            if (tmp.renameTo(done)) audio = done;
        } catch (RuntimeException e) { // stopped before any sound was written
            tmp.delete();
        }
        rec.release();
        rec = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        timer.setText(timer.getText().toString().replace("● ", ""));
        save.setText(audio == null ? "Record" : "Save");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) record();
        else {
            save.setText("Record");
            say("Allow the microphone to record. If Android does not ask, turn it on in the app settings.");
        }
    }

    /** Android mutes the microphone of an app in the background, so stop here and keep what we have. */
    @Override
    protected void onStop() {
        super.onStop();
        if (rec == null) return;
        stop();
        if (audio != null) say("Recording stopped when you left the app.");
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    void save() {
        if (rec == null && audio == null) { record(); return; }
        stop();
        if (audio == null) { say("Too short. Try again."); return; }
        if (cfg("token").isEmpty() || cfg("repo").isEmpty()) {
            settings.setVisibility(View.VISIBLE);
            say("The recording is safe on the phone. Connect your vault, then save.");
            return;
        }
        List<String> chosen = chosenTags();
        String name = audio.getName();
        target = voicePath();
        send(target, Lib.voiceLine(name, title.getText().toString(), chosen), "voice: " + name, chosen);
    }

    String target;

    @Override
    void upload() throws Exception {
        String path = Lib.voiceFile(target, audio.getName());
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

    @Override
    void saved() { audio.delete(); }
}
