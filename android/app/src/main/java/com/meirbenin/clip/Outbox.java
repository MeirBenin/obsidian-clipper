package com.meirbenin.clip;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Everything you save waits here, one small file each, until it is in the vault.
 * The dialog tries at once. If that fails, Android runs this job when there is a connection, also after a restart.
 */
public class Outbox extends JobService {
    private static File dir(Context c) { return new File(c.getFilesDir(), "outbox"); }

    /** For a recording, name is its audio file. The audio itself stays where it is. */
    static File add(Context c, String name, String path, String line, String message) throws IOException {
        dir(c).mkdirs();
        File entry = new File(dir(c), name + ".json"), tmp = new File(dir(c), name + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(new JSONObject().put("path", path).put("line", line).put("message", message).toString().getBytes(UTF_8));
            out.getFD().sync();
        } catch (JSONException e) { throw new IOException(e); }
        if (!tmp.renameTo(entry)) throw new IOException("Cannot write to the phone storage.");
        schedule(c); // before the first try, so a closed app does not lose it
        return entry;
    }

    static boolean has(Context c, String name) { return new File(dir(c), name + ".json").exists(); }

    static File[] waiting(Context c) {
        File[] all = dir(c).listFiles((d, n) -> n.endsWith(".json"));
        if (all == null) return new File[0];
        Arrays.sort(all);
        return all;
    }

    static void schedule(Context c) {
        c.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(1, new ComponentName(c, Outbox.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build());
    }

    /** True: in the vault. False: no connection, it uploads later. Throws when GitHub refuses it; then it leaves the queue and the caller still has it. */
    static synchronized boolean send(Context c, File entry) throws Exception {
        try {
            deliver(c, entry);
            return true;
        } catch (Exception e) {
            if (Vault.offline(e)) return false;
            entry.delete();
            throw e;
        }
    }

    /** Safe to repeat: audio and lines that already arrived are not added twice. */
    // ponytail: one lock, so a save in the dialog waits for the upload that is running now.
    private static synchronized void deliver(Context c, File entry) throws Exception {
        if (!entry.exists()) return; // the other thread sent it
        JSONObject j = new JSONObject(new String(Files.readAllBytes(entry.toPath()), UTF_8));
        String path = j.getString("path"), name = entry.getName().replace(".json", "");
        Vault vault = new Vault(c);
        File audio = new File(c.getFilesDir(), name);
        if (audio.exists()) vault.upload(Lib.voiceFile(path, name), audio); // audio first, then its line
        vault.append(path, j.getString("line"), j.getString("message"));
        audio.delete();
        entry.delete();
    }

    @Override
    public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            boolean again = false;
            for (File f : waiting(this)) {
                try {
                    deliver(this, f);
                } catch (Exception e) {
                    again = true;
                    if (Vault.offline(e)) break;
                }
            }
            jobFinished(p, again);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) { return true; }
}
