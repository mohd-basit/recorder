package com.local.recorder;

import expo.modules.recordernative.R;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Speech to text with OpenAI's Whisper model (MIT licence) through whisper.cpp, run on the phone's
 * processor. The recording never leaves the phone; only the model file is downloaded once.
 */
final class Whisper {
    static {
        System.loadLibrary("transcribe");
    }

    interface Listener {
        void onProgress(int percent);

        void onSegment(long startMs, long endMs, String text);
    }

    static native long load(String path);

    static native void free(long ctx);

    static native void cancel();

    static native String run(long ctx, float[] audio16k, String language, boolean translate, int threads,
                             String prompt, Listener l);

    static native String system();

    /** The spoken language from the first 30 seconds ("hi", "en"...), or null. */
    static native String detect(long ctx, float[] audio16k, int threads);

    /** Id, size shown, file. Names and descriptions are in res (model_names, model_descs), same order. */
    static final String[][] MODELS = {
            {"base", "57 MB", "ggml-base-q5_1.bin"},
            {"small", "190 MB", "ggml-small-q5_1.bin"},
            // Whisper small fine-tuned on Hindi by vasista22 (IIT Madras, Apache-2.0), converted with
            // whisper.cpp's tools. Not on a download server: copied to the phone from the computer.
            {"hindi", "190 MB", "ggml-hindi-small-q5_1.bin", "local"},
    };

    static String name(Context c, int model) {
        return c.getResources().getStringArray(R.array.model_names)[model];
    }

    static String desc(Context c, int model) {
        return c.getResources().getStringArray(R.array.model_descs)[model];
    }

    static final int HINDI = 2;

    static boolean local(int model) {
        return MODELS[model].length > 3;
    }

    static final String BASE = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/";

    /** Language codes. "auto" works it out from the first 30 seconds. */
    static final String[] LANGUAGES = {
            "auto", "en", "hi", "ur", "pa", "bn", "mr", "gu", "ta", "te", "kn", "ml", "ne", "ar", "fa",
            "es", "fr", "de", "it", "pt", "ru", "tr", "zh", "ja", "ko", "id", "ms", "th", "vi", "nl",
            "pl", "uk", "sw",
    };

    /** The language's name in the phone's language ("Hindi", "हिन्दी"...); "auto" or none gives "Unknown". */
    static String languageName(Context c, String code) {
        if (code == null || code.equals("auto")) return c.getString(R.string.lang_unknown);
        java.util.Locale ui = java.util.Locale.getDefault();
        String n = java.util.Locale.forLanguageTag(code).getDisplayLanguage(ui);
        if (n == null || n.isEmpty()) return code;
        return n.substring(0, 1).toUpperCase(ui) + n.substring(1);
    }

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "models");
        d.mkdirs();
        return d;
    }

    static File file(Context c, int model) {
        if (local(model)) {   // put there over USB: Android/data/com.local.recorder/files/models
            File ext = c.getExternalFilesDir("models");
            if (ext != null) return new File(ext, MODELS[model][2]);
        }
        return new File(dir(c), MODELS[model][2]);
    }

    static boolean have(Context c, int model) {
        return file(c, model).length() > 1_000_000;
    }

    interface DownloadProgress {
        void at(long done, long total);
    }

    private static volatile boolean stopDownload;

    static void stopDownload() {
        stopDownload = true;
    }

    /** Downloads a model; a partial file is resumed next time. */
    static void download(Context c, int model, DownloadProgress p) throws Exception {
        stopDownload = false;
        File part = new File(dir(c), MODELS[model][2] + ".part");
        long have = part.exists() ? part.length() : 0;
        HttpURLConnection h = (HttpURLConnection) new URL(BASE + MODELS[model][2]).openConnection();
        h.setInstanceFollowRedirects(true);
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setRequestProperty("User-Agent", "Recorder/1.0");
        if (have > 0) h.setRequestProperty("Range", "bytes=" + have + "-");
        int code = h.getResponseCode();
        if (code == 200) have = 0;   // the server ignored the range: start again
        else if (code != 206) throw new Exception(c.getString(R.string.download_server_answered, code));
        long total = have + h.getContentLengthLong();
        try (InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(part, have > 0)) {
            byte[] buf = new byte[1 << 16];
            long done = have, last = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                if (stopDownload) throw new Exception("Stopped");
                out.write(buf, 0, n);
                done += n;
                if (done - last > 512 * 1024) {
                    last = done;
                    p.at(done, total);
                }
            }
            p.at(done, total);
        } finally {
            h.disconnect();
        }
        if (part.length() < total) throw new Exception(c.getString(R.string.download_cut_short));
        if (!part.renameTo(file(c, model))) throw new Exception(c.getString(R.string.couldnt_save_model));
    }
}
