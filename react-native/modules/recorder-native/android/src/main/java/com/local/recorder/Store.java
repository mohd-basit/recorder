package com.local.recorder;

import expo.modules.recordernative.R;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Recordings come from the phone's Recordings folder; transcripts are kept privately inside the app. */
final class Store {
    private Store() {
    }

    static final class Memo {
        long id;
        Uri uri;
        String title;
        long date, duration;
    }

    static final class Line {
        long start, end;
        String text;
    }

    static final class Transcript {
        String language = "auto";
        boolean english;     // translated to English
        int model;
        long sent;           // when the transcript was sent to Claude (0 = not sent)
        String title;        // kept so the transcript still shows after its recording is deleted
        long date;
        final List<Line> lines = new ArrayList<>();

        String plain() {
            StringBuilder b = new StringBuilder();
            for (Line l : lines) {
                String t = l.text.trim();
                if (t.isEmpty()) continue;
                if (b.length() > 0) b.append(' ');
                b.append(t);
            }
            return b.toString();
        }
    }

    /** Voice recordings, newest first. Guitar practice sessions are left to the Guitar app. */
    static List<Memo> memos(Context c) {
        List<Memo> out = new ArrayList<>();
        try (Cursor q = c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.DATE_ADDED,
                        MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DISPLAY_NAME},
                "(" + MediaStore.Audio.Media.RELATIVE_PATH + " LIKE 'Recordings/%' OR " + MediaStore.Audio.Media.RELATIVE_PATH
                        + " LIKE 'Music/Recordings/%') AND " + MediaStore.Audio.Media.RELATIVE_PATH + " NOT LIKE 'Recordings/Practice/%'",
                null, MediaStore.Audio.Media.DATE_ADDED + " DESC")) {
            while (q != null && q.moveToNext()) {
                Memo m = new Memo();
                m.id = q.getLong(0);
                m.uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, m.id);
                // The file name, not the title tag: Android rescans a renamed file and resets its title.
                String file = q.getString(4);
                m.title = file != null ? file.replaceAll("\\.[^.]+$", "") : null;
                if (m.title == null || m.title.isEmpty()) m.title = q.getString(1);
                m.date = q.getLong(2) * 1000;
                m.duration = q.getLong(3);
                out.add(m);
            }
        } catch (Exception ignored) {
        }
        // Transcripts whose recording was deleted after being sent to Claude: text only.
        java.util.Set<Long> have = new java.util.HashSet<>();
        for (Memo m : out) have.add(m.id);
        File[] fs = new File(c.getFilesDir(), "transcripts").listFiles();
        if (fs != null) for (File f : fs) {
            try {
                long id = Long.parseLong(f.getName().replace(".txt", ""));
                if (have.contains(id)) continue;
                Transcript t = read(c, id);
                if (t == null || t.sent == 0 || t.title == null) continue;
                Memo m = new Memo();
                m.id = id;
                m.title = t.title;
                m.date = t.date;
                m.duration = t.lines.isEmpty() ? 0 : t.lines.get(t.lines.size() - 1).end;
                out.add(m);
            } catch (Exception ignored) {
            }
        }
        out.sort((a, b) -> Long.compare(b.date, a.date));
        return out;
    }

    static final long KEEP_AFTER_SENDING = 30L * 24 * 60 * 60 * 1000;

    /** The transcript as text for Claude: title, date and timestamped lines. */
    static String forClaude(Context c, Memo m, Transcript t) {
        StringBuilder b = new StringBuilder();
        b.append(c.getString(R.string.claude_meeting, m.title)).append('\n');
        b.append(android.text.format.DateUtils.formatDateTime(c, m.date, android.text.format.DateUtils.FORMAT_SHOW_DATE
                | android.text.format.DateUtils.FORMAT_SHOW_TIME | android.text.format.DateUtils.FORMAT_SHOW_YEAR)).append('\n');
        b.append(c.getString(R.string.claude_transcript_header)).append("\n\n");
        for (Line l : t.lines) {
            String x = l.text.trim();
            if (x.isEmpty()) continue;
            long s = l.start / 1000;
            b.append('[').append(s / 60).append(':').append(String.format(java.util.Locale.ROOT, "%02d", s % 60)).append("] ").append(x).append('\n');
        }
        return b.toString();
    }

    /**
     * Deletes recordings whose transcript was sent to Claude 30 or more days ago. Recordings this app
     * made go straight away; ones another app made need the user's OK, so they are returned.
     */
    static List<Uri> cleanUp(Context c) {
        List<Uri> ask = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Memo m : memos(c)) {
            if (m.uri == null) continue;
            Transcript t = read(c, m.id);
            if (t == null || t.sent == 0 || now - t.sent < KEEP_AFTER_SENDING) continue;
            if (t.title == null) {
                t.title = m.title;
                t.date = m.date;
                write(c, m.id, t);
            }
            try {
                if (c.getContentResolver().delete(m.uri, null, null) == 0) ask.add(m.uri);
            } catch (SecurityException e) {
                ask.add(m.uri);
            }
        }
        return ask;
    }

    private static File file(Context c, long id) {
        File d = new File(c.getFilesDir(), "transcripts");
        d.mkdirs();
        return new File(d, id + ".txt");
    }

    static boolean has(Context c, long id) {
        return file(c, id).exists();
    }

    static Transcript read(Context c, long id) {
        File f = file(c, id);
        if (!f.exists()) return null;
        try {
            Transcript t = new Transcript();
            for (String s : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                if (s.startsWith("#lang=")) t.language = s.substring(6);
                else if (s.startsWith("#english=")) t.english = s.endsWith("1");
                else if (s.startsWith("#model=")) t.model = Integer.parseInt(s.substring(7));
                else if (s.startsWith("#sent=")) t.sent = Long.parseLong(s.substring(6));
                else if (s.startsWith("#title=")) t.title = s.substring(7);
                else if (s.startsWith("#date=")) t.date = Long.parseLong(s.substring(6));
                else {
                    String[] p = s.split("\t", 3);
                    if (p.length < 3) continue;
                    Line l = new Line();
                    l.start = Long.parseLong(p[0]);
                    l.end = Long.parseLong(p[1]);
                    l.text = p[2];
                    t.lines.add(l);
                }
            }
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    static void write(Context c, long id, Transcript t) {
        StringBuilder b = new StringBuilder();
        b.append("#lang=").append(t.language).append('\n');
        b.append("#english=").append(t.english ? 1 : 0).append('\n');
        b.append("#model=").append(t.model).append('\n');
        if (t.sent > 0) b.append("#sent=").append(t.sent).append('\n');
        if (t.title != null) b.append("#title=").append(t.title.replace('\n', ' ')).append('\n');
        if (t.date > 0) b.append("#date=").append(t.date).append('\n');
        for (Line l : t.lines)
            b.append(l.start).append('\t').append(l.end).append('\t').append(l.text.replace('\n', ' ')).append('\n');
        try (FileOutputStream o = new FileOutputStream(file(c, id))) {
            o.write(b.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    static void delete(Context c, long id) {
        //noinspection ResultOfMethodCallIgnored
        file(c, id).delete();
    }
}
