package com.local.recorder;

import expo.modules.recordernative.R;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.IBinder;
import android.os.PowerManager;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Writes out recordings as text, one at a time, and keeps going with the screen off. */
public class TranscribeService extends Service {
    private static final String CHANNEL = "transcribing";

    static final class Job {
        long id;
        Uri uri;
        String title;
        String language;
        boolean english;
        int model;
    }

    private static final ArrayDeque<Job> queue = new ArrayDeque<>();
    static volatile Job current;
    static volatile int percent;
    static volatile String stage = "";
    static final List<Store.Line> live = new ArrayList<>();
    static volatile String lastError;
    static Runnable onChange;
    private static volatile boolean stopAll;

    static void add(Context c, Job j) {
        synchronized (queue) {
            for (Job q : queue) if (q.id == j.id) return;
            if (current != null && current.id == j.id) return;
            queue.add(j);
        }
        c.startForegroundService(new Intent(c, TranscribeService.class));
    }

    static boolean waiting(long id) {
        synchronized (queue) {
            for (Job q : queue) if (q.id == id) return true;
        }
        return false;
    }

    /** The recordings queued behind the current one. */
    static List<Double> waitingIds() {
        List<Double> out = new ArrayList<>();
        synchronized (queue) {
            for (Job q : queue) out.add((double) q.id);
        }
        return out;
    }

    /** Stops the one being written and anything waiting. */
    static void stop(long id) {
        synchronized (queue) {
            queue.removeIf(j -> j.id == id);
        }
        if (current != null && current.id == id) Whisper.cancel();
    }

