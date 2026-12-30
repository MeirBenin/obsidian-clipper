package com.meirbenin.clip;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.SystemClock;

import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** The one recording of this app, shared by the dialog, the notification and the car. UI thread only. */
final class Recorder {
    static MediaRecorder rec;
    static File tmp;      // being recorded; not playable until stop()
    static File done;     // finished, and nobody has taken it yet
    static boolean sending; // the car is uploading one
    static long started;
    static boolean car;   // started from the car: stop also saves
    static Runnable onStop;
    private static final AudioFocusRequest FOCUS = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();

    static boolean on() { return rec != null; }

    static boolean start(Context c) {
        tmp = new File(c.getFilesDir(), "voice-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss", Locale.US)) + ".tmp");
        MediaRecorder r = new MediaRecorder();
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioChannels(1);
            r.setAudioSamplingRate(44100);
            r.setAudioEncodingBitRate(48000);
            r.setOutputFile(tmp.getPath());
            r.prepare();
            c.getSystemService(AudioManager.class).requestAudioFocus(FOCUS); // pauses music
            r.start();
        } catch (Exception e) {
            r.release();
            tmp.delete();
            c.getSystemService(AudioManager.class).abandonAudioFocusRequest(FOCUS);
            return false;
        }
        rec = r;
        done = null;
        started = SystemClock.elapsedRealtime();
        return true;
    }

    static void stop(Context c) {
        if (rec == null) return;
        try {
            rec.stop();
            File f = new File(tmp.getPath().replace(".tmp", ".m4a"));
            if (tmp.renameTo(f)) done = f;
        } catch (RuntimeException e) { // stopped before any sound was written
            tmp.delete();
        }
        rec.release();
        rec = null;
        c.getSystemService(AudioManager.class).abandonAudioFocusRequest(FOCUS);
        if (onStop != null && !car) onStop.run(); // the car saves its own recording
    }

    static File take() {
        File f = done;
        done = null;
        return f;
    }

    /** Android gives silence, not an error, to an app that may not use the microphone now. */
    static boolean silenced() {
        if (rec == null || Build.VERSION.SDK_INT < 29) return false;
        AudioRecordingConfiguration a = rec.getActiveRecordingConfiguration();
        return a != null && a.isClientSilenced();
    }

    /** A finished recording that you did not save yet, or null. */
    static File leftover(Context c) {
        File found = null;
        File[] all = c.getFilesDir().listFiles((d, n) -> n.startsWith("voice-"));
        if (all != null) for (File f : all) {
            if (f.getName().endsWith(".m4a")) { if (!Outbox.has(c, f.getName())) found = f; }
            else if (!on()) f.delete(); // the app died while recording: the file has no index and cannot play
        }
        return found;
    }
}
