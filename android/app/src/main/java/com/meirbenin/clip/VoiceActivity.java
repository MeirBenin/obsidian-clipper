package com.meirbenin.clip;

import android.Manifest;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import java.io.File;
import java.util.List;
import java.util.Locale;

/** Records as soon as it opens, also over the lock screen. The audio stays on the phone until it is in the vault or you discard it. */
public class VoiceActivity extends ClipActivity {
    File audio; // finished, not in the vault yet
    TextView timer;
    final Runnable stopped = this::stopped;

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
            Recorder.stop(this);
            if (audio != null) audio.delete();
            finish();
        });

        Recorder.onStop = stopped;
        if (Recorder.on()) { // started in the car, or this window was closed by Android
            Recorder.car = false;
            recording();
            return;
        }
        Recorder.done = null; // leftover() finds the same file
        audio = Recorder.leftover(this);
        if (audio != null) {
            timer.setText("Unsaved recording");
            say("This one did not reach your vault. Save or discard it.");
        } else record();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean locked = locked(); // the GitHub key and paths are not for whoever holds a locked phone
        findViewById(R.id.gear).setVisibility(locked ? View.GONE : View.VISIBLE);
        if (locked) settings.setVisibility(View.GONE);
        if (Recorder.on() && Recorder.car) { Recorder.car = false; recording(); }
    }

    boolean locked() { return getSystemService(KeyguardManager.class).isKeyguardLocked(); }

    @Override
    boolean wantsLink() { return false; }

    void record() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            save.setText("Record");
            if (locked()) { say("Unlock the phone once to allow the microphone."); return; }
            requestPermissions(Build.VERSION.SDK_INT >= 33
                    ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}
                    : new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        if (!Recorder.start(this)) {
            save.setText("Record");
            say("The microphone is not available. Another app may be using it.");
            return;
        }
        startForegroundService(new Intent(this, RecorderService.class)); // keeps the microphone when the screen locks
        say("");
        recording();
    }

    void recording() {
        save.setText("Stop and save");
        ui.removeCallbacks(tick);
        tick.run();
    }

    final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!Recorder.on()) return;
            timer.setText("● " + clock());
            ui.postDelayed(this, 500);
        }
    };

    static String clock() {
        long s = (SystemClock.elapsedRealtime() - Recorder.started) / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** From here, the notification or the car. */
    void stopped() {
        startService(new Intent(this, RecorderService.class).setAction(RecorderService.STOP));
        audio = Recorder.take();
        timer.setText(clock());
        save.setText(audio == null ? "Record" : "Save");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (r.length == 0) return; // interrupted, tap Record
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record();
        else say("Allow the microphone to record. If Android does not ask, turn it on in the app settings.");
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(tick);
        if (isFinishing() && Recorder.on()) Recorder.stop(this); // closed with Back: keep the file for next time
        if (Recorder.onStop == stopped) Recorder.onStop = null;
        super.onDestroy();
    }

    @Override
    void save() {
        if (!Recorder.on() && audio == null) { record(); return; }
        Recorder.stop(this);
        if (audio == null) { say("Too short. Try again."); return; }
        if (!vault.connected()) {
            if (!locked()) settings.setVisibility(View.VISIBLE);
            say("The recording is safe on the phone. Connect your vault, then save.");
            return;
        }
        List<String> chosen = chosenTags();
        String name = title.getText().toString();
        File f = audio;
        send(f.getName(), vault.voicePath(), Lib.voiceLine(f.getName(), name, chosen), "voice: " + f.getName(), chosen);
    }
}