    private Thread worker;
    private PowerManager.WakeLock wake;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.channel_transcribing), NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        // writing a transcript is on-phone media processing (Android 15+); before that, the data sync kind
        if (android.os.Build.VERSION.SDK_INT >= 35)
            startForeground(3, notification(getString(R.string.getting_ready), 0), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING);
        else if (android.os.Build.VERSION.SDK_INT >= 29)
            startForeground(3, notification(getString(R.string.getting_ready), 0), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(3, notification(getString(R.string.getting_ready), 0));
        if (worker == null) {
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "recorder:transcribe");
            wake.acquire(4 * 60 * 60 * 1000L);
            worker = new Thread(this::work, "transcribe");
            worker.start();
        }
        return START_NOT_STICKY;
    }

    private void work() {
        try {
            while (true) {
                Job j;
                synchronized (queue) {
                    j = queue.poll();
                }
                if (j == null) break;
                current = j;
                percent = 0;
                lastError = null;
                synchronized (live) {
                    live.clear();
                }
                tell(getString(R.string.opening_recording));
                try {
                    float[] pcm = Audio.decode(this, j.uri, f -> {
                        percent = Math.round(f * 4);
                        tell(getString(R.string.opening_recording));
                    });
                    int threads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
                    int model = j.model;
                    String lang = j.language;
                    boolean hindiReady = Whisper.have(this, Whisper.HINDI);
                    // Hindi and Hindi-English speech go to the model trained on Hindi; everything else to
                    // the general model. With "detect automatically", the general model listens to the
                    // first 30 seconds to decide.
                    if (hindiReady && !j.english && model != Whisper.HINDI) {
                        if ("auto".equals(lang)) {
                            use(model);
                            tell(getString(R.string.working_out_language));
                            String d = Whisper.detect(ctx, pcm, threads);
                            if (d != null) lang = d;
                        }
                        if ("hi".equals(lang) || "ur".equals(lang)) {
                            model = Whisper.HINDI;
                            lang = "hi";
                        }
                    }
                    if (model == Whisper.HINDI && "auto".equals(lang)) lang = "hi";
                    use(model);
                    Store.Transcript t = new Store.Transcript();
                    t.model = model;
                    t.english = j.english;
                    tell(getString(R.string.listening));
                    // Hindi in Devanagari: the general models often write Hindi in Urdu script unless
                    // shown some Devanagari first, so Hindi always gets a short Devanagari hint.
                    boolean hi = "hi".equals(lang);
                    String used = pass(ctx, pcm, lang, j.english, threads, hi ? HINDI_HINT : null, t);
                    if (used != null && "hi".equals(used) && !hi && !j.english && arabicScript(t)) {
                        tell(getString(R.string.writing_devanagari));
                        t.lines.clear();
                        used = pass(ctx, pcm, "hi", false, threads, HINDI_HINT, t);
                    }
                    android.util.Log.i("Transcribe", "model=" + model + " lang=" + lang + " used=" + used + " lines=" + t.lines.size()
                            + " seconds=" + pcm.length / 16000);
                    if (used == null) throw new Exception(getString(R.string.model_stopped));
                    if (t.lines.isEmpty()) throw new Exception(getString(R.string.no_speech));
                    {
                        Store.Transcript old = Store.read(this, j.id);   // keep "sent to Claude" and its date
                        if (old != null) {
                            t.sent = old.sent;
                            t.title = old.title;
                            t.date = old.date;
                        }
                        t.language = used;
                        Store.write(this, j.id, t);
                    }
                } catch (Throwable e) {
                    android.util.Log.e("Transcribe", "failed", e);
                    lastError = e.getMessage() == null ? getString(R.string.something_wrong) : e.getMessage();
                }
                current = null;
                tell("");
            }
        } finally {
            if (ctx != 0) Whisper.free(ctx);
            ctx = 0;
            loaded = -1;
            current = null;
            if (wake != null && wake.isHeld()) wake.release();
            worker = null;
            tell("");
            stopForeground(true);
            stopSelf();
        }
    }

    private long lastNote;

    private long ctx = 0;     // the model in memory (only the worker thread touches it)
    private int loaded = -1;

    /** Makes sure the given model is the one in memory (one at a time: the phone has 4 GB). */
    private void use(int model) throws Exception {
        if (loaded == model && ctx != 0) return;
        if (ctx != 0) Whisper.free(ctx);
        ctx = 0;
        loaded = -1;
        tell(getString(R.string.loading_model));
        ctx = Whisper.load(Whisper.file(this, model).getAbsolutePath());
        if (ctx == 0) throw new Exception(getString(R.string.model_didnt_load, Whisper.name(this, model)));
        loaded = model;
    }

    private static final String HINDI_HINT = "नमस्ते। आज हम हिंदी में बात कर रहे हैं। यह मीटिंग, काम और योजना के बारे में है, और सब कुछ देवनागरी लिपि में लिखा जाएगा।";

    /** True if most of the letters are Arabic script (Hindi written as Urdu). */
    private static boolean arabicScript(Store.Transcript t) {
        int ar = 0, dev = 0;
        for (Store.Line l : t.lines)
            for (int i = 0; i < l.text.length(); i++) {
                char c = l.text.charAt(i);
                if (c >= 0x0600 && c <= 0x06FF) ar++;
                else if (c >= 0x0900 && c <= 0x097F) dev++;
            }
        return ar > dev;
    }

    /** One pass of the model over the audio; lines go into t and show live. */
    private String pass(long ctx, float[] pcm, String lang, boolean english, int threads, String prompt, Store.Transcript t) {
        synchronized (live) {
            live.clear();
        }
        return Whisper.run(ctx, pcm, lang, english, threads, prompt, new Whisper.Listener() {
            @Override
            public void onProgress(int p) {
                percent = 4 + p * 96 / 100;
                tell(getString(R.string.writing_it_out));
            }

            @Override
            public void onSegment(long s, long e, String text) {
                Store.Line l = new Store.Line();
                l.start = s;
                l.end = e;
                l.text = text;
                t.lines.add(l);
                synchronized (live) {
                    live.add(l);
                }
                tell(getString(R.string.writing_it_out));
            }
        });
    }

    private void tell(String s) {
        stage = s;
        Runnable r = onChange;
        if (r != null) r.run();
        long now = System.currentTimeMillis();
        Job j = current;
        if (j != null && now - lastNote > 1000) {
            lastNote = now;
            getSystemService(NotificationManager.class).notify(3, notification(j.title, percent));
        }
    }

    private Notification notification(String title, int p) {
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.rec_ic_text)
                .setContentTitle(getString(R.string.notif_writing_out, title))
                .setContentText(getString(R.string.notif_progress, p))
                .setProgress(100, p, p == 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, getPackageManager().getLaunchIntentForPackage(getPackageName()),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
