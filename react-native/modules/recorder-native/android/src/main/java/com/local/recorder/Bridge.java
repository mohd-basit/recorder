package com.local.recorder;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The public face of the recording and transcribing code for the React Native screens. The classes
 * behind it are the Java app's, unchanged; this only turns their state into plain maps and lists.
 */
public final class Bridge {
    private Bridge() {
    }

    // ---- recordings and transcripts -------------------------------------------------------------

    public static List<Map<String, Object>> memos(Context c) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Store.Memo m : Store.memos(c)) {
            Map<String, Object> r = new HashMap<>();
            r.put("id", (double) m.id);
            r.put("uri", m.uri == null ? null : m.uri.toString());
            r.put("title", m.title);
            r.put("date", (double) m.date);
            r.put("duration", (double) m.duration);
            Store.Transcript t = Store.read(c, m.id);
            r.put("text", t == null ? null : t.plain());
            out.add(r);
        }
        return out;
    }

    public static Map<String, Object> transcript(Context c, long id) {
        Store.Transcript t = Store.read(c, id);
        if (t == null) return null;
        Map<String, Object> r = new HashMap<>();
        r.put("language", t.language);
        r.put("english", t.english);
        r.put("model", t.model);
        r.put("sent", (double) t.sent);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Store.Line l : t.lines) lines.add(line(l));
        r.put("lines", lines);
        return r;
    }

    private static Map<String, Object> line(Store.Line l) {
        Map<String, Object> m = new HashMap<>();
        m.put("start", (double) l.start);
        m.put("end", (double) l.end);
        m.put("text", l.text);
        return m;
    }

    /** Remembers when a transcript was first sent to Claude (and the recording's name, for after it's deleted). */
    public static void markSent(Context c, long id, String title, long date) {
        Store.Transcript t = Store.read(c, id);
        if (t == null || t.sent > 0) return;
        t.sent = System.currentTimeMillis();
        t.title = title;
        t.date = date;
        Store.write(c, id, t);
    }

    public static void deleteTranscript(Context c, long id) {
        Store.delete(c, id);
    }

    /** Recordings sent to Claude 30+ days ago are deleted; ones another app made are returned to ask about. */
    public static List<Uri> cleanUp(Context c) {
        return Store.cleanUp(c);
    }

    public static String languageName(Context c, String code) {
        return Whisper.languageName(c, code);
    }

    // ---- recording ------------------------------------------------------------------------------

    public static void record(Context c, String action) {
        Intent i = new Intent(c, RecorderService.class).setAction(action);
        if (RecorderService.START.equals(action)) c.startForegroundService(i);
        else c.startService(i);
    }

    public static boolean recording() {
        return RecorderService.recording;
    }

    // ---- transcribing ---------------------------------------------------------------------------

    public static void transcribe(Context c, long id, String uri, String title, String language, boolean english, int model) {
        TranscribeService.Job j = new TranscribeService.Job();
        j.id = id;
        j.uri = Uri.parse(uri);
        j.title = title;
        j.language = language;
        j.english = english;
        j.model = model;
        TranscribeService.lastError = null;
        TranscribeService.add(c, j);
    }

    public static void stopTranscribe(long id) {
        TranscribeService.stop(id);
    }

    // ---- speech models --------------------------------------------------------------------------

    public static List<Map<String, Object>> models(Context c) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < Whisper.MODELS.length; i++) {
            Map<String, Object> m = new HashMap<>();
            m.put("size", Whisper.MODELS[i][1]);
            m.put("have", Whisper.have(c, i));
            m.put("local", Whisper.local(i));
            out.add(m);
        }
        return out;
    }

    static volatile int downloading = -1;
    static volatile long dlDone, dlTotal;
    static volatile String dlResult;   // null while running; "" when it finished; otherwise the error

    public static void download(Context c, int model) {
        if (downloading >= 0) return;
        downloading = model;
        dlDone = 0;
        dlTotal = 0;
        dlResult = null;
        Context app = c.getApplicationContext();
        new Thread(() -> {
            String err = "";
            try {
                Whisper.download(app, model, (done, total) -> {
                    dlDone = done;
                    dlTotal = total;
                });
            } catch (java.io.IOException e) {
                // No connection, unknown host, timeout: say so in plain words, not the raw error.
                err = app.getString(expo.modules.recordernative.R.string.download_no_connection);
            } catch (Exception e) {
                err = e.getMessage() == null ? "?" : e.getMessage();
            }
            dlResult = err;
            downloading = -1;
        }, "model-download").start();
    }

    public static void stopDownload() {
        Whisper.stopDownload();
    }

    public static boolean removeModel(Context c, int model) {
        return Whisper.file(c, model).delete();
    }

    // ---- everything the screens poll ------------------------------------------------------------

    public static Map<String, Object> status() {
        Map<String, Object> s = new HashMap<>();
        s.put("recording", RecorderService.recording);
        s.put("paused", RecorderService.paused);
        s.put("elapsed", (double) RecorderService.elapsed());
        s.put("level", (double) RecorderService.level());
        TranscribeService.Job cur = TranscribeService.current;
        s.put("current", cur == null ? null : (double) cur.id);
        s.put("percent", TranscribeService.percent);
        s.put("stage", TranscribeService.stage);
        s.put("error", TranscribeService.lastError);
        List<Map<String, Object>> live = new ArrayList<>();
        synchronized (TranscribeService.live) {
            if (cur != null) for (Store.Line l : TranscribeService.live) live.add(line(l));
        }
        s.put("live", live);
        s.put("waiting", TranscribeService.waitingIds());
        s.put("downloading", downloading);
        s.put("dlDone", (double) dlDone);
        s.put("dlTotal", (double) dlTotal);
        s.put("dlResult", dlResult);
        return s;
    }

    /** Called once the screens have shown the download's result. */
    public static void clearDownloadResult() {
        dlResult = null;
    }
}
