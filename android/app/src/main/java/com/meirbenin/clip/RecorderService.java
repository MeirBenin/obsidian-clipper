package com.meirbenin.clip;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser.MediaItem;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.service.media.MediaBrowserService;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Keeps the microphone on while the screen is locked, and is the Android Auto screen.
 * It is a media app for Android Auto because that is the only kind of recorder screen a car accepts outside Google Play.
 */
public class RecorderService extends MediaBrowserService {
    static final String STOP = "stop", RECORD = "record", AUTO = "com.google.android.projection.gearhead";
    final Handler ui = new Handler(Looper.getMainLooper());
    MediaSession session;

    @Override
    public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("rec", "Recording", NotificationManager.IMPORTANCE_LOW));
        session = new MediaSession(this, "voice");
        session.setCallback(new MediaSession.Callback() {
            // Only a tap on the list item records. Android Auto calls onPlay by itself when the car connects.
            @Override public void onPlayFromMediaId(String id, Bundle b) { if (RECORD.equals(id)) recordInCar(); }
            @Override public void onPause() { stopRecording(); }
            @Override public void onStop() { stopRecording(); }
        });
        show(PlaybackState.STATE_NONE, "Voice note", "Tap “Record” to start");
        setSessionToken(session.getSessionToken());
    }

    @Override
    public void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        session.release();
        super.onDestroy();
    }

    /** Other apps must not be able to start the microphone. */
    @Override
    public BrowserRoot onGetRoot(String pkg, int uid, Bundle hints) {
        if (hints != null && hints.getBoolean(BrowserRoot.EXTRA_RECENT)) return null;
        return AUTO.equals(pkg) || uid == Process.myUid() ? new BrowserRoot("root", null) : null;
    }

    @Override
    public void onLoadChildren(String parent, Result<List<MediaItem>> result) {
        result.sendResult(!"root".equals(parent) ? new ArrayList<>() : new ArrayList<>(Collections.singletonList(new MediaItem(
                new MediaDescription.Builder().setMediaId(RECORD).setTitle("Record").setSubtitle("Pause to save to your vault").build(), MediaItem.FLAG_PLAYABLE))));
    }

    /** From the dialog (already recording) or from the Stop button of the notification. */
    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && STOP.equals(i.getAction())) { stopRecording(); return START_NOT_STICKY; }
        foreground();
        if (Recorder.on()) show(PlaybackState.STATE_PLAYING, "Recording…", "Pause to stop");
        else idle(); // stopped before this ran
        return START_NOT_STICKY;
    }

    void foreground() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, VoiceActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, RecorderService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "rec").setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Recording a voice note").setContentIntent(open).setOngoing(true)
                .setUsesChronometer(true).setWhen(System.currentTimeMillis())
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build()).build();
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        else startForeground(1, n);
    }

    void idle() {
        show(PlaybackState.STATE_NONE, "Voice note", "Tap “Record” to start");
        end();
    }

    void end() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        session.setActive(false);
        stopSelf(); // the car keeps its own binding
    }

    void recordInCar() {
        if (Recorder.on()) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED || !new Vault(this).connected()) {
            show(PlaybackState.STATE_ERROR, "Not ready", "Open Voice note on the phone once to set it up");
            return;
        }
        try {
            foreground();
        } catch (RuntimeException e) { // Android refused the microphone to an app in the background
            show(PlaybackState.STATE_ERROR, "Microphone blocked", "Open Voice note on the phone, then try again");
            return;
        }
        if (!Recorder.start(this)) {
            end();
            show(PlaybackState.STATE_ERROR, "Microphone busy", "Another app is using it");
            return;
        }
        Recorder.car = true;
        show(PlaybackState.STATE_PLAYING, "Recording…", "Pause to save");
        ui.postDelayed(() -> {
            if (!Recorder.car || !Recorder.silenced()) return;
            Recorder.stop(this);
            Recorder.car = false;
            File f = Recorder.take();
            if (f != null) f.delete(); // only silence
            end();
            show(PlaybackState.STATE_ERROR, "Microphone blocked", "Open Voice note on the phone, then try again");
        }, 1000);
    }

    void stopRecording() {
        if (!Recorder.on()) { if (!Recorder.sending) idle(); return; }
        boolean save = Recorder.car;
        Recorder.stop(this);
        Recorder.car = false;
        if (!save) { idle(); return; } // the dialog has the title and tags, so it does the saving
        File f = Recorder.take();
        if (f == null) {
            end();
            show(PlaybackState.STATE_NONE, "Too short", "Tap “Record” to try again");
            return;
        }
        Vault vault = new Vault(this);
        File entry;
        try {
            entry = Outbox.add(this, f.getName(), vault.voicePath(), Lib.voiceLine(f.getName(), "", Collections.emptyList()), "voice: " + f.getName());
        } catch (IOException e) {
            end();
            show(PlaybackState.STATE_ERROR, "Kept on the phone", e.getMessage());
            return;
        }
        Recorder.sending = true;
        show(PlaybackState.STATE_BUFFERING, "Saving…", "");
        new Thread(() -> {
            String error = null;
            boolean sent = false;
            try {
                sent = Outbox.send(this, entry);
            } catch (Exception e) { error = Vault.friendly(e); }
            String failed = error, ok = sent ? "Saved to your vault ✓" : "Saved on the phone, uploads later ✓";
            ui.post(() -> {
                Recorder.sending = false;
                if (Recorder.on()) return; // a new recording already owns the screen
                end();
                if (failed == null) show(PlaybackState.STATE_NONE, ok, "Tap “Record” for another");
                else show(PlaybackState.STATE_ERROR, "Kept on the phone", failed);
            });
        }).start();
    }

    void show(int state, String title, String sub) {
        boolean rec = state == PlaybackState.STATE_PLAYING;
        PlaybackState.Builder p = new PlaybackState.Builder()
                .setState(state, rec ? android.os.SystemClock.elapsedRealtime() - Recorder.started : 0, rec ? 1 : 0)
                .setActions(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | (rec ? PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP : 0));
        if (state == PlaybackState.STATE_ERROR) p.setErrorMessage(title + ". " + sub);
        session.setPlaybackState(p.build());
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, sub).build());
        if (rec) session.setActive(true);
    }
}
