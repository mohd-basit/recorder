package com.local.recorder;

import expo.modules.recordernative.R;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.MediaStore;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Records from the microphone into Recordings, and keeps going with the screen off. */
public class RecorderService extends Service {
    static final String START = "start", PAUSE = "pause", RESUME = "resume", STOP = "stop";
    private static final String CHANNEL = "recording";

    static boolean recording, paused;
    static long startedAt, pausedTotal, pausedAt;
    static String lastName;
    static Runnable onChange;
    private static RecorderService instance;

    private MediaRecorder rec;
    private Uri uri;
    private ParcelFileDescriptor fd;

    static long elapsed() {
        if (!recording) return 0;
        long now = paused ? pausedAt : SystemClock.elapsedRealtime();
        return now - startedAt - pausedTotal;
    }

    /** 0..1 */
    static float level() {
        try {
            return instance != null && instance.rec != null && !paused
                    ? Math.min(1f, (float) Math.sqrt(instance.rec.getMaxAmplitude() / 32767f)) : 0f;
        } catch (Exception e) {
            return 0f;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.state_recording), NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null ? null : i.getAction();
        if (START.equals(a)) begin();
        else if (PAUSE.equals(a) && recording && !paused) {
            rec.pause();
            paused = true;
            pausedAt = SystemClock.elapsedRealtime();
            notifyNow();
        } else if (RESUME.equals(a) && recording && paused) {
            rec.resume();
            pausedTotal += SystemClock.elapsedRealtime() - pausedAt;
            paused = false;
            notifyNow();
        } else if (STOP.equals(a)) {
            finishRecording();
        }
        tell();
        return START_NOT_STICKY;
    }

    private void begin() {
        if (recording) return;
        if (android.os.Build.VERSION.SDK_INT >= 30)
            startForeground(2, notification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        else startForeground(2, notification());
        lastName = getString(R.string.recording_name, new SimpleDateFormat("d MMM yyyy, HH.mm.ss", Locale.getDefault()).format(new Date()));
        ContentValues v = new ContentValues();
        v.put(MediaStore.Audio.Media.DISPLAY_NAME, lastName + ".m4a");
        v.put(MediaStore.Audio.Media.TITLE, lastName);
        v.put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4");
        v.put(MediaStore.Audio.Media.RELATIVE_PATH, "Recordings/");
        v.put(MediaStore.Audio.Media.IS_PENDING, 1);
        try {
            uri = getContentResolver().insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
            fd = getContentResolver().openFileDescriptor(uri, "w");
            rec = new MediaRecorder(this);
            rec.setAudioSource(MediaRecorder.AudioSource.MIC);   // tuned for voices
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            rec.setAudioSamplingRate(44100);
            rec.setAudioEncodingBitRate(128000);
            rec.setAudioChannels(1);
            rec.setOutputFile(fd.getFileDescriptor());
            rec.prepare();
            rec.start();
            recording = true;
            paused = false;
            pausedTotal = 0;
            startedAt = SystemClock.elapsedRealtime();
            notifyNow();
        } catch (Exception e) {
            cleanUp(false);
            stopForeground(true);
            stopSelf();
        }
    }

    private void finishRecording() {
        boolean ok = false;
        if (rec != null) {
            try {
                rec.stop();
                ok = elapsed() > 600;
            } catch (Exception ignored) {
            }
        }
        cleanUp(ok);
        stopForeground(true);
        stopSelf();
    }

    private void cleanUp(boolean keep) {
        if (rec != null) {
            rec.release();
            rec = null;
        }
        try {
            if (fd != null) fd.close();
        } catch (Exception ignored) {
        }
        fd = null;
        if (uri != null) {
            if (keep) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Audio.Media.IS_PENDING, 0);
                getContentResolver().update(uri, v, null, null);
                autoTranscribe(uri);
            } else {
                getContentResolver().delete(uri, null, null);
            }
        }
        uri = null;
        recording = false;
        paused = false;
    }

    /** Writes the new recording out as text straight away, if that's switched on and a model is ready. */
    private void autoTranscribe(android.net.Uri u) {
        android.content.SharedPreferences p = getSharedPreferences("recorder", MODE_PRIVATE);
        int model = p.getInt("model", 0);
        if (!p.getBoolean("auto", true) || !Whisper.have(this, model)) return;
        TranscribeService.Job j = new TranscribeService.Job();
        j.id = android.content.ContentUris.parseId(u);
        j.uri = u;
        j.title = lastName;
        j.language = p.getString("lang", "auto");
        j.model = model;
        TranscribeService.add(this, j);
    }

    @Override
    public void onDestroy() {
        if (recording) finishRecording();
        instance = null;
        tell();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    private void tell() {
        if (onChange != null) onChange.run();
    }

    private void notifyNow() {
        getSystemService(NotificationManager.class).notify(2, notification());
    }

    private PendingIntent act(String a, int code) {
        return PendingIntent.getService(this, code, new Intent(this, RecorderService.class).setAction(a),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification notification() {
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.rec_ic_mic)
                .setContentTitle(getString(paused ? R.string.recording_paused : R.string.state_recording))
                .setOngoing(true)
                .setUsesChronometer(!paused && recording)
                .setWhen(System.currentTimeMillis() - elapsed())
                .setShowWhen(!paused && recording)
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        getPackageManager().getLaunchIntentForPackage(getPackageName()).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .addAction(new Notification.Action.Builder(null, getString(paused ? R.string.resume : R.string.pause),
                        act(paused ? RESUME : PAUSE, 1)).build())
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop_and_save), act(STOP, 2)).build());
        return b.build();
    }
}
