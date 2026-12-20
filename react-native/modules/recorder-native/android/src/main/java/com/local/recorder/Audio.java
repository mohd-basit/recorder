package com.local.recorder;

import expo.modules.recordernative.R;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/** Decodes a recording to 16 kHz mono, the form Whisper listens to. */
final class Audio {
    private Audio() {
    }

    static final int RATE = 16000;

    interface Progress {
        void at(float fraction);
    }

    static float[] decode(Context c, Uri uri, Progress p) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(c, uri, null);
        int track = -1;
        MediaFormat fmt = null;
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            String m = f.getString(MediaFormat.KEY_MIME);
            if (m != null && m.startsWith("audio/")) {
                track = i;
                fmt = f;
                break;
            }
        }
        if (track < 0) throw new Exception(c.getString(R.string.no_sound));
        ex.selectTrack(track);
        long durUs = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0;
        MediaCodec dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
        dec.configure(fmt, null, null, 0);
        dec.start();
        int inRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        int ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        float[] out = new float[durUs > 0 ? (int) (durUs / 1e6 * RATE) + RATE : RATE * 600];
        int n = 0;
        double step = (double) inRate / RATE, pos = 0;
        double acc = 0;
        int accN = 0;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean inDone = false, outDone = false;
        while (!outDone) {
            if (!inDone) {
                int ib = dec.dequeueInputBuffer(10000);
                if (ib >= 0) {
                    ByteBuffer b = dec.getInputBuffer(ib);
                    int sz = ex.readSampleData(b, 0);
                    if (sz < 0) {
                        dec.queueInputBuffer(ib, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inDone = true;
                    } else {
                        dec.queueInputBuffer(ib, 0, sz, ex.getSampleTime(), 0);
                        ex.advance();
                    }
                }
            }
            int ob = dec.dequeueOutputBuffer(info, 10000);
            if (ob == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat f = dec.getOutputFormat();
                ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                inRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                step = (double) inRate / RATE;
            } else if (ob >= 0) {
                ByteBuffer b = dec.getOutputBuffer(ob);
                b.position(info.offset);
                b.limit(info.offset + info.size);
                ShortBuffer s = b.order(ByteOrder.nativeOrder()).asShortBuffer();
                int frames = s.remaining() / Math.max(1, ch);
                for (int i = 0; i < frames; i++) {
                    float v = 0;
                    for (int k = 0; k < ch; k++) v += s.get(i * ch + k);
                    acc += v / ch / 32768f;
                    accN++;
                    pos += 1;
                    if (pos >= step) {
                        pos -= step;
                        if (n >= out.length) out = java.util.Arrays.copyOf(out, out.length * 2);
                        out[n++] = (float) (acc / accN);
                        acc = 0;
                        accN = 0;
                    }
                }
                dec.releaseOutputBuffer(ob, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                if (p != null && durUs > 0) p.at(Math.min(1f, info.presentationTimeUs / (float) durUs));
            }
        }
        dec.stop();
        dec.release();
        ex.release();
        return java.util.Arrays.copyOf(out, n);
    }
}
