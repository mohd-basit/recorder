package com.local.recorder;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import android.net.Uri;
import java.util.Locale;
import java.util.Map;

/** Voice recordings with transcripts in Hindi, English and many more languages, written on the phone. */
public class RecorderActivity extends Base {
    private static final int REQ_MIC = 1, REQ_READ = 2, REQ_DELETE = 3, REQ_CLEAN = 47, REQ_WRITE = 4;
    private static final int LIST = 0, DETAIL = 1, SETTINGS = 2;

    private SharedPreferences prefs;
    private String query = "";
    private List<Store.Memo> memos = new ArrayList<>();
    private final Map<Long, String> texts = new HashMap<>();
    private LinearLayout list;
    private Store.Memo open;

    // bottom record panel
    private LinearLayout panel;
    private TextView panelTime, panelState;
    private View panelLevel;

    // player
    private MediaPlayer player;
    private long playing = -1;
    private SeekBar seek;
    private TextView posText, durText;
    private ViewGroup lineBox;
    private ImageViewHolder playBtn;

    // transcript progress on the open recording
    private ProgressBar tProgress;
    private TextView tStage;
    private LinearLayout tLive;
    private int liveShown;

    // model download
    private volatile int downloading = -1;
    private volatile long dlDone, dlTotal;

    private static final class ImageViewHolder {
        android.widget.ImageView v;
        View box;
    }

    @Override
    String[] tabs() {
        return new String[0];
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("recorder", MODE_PRIVATE);
        buildPanel();
        show(LIST);
        if (prefs.getBoolean("autodel", true)) new Thread(() -> {
            List<Uri> ask = Store.cleanUp(this);
            main.post(() -> {
                if (tab == LIST) show(LIST);
                if (ask.isEmpty()) return;
                try {   // recordings made by another app: Android asks the user once
                    startIntentSenderForResult(MediaStore.createDeleteRequest(getContentResolver(), ask).getIntentSender(),
                            REQ_CLEAN, null, 0, 0, 0);
                } catch (Exception ignored) {
                }
            });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        RecorderService.onChange = () -> main.post(() -> {
            updatePanel();
            if (tab == LIST) show(LIST);
        });
        TranscribeService.onChange = () -> main.post(this::transcribeChanged);
        main.post(tick);
        updatePanel();
        if (tab == LIST) show(LIST);
    }

    @Override
    protected void onPause() {
        super.onPause();
        RecorderService.onChange = null;
        TranscribeService.onChange = null;
        main.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        releasePlayer();
        super.onDestroy();
    }

    @Override
    void show(int t) {
        tab = t;
        page.removeAllViews();
        lineBox = null;
        tProgress = null;
        tLive = null;
        seek = null;
        if (t == LIST) listScreen();
        else if (t == DETAIL) detail();
        else settings();
        // The record button belongs to the list; settings stay clean unless a recording is running.
        if (panel != null) panel.setVisibility((t == SETTINGS || t == DETAIL) && !RecorderService.recording ? View.GONE : View.VISIBLE);
    }

    private void go(int t) {
        scroll.scrollTo(0, 0);
        show(t);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        boolean ok = res.length > 0 && res[0] == 0;
        if (req == REQ_MIC && ok) startRecording();
        show(tab);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DELETE && res == RESULT_OK && open != null) {
            Store.delete(this, open.id);
            releasePlayer();
            back = null;
            go(LIST);
        } else if (req == REQ_CLEAN) {
            show(tab);
        } else if (req == REQ_WRITE && res == RESULT_OK && pendingName != null && open != null) {
            rename(pendingName);
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updatePanel();
            updatePlayer();
            if (downloading >= 0 && tab == SETTINGS) show(SETTINGS);
            boolean busy = RecorderService.recording || (player != null && player.isPlaying()) || downloading >= 0;
            main.postDelayed(this, RecorderService.recording ? 100 : busy ? 300 : 1000);
        }
    };

    private boolean canRead() {
        return checkSelfPermission(readPerm()) == 0;
    }

    /** Android 13+ asks for audio files only; older versions ask for storage. */
    static String readPerm() {
        return android.os.Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_AUDIO"
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    static String time(long ms) {
        long s = ms / 1000;
        if (s >= 3600) return s / 3600 + ":" + String.format(Locale.ROOT, "%02d:%02d", s / 60 % 60, s % 60);
        return s / 60 + ":" + String.format(Locale.ROOT, "%02d", s % 60);
    }

    // ---- the record panel at the bottom ----------------------------------------------------------

    private void buildPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setBackground(round(0xFF111111, px(24)));
        panel.setPadding(px(16), px(14), px(16), px(18));
        panelTime = text("", 34, FG);
        panelTime.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        panelTime.setGravity(Gravity.CENTER);
        panel.addView(panelTime);
        panelState = text("", 13, DIM);
        panelState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panelState.setGravity(Gravity.CENTER);
        panel.addView(panelState);
        FrameLayout meter = new FrameLayout(this);
        meter.setBackground(round(CARD2, px(3)));
        panelLevel = new View(this);
        panelLevel.setBackground(round(BAD, px(3)));
        meter.addView(panelLevel, new FrameLayout.LayoutParams(0, -1));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(px(200), px(5));
        ml.setMargins(0, px(10), 0, px(14));
        panel.addView(meter, ml);
        LinearLayout btns = new LinearLayout(this);
        btns.setGravity(Gravity.CENTER);
        panel.addView(btns);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, -2);
        column.addView(panel, pl);
        drawButtons();
    }

    private void drawButtons() {
        LinearLayout btns = (LinearLayout) panel.getChildAt(3);
        btns.removeAllViews();
        boolean on = RecorderService.recording;
        LinearLayout pause = new LinearLayout(this);
        pause.setGravity(Gravity.CENTER);
        pause.setBackground(oval(CARD2));
        pause.addView(icon(RecorderService.paused ? R.drawable.ic_mic : R.drawable.ic_pause, FG, 24));
        pause.setContentDescription(getString(RecorderService.paused ? R.string.resume : R.string.pause));
        pause.setOnClickListener(v -> startService(new Intent(this, RecorderService.class)
                .setAction(RecorderService.paused ? RecorderService.RESUME : RecorderService.PAUSE)));
        pause.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        btns.addView(pause, new LinearLayout.LayoutParams(px(54), px(54)));

        FrameLayout ring = new FrameLayout(this);
        GradientDrawable rg = new GradientDrawable();
        rg.setShape(GradientDrawable.OVAL);
        rg.setStroke(px(4), 0xFFDDDDDD);
        ring.setBackground(rg);
        View dot = new View(this);
        dot.setBackground(on ? round(BAD, px(7)) : oval(BAD));
        int ds = on ? 30 : 58;
        ring.addView(dot, new FrameLayout.LayoutParams(px(ds), px(ds), Gravity.CENTER));
        ring.setContentDescription(getString(on ? R.string.stop_and_save : R.string.start_recording));
        ring.setOnClickListener(v -> {
            if (RecorderService.recording) {
                startService(new Intent(this, RecorderService.class).setAction(RecorderService.STOP));
                Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show();
            } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != 0) {
                requestPermissions(android.os.Build.VERSION.SDK_INT >= 33
                        // the notification is how you see and stop a recording from anywhere
                        ? new String[]{Manifest.permission.RECORD_AUDIO, "android.permission.POST_NOTIFICATIONS"}
                        : new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            } else startRecording();
        });
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(px(74), px(74));
        rl.setMarginStart(px(30));
        rl.setMarginEnd(px(30));
        btns.addView(ring, rl);
        btns.addView(new View(this), new LinearLayout.LayoutParams(px(54), px(54)));
    }

    private void startRecording() {
        releasePlayer();
        startForegroundService(new Intent(this, RecorderService.class).setAction(RecorderService.START));
    }

    private boolean panelWasOn;

    private void updatePanel() {
        boolean on = RecorderService.recording;
        if (on != panelWasOn || (on && !panelState.getText().toString().equals(getString(RecorderService.paused ? R.string.state_paused : R.string.state_recording)))) {
            panelWasOn = on;
            drawButtons();
        }
        panelTime.setVisibility(on ? View.VISIBLE : View.GONE);
        panelState.setVisibility(on ? View.VISIBLE : View.GONE);
        ((View) panelLevel.getParent()).setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) return;
        String t = time(RecorderService.elapsed());
        if (!t.contentEquals(panelTime.getText())) panelTime.setText(t);
        String st = getString(RecorderService.paused ? R.string.state_paused : R.string.state_recording);
        if (!st.contentEquals(panelState.getText())) {
            panelState.setText(st);
            panelState.setTextColor(RecorderService.paused ? DIM : BAD);
        }
        int w = Math.round(px(200) * RecorderService.level());
        ViewGroup.LayoutParams lp = panelLevel.getLayoutParams();
        if (lp.width != w) {
            lp.width = w;
            panelLevel.setLayoutParams(lp);
        }
    }

    // ---- list ------------------------------------------------------------------------------------

    private void listScreen() {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPaddingRelative(px(20), px(20), px(12), 0);
        TextView h = text(getString(R.string.recordings), 30, FG);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageView gear = icon(R.drawable.ic_tune, DIM, 24);
        gear.setPadding(px(10), px(10), px(10), px(10));
        gear.setLayoutParams(new LinearLayout.LayoutParams(px(48), px(48)));
        gear.setContentDescription(getString(R.string.transcript_settings));
        gear.setOnClickListener(v -> {
            back = () -> go(LIST);
            go(SETTINGS);
        });
        head.addView(gear);
        page.addView(head);
        if (!canRead()) {
            page.addView(new View(this), new LinearLayout.LayoutParams(1, px(14)));
            askAccess(getString(R.string.read_access_why),
                    readPerm(), REQ_READ);
            return;
        }
        EditText q = new EditText(this);
        q.setHint(R.string.search_hint);
        q.setText(query);
        q.setSingleLine(true);
        q.setTextSize(15);
        q.setTextColor(FG);
        q.setHintTextColor(HINT);
        q.setBackground(round(CARD2, px(14)));
        q.setPadding(px(16), 0, px(16), 0);
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        q.setContentDescription(getString(R.string.search_hint));
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(-1, px(48));
        ql.setMargins(px(16), px(12), px(16), px(6));
        page.addView(q, ql);
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(Editable s) {
                query = s.toString();
                fill();
            }
        });
        q.setOnEditorActionListener((v, id, e) -> {
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(), 0);
            return true;
        });
        if (!Whisper.have(this, 0) && !Whisper.have(this, 1)) {
            LinearLayout c = card();
            c.setPadding(px(16), px(14), px(16), px(14));
            TextView t = text(getString(R.string.setup_promo), 14, TEXT);
            t.setLineSpacing(0, 1.2f);
            c.addView(t);
            TextView b = pill(getString(R.string.set_up_transcripts), true, v -> {
                back = () -> go(LIST);
                go(SETTINGS);
            });
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
            bl.topMargin = px(12);
            c.addView(b, bl);
            page.addView(new View(this), new LinearLayout.LayoutParams(1, px(6)));
        }
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(px(16), px(4), px(16), 0);
        page.addView(list);
        new Thread(() -> {
            List<Store.Memo> l = Store.memos(this);
            Map<Long, String> tx = new HashMap<>();
            for (Store.Memo m : l) {
                Store.Transcript t = Store.read(this, m.id);
                if (t != null) tx.put(m.id, t.plain());
            }
            main.post(() -> {
                if (tab != LIST) return;
                memos = l;
                texts.clear();
                texts.putAll(tx);
                fill();
            });
        }).start();
    }

    private void fill() {
        if (list == null) return;
        list.removeAllViews();
        String q = query.trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (Store.Memo m : memos) {
            String said = texts.get(m.id);
            boolean hit = q.isEmpty() || m.title.toLowerCase(Locale.ROOT).contains(q)
                    || (said != null && said.toLowerCase(Locale.ROOT).contains(q));
            if (!hit) continue;
            if (shown > 0) {
                View d = new View(this);
                d.setBackgroundColor(LINE);
                list.addView(d, new LinearLayout.LayoutParams(-1, 1));
            }
            list.addView(memoRow(m, said, q));
            shown++;
        }
        if (shown == 0) {
            TextView t = text(q.isEmpty() ? getString(R.string.no_recordings)
                    : getString(R.string.nothing_matches, query.trim()), 14, DIM);
            t.setPadding(px(4), px(20), px(4), 0);
            list.addView(t);
        }
    }

    private View memoRow(Store.Memo m, String said, String q) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(px(4), px(12), px(4), px(12));
        TextView n = text(m.title, 16, FG);
        n.setTypeface(Typeface.DEFAULT_BOLD);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(n);
        LinearLayout meta = new LinearLayout(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        meta.addView(text(DateUtils.getRelativeTimeSpanString(m.date).toString(), 13, DIM), new LinearLayout.LayoutParams(0, -2, 1));
        TranscribeService.Job cur = TranscribeService.current;
        if (cur != null && cur.id == m.id) meta.addView(text(getString(R.string.writing_out_percent, TranscribeService.percent) + "  ", 12, accent));
        else if (TranscribeService.waiting(m.id)) meta.addView(text(getString(R.string.waiting_to_write_out) + "  ", 12, DIM));
        meta.addView(text(time(m.duration), 13, HINT));
        r.addView(meta);
        if (said != null && !said.isEmpty()) {
            String s = said;
            if (!q.isEmpty()) {
                int at = said.toLowerCase(Locale.ROOT).indexOf(q);
                if (at > 40) s = "…" + said.substring(at - 30);
            }
            TextView t = text(s, 13, TEXT);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(0, px(4), 0, 0);
            r.addView(t);
        }
        r.setContentDescription(m.title + ", " + time(m.duration));
        r.setOnClickListener(v -> {
            open = m;
            back = () -> {
                releasePlayer();
                go(LIST);
            };
            go(DETAIL);
        });
        return r;
    }

    // ---- one recording ---------------------------------------------------------------------------

    private void detail() {
        Store.Memo m = open;
        if (m == null) {
            go(LIST);
            return;
        }
        subTitle(getString(R.string.recordings), m.title);
        TextView meta = text(DateUtils.formatDateTime(this, m.date, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME
                | DateUtils.FORMAT_SHOW_YEAR) + " · " + time(m.duration), 13, DIM);
        meta.setPadding(px(20), px(4), px(20), 0);
        page.addView(meta);
        if (m.uri == null) {
            note(getString(R.string.deleted_note));
            transcriptSection();
            LinearLayout da = hrow(18);
            da.addView(pill(getString(R.string.delete_transcript), false, v -> new android.app.AlertDialog.Builder(this,
                    android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(R.string.delete_transcript_title)
                    .setMessage(R.string.delete_transcript_msg)
                    .setPositiveButton(R.string.delete, (d, w) -> {
                        Store.delete(this, m.id);
                        back = null;
                        go(LIST);
                    })
                    .setNegativeButton(R.string.cancel, null).show()));
            return;
        }

        // player
        LinearLayout pc = card();
        pc.setPadding(px(16), px(12), px(16), px(12));
        LinearLayout.LayoutParams pcl = (LinearLayout.LayoutParams) pc.getLayoutParams();
        pcl.topMargin = px(16);
        seek = new SeekBar(this);
        seek.setMax((int) Math.max(1, m.duration));
        seek.setProgressTintList(ColorStateList.valueOf(FG));
        seek.setThumbTintList(ColorStateList.valueOf(FG));
        seek.setContentDescription(getString(R.string.position));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) {
                    ensurePlayer();
                    if (player != null) player.seekTo(p);
                    posText.setText(time(p));
                }
            }

            public void onStartTrackingTouch(SeekBar s) {
            }

            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        pc.addView(seek);
        LinearLayout times = new LinearLayout(this);
        times.setPadding(px(4), 0, px(4), 0);
        posText = text("0:00", 12, DIM);
        times.addView(posText, new LinearLayout.LayoutParams(0, -2, 1));
        durText = text(time(m.duration), 12, DIM);
        times.addView(durText);
        pc.addView(times);
        LinearLayout ctl = new LinearLayout(this);
        ctl.setGravity(Gravity.CENTER);
        ctl.setPadding(0, px(8), 0, 0);
        TextView back15 = text("−15", 16, FG);
        back15.setGravity(Gravity.CENTER);
        back15.setContentDescription(getString(R.string.back_15));
        back15.setOnClickListener(v -> skip(-15000));
        ctl.addView(back15, new LinearLayout.LayoutParams(px(64), px(54)));
        playBtn = new ImageViewHolder();
        FrameLayout pb = new FrameLayout(this);
        pb.setBackground(oval(FG));
        playBtn.v = icon(player != null && player.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play, Color.BLACK, 30);
        pb.addView(playBtn.v, new FrameLayout.LayoutParams(px(30), px(30), Gravity.CENTER));
        pb.setContentDescription(getString(player != null && player.isPlaying() ? R.string.pause : R.string.play));
        playBtn.box = pb;
        pb.setOnClickListener(v -> togglePlay());
        LinearLayout.LayoutParams pbl = new LinearLayout.LayoutParams(px(62), px(62));
        pbl.setMarginStart(px(22));
        pbl.setMarginEnd(px(22));
        ctl.addView(pb, pbl);
        TextView fwd15 = text("+15", 16, FG);
        fwd15.setGravity(Gravity.CENTER);
        fwd15.setContentDescription(getString(R.string.forward_15));
        fwd15.setOnClickListener(v -> skip(15000));
        ctl.addView(fwd15, new LinearLayout.LayoutParams(px(64), px(54)));
        pc.addView(ctl);

        LinearLayout acts = hrow(14);
        acts.addView(pill(getString(R.string.share), false, v -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                .setType("audio/*").putExtra(Intent.EXTRA_STREAM, m.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), getString(R.string.share)))));
        acts.addView(gap(8));
        acts.addView(pill(getString(R.string.rename), false, v -> askRename()));
        acts.addView(gap(8));
        acts.addView(pill(getString(R.string.delete), false, v -> {
            try {
                startIntentSenderForResult(MediaStore.createDeleteRequest(getContentResolver(),
                        Collections.singletonList(m.uri)).getIntentSender(), REQ_DELETE, null, 0, 0, 0);
            } catch (Exception e) {
                Toast.makeText(this, R.string.couldnt_delete, Toast.LENGTH_SHORT).show();
            }
        }));

        transcriptSection();
        updatePlayer();
    }

    private void transcriptSection() {
        Store.Memo m = open;
        header(getString(R.string.transcript));
        TranscribeService.Job cur = TranscribeService.current;
        boolean busy = cur != null && cur.id == m.id;
        if (busy || TranscribeService.waiting(m.id)) {
            tStage = text(busy ? getString(R.string.stage_percent, TranscribeService.stage, TranscribeService.percent) : getString(R.string.waiting_other), 14, DIM);
            tStage.setPadding(px(20), 0, px(20), px(8));
            page.addView(tStage);
            tProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            tProgress.setMax(100);
            tProgress.setProgress(busy ? TranscribeService.percent : 0);
            tProgress.setProgressTintList(ColorStateList.valueOf(accent));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, px(8));
            lp.setMargins(px(20), 0, px(20), px(10));
            page.addView(tProgress, lp);
            tLive = new LinearLayout(this);
            tLive.setOrientation(LinearLayout.VERTICAL);
            tLive.setPadding(px(20), 0, px(20), 0);
            page.addView(tLive);
            liveShown = 0;
            transcribeChanged();
            LinearLayout r = hrow(12);
            r.addView(pill(getString(R.string.stop), false, v -> {
                TranscribeService.stop(m.id);
                show(DETAIL);
            }));
            note(getString(prefs.getInt("model", 0) == 1 ? R.string.note_runs_slow : R.string.note_runs_fast));
            return;
        }
        if (TranscribeService.lastError != null && TranscribeService.current == null && lastErrorFor == m.id) {
            TextView e = text(TranscribeService.lastError, 14, BAD);
            e.setPadding(px(20), 0, px(20), px(8));
            page.addView(e);
        }
        Store.Transcript t = Store.read(this, m.id);
        if (t == null) {
            int model = prefs.getInt("model", 0);
            if (!Whisper.have(this, model)) {
                note(getString(R.string.need_model_note));
                LinearLayout r = hrow(4);
                r.addView(pill(getString(R.string.open_settings), true, v -> {
                    Runnable was = back;
                    back = () -> {
                        back = was;
                        go(DETAIL);
                    };
                    go(SETTINGS);
                }));
                return;
            }
            transcribeControls(m, null);
            return;
        }
        TextView lang = text(getString(t.english ? R.string.transcript_meta_english : R.string.transcript_meta,
                Whisper.languageName(this, t.language), Whisper.name(this, Math.min(t.model, Whisper.MODELS.length - 1))), 13, DIM);
        lang.setPadding(px(20), 0, px(20), px(8));
        page.addView(lang);
        LinearLayout box = card();
        box.setPadding(px(12), px(8), px(12), px(8));
        lineBox = box;
        if (t.lines.isEmpty()) box.addView(text(getString(R.string.no_speech), 14, DIM));
        for (Store.Line l : t.lines) {
            if (l.text.trim().isEmpty()) continue;
            LinearLayout r = new LinearLayout(this);
            r.setPadding(px(6), px(8), px(6), px(8));
            TextView ts = text(time(l.start), 12, HINT);
            ts.setPaddingRelative(0, px(2), 0, 0);
            r.addView(ts, new LinearLayout.LayoutParams(px(54), -2));
            TextView tx = text(l.text.trim(), 16, TEXT);
            tx.setLineSpacing(0, 1.25f);
            tx.setTextIsSelectable(true);
            r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            r.setTag(l);
            r.setOnClickListener(v -> {
                ensurePlayer();
                if (player != null) {
                    player.seekTo((int) l.start);
                    if (!player.isPlaying()) togglePlay();
                }
            });
            box.addView(r);
        }
        LinearLayout acts = hrow(14);
        acts.addView(pill(getString(R.string.copy), true, v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(getString(R.string.transcript), t.plain()));
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
        }));
        acts.addView(gap(8));
        acts.addView(pill(getString(R.string.share), false, v -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                .setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, m.title).putExtra(Intent.EXTRA_TEXT, t.plain()), getString(R.string.share)))));
        sendToClaude(m, t);
        if (m.uri == null) return;
        header(getString(R.string.write_out_again));
        transcribeControls(m, t);
        note(getString(R.string.tap_line_note));
    }

    static final String CLAUDE = "com.anthropic.claude";
    /** The chat the user gave for all meetings (they can change it in Settings). */
    static final String DEFAULT_CHAT = "cse_01RUJv4DzwAE6XhGnSi54VTG";

    /** Turns what was saved (a link, a chat ID or a session ID) into a claude.ai link, or null. */
    static String chatLink(String v) {
        if (v == null) return null;
        v = v.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("https://claude\\.ai/\\S+").matcher(v);
        if (m.find()) return m.group();
        if (v.matches("(cse|session)_[A-Za-z0-9]+")) return "https://claude.ai/code/" + v;
        if (v.matches("[0-9a-fA-F-]{36}")) return "https://claude.ai/chat/" + v;
        return null;
    }

    private String chat() {
        return prefs.getString("chat", DEFAULT_CHAT);
    }

    /**
     * "Send to Claude": hands the transcript to the Claude app, where you pick the chat. The send date
     * is remembered; 30 days later the recording is deleted (if that setting is on).
     */
    private void sendToClaude(Store.Memo m, Store.Transcript t) {
        boolean app;
        try {
            getPackageManager().getPackageInfo(CLAUDE, 0);
            app = true;
        } catch (Exception e) {
            app = false;
        }
        final boolean hasApp = app;
        final String link = hasApp ? chatLink(chat()) : null;
        TextView b = pill(getString(t.sent > 0 ? R.string.send_to_claude_again : R.string.send_to_claude), t.sent == 0, v -> {
            if (link != null) {
                // Your meetings chat: the transcript goes on the clipboard and the chat opens in Claude.
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(getString(R.string.transcript), Store.forClaude(this, m, t)));
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(CLAUDE));
                    Toast.makeText(this, R.string.transcript_copied_paste,
                            Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(this, R.string.couldnt_open_chat, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (t.sent == 0) {
                    t.sent = System.currentTimeMillis();
                    t.title = m.title;
                    t.date = m.date;
                    Store.write(this, m.id, t);
                }
                main.postDelayed(() -> {
                    if (tab == DETAIL) show(DETAIL);
                }, 600);
                return;
            }
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, m.title).putExtra(Intent.EXTRA_TEXT, Store.forClaude(this, m, t));
            if (hasApp) i.setPackage(CLAUDE);
            try {
                startActivity(hasApp ? i : Intent.createChooser(i, getString(R.string.send_to_claude)));
            } catch (Exception e) {
                Toast.makeText(this, R.string.couldnt_open_claude, Toast.LENGTH_SHORT).show();
                return;
            }
            if (t.sent == 0) {
                t.sent = System.currentTimeMillis();
                t.title = m.title;
                t.date = m.date;
                Store.write(this, m.id, t);
            }
            main.postDelayed(() -> {
                if (tab == DETAIL) show(DETAIL);
            }, 600);
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, px(48));
        bl.setMargins(px(16), px(12), px(16), 0);
        page.addView(b, bl);
        String s;
        if (t.sent > 0) {
            String when = DateUtils.formatDateTime(this, t.sent, DateUtils.FORMAT_SHOW_DATE);
            if (m.uri == null) s = getString(R.string.sent_on, when);
            else if (prefs.getBoolean("autodel", true))
                s = getString(R.string.sent_on_will_delete, when,
                        DateUtils.formatDateTime(this, t.sent + Store.KEEP_AFTER_SENDING, DateUtils.FORMAT_SHOW_DATE));
            else s = getString(R.string.sent_on, when);
        } else {
            s = getString(link != null ? R.string.send_note_chat
                    : hasApp ? R.string.send_note_app : R.string.send_note_install);
        }
        note(s);
    }

    private long lastErrorFor = -1;

    private String pickLang;
    private boolean pickEnglish;

    private void transcribeControls(Store.Memo m, Store.Transcript had) {
        if (pickLang == null) pickLang = prefs.getString("lang", "auto");
        LinearLayout c = card();
        c.addView(row(getString(R.string.language), pickName(pickLang), 0, () -> {
            String[] names = new String[Whisper.LANGUAGES.length];
            int sel = 0;
            for (int i = 0; i < names.length; i++) {
                names[i] = pickName(Whisper.LANGUAGES[i]);
                if (Whisper.LANGUAGES[i].equals(pickLang)) sel = i;
            }
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(R.string.spoken_language).setSingleChoiceItems(names, sel, (d, w) -> {
                        pickLang = Whisper.LANGUAGES[w];
                        d.dismiss();
                        show(DETAIL);
                    }).show();
        }));
        divider(c);
        c.addView(row(getString(R.string.write_it_in), getString(pickEnglish ? R.string.english_translated : R.string.the_language_spoken), 0, () -> {
            pickEnglish = !pickEnglish;
            show(DETAIL);
        }));
        divider(c);
        int model = prefs.getInt("model", 0);
        c.addView(row(getString(R.string.model), Whisper.have(this, model) ? Whisper.name(this, model)
                : getString(R.string.model_not_downloaded, Whisper.name(this, model)), 0, () -> {
            Runnable was = back;
            back = () -> {
                back = was;
                go(DETAIL);
            };
            go(SETTINGS);
        }));
        LinearLayout r = hrow(14);
        r.addView(pill(getString(had == null ? R.string.write_out_what_was_said : R.string.write_out_again), had == null, v -> {
            if (!Whisper.have(this, model)) {
                Toast.makeText(this, getString(R.string.download_model_first, Whisper.name(this, model)), Toast.LENGTH_SHORT).show();
                return;
            }
            TranscribeService.Job j = new TranscribeService.Job();
            j.id = m.id;
            j.uri = m.uri;
            j.title = m.title;
            j.language = pickLang;
            j.english = pickEnglish;
            j.model = model;
            lastErrorFor = m.id;
            TranscribeService.add(this, j);
            main.postDelayed(() -> {
                if (tab == DETAIL) show(DETAIL);
            }, 200);
        }), new LinearLayout.LayoutParams(-1, px(50)));
        if (had == null)
            note(getString(R.string.hinglish_note));
    }

    /** A spoken language as shown in the pickers: "Detect automatically" or its name in the phone's language. */
    private String pickName(String code) {
        return "auto".equals(code) ? getString(R.string.detect_automatically) : Whisper.languageName(this, code);
    }

    private void transcribeChanged() {
        if (tab == LIST) {
            fill();
            return;
        }
        if (tab != DETAIL || open == null) return;
        TranscribeService.Job cur = TranscribeService.current;
        boolean mine = cur != null && cur.id == open.id;
        if (tProgress == null) {
            if (mine) show(DETAIL);
            return;
        }
        if (!mine && !TranscribeService.waiting(open.id)) {
            show(DETAIL);   // finished: show the transcript
            return;
        }
        if (mine) {
            tProgress.setProgress(TranscribeService.percent);
            tStage.setText(getString(R.string.stage_percent, TranscribeService.stage, TranscribeService.percent));
            List<Store.Line> l;
            synchronized (TranscribeService.live) {
                l = new ArrayList<>(TranscribeService.live);
            }
            for (; liveShown < l.size(); liveShown++) {
                TextView t = text(l.get(liveShown).text.trim(), 15, TEXT);
                t.setPadding(0, px(4), 0, px(4));
                tLive.addView(t);
            }
        }
    }

    private String pendingName;

    private void askRename() {
        EditText e = new EditText(this);
        e.setText(open.title);
        e.setSelectAllOnFocus(true);
        e.setSingleLine(true);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(px(20), px(8), px(20), 0);
        f.addView(e);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.rename).setView(f)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String n = e.getText().toString().trim().replaceAll("[/\\\\:*?\"<>|]", "");
                    if (!n.isEmpty()) rename(n);
                })
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void rename(String n) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Audio.Media.TITLE, n);
        v.put(MediaStore.Audio.Media.DISPLAY_NAME, n + ".m4a");
        try {
            getContentResolver().update(open.uri, v, null, null);
            open.title = n;
            pendingName = null;
            show(DETAIL);
        } catch (SecurityException se) {
            // made by another app: Android asks you first
            try {
                pendingName = n;
                startIntentSenderForResult(MediaStore.createWriteRequest(getContentResolver(),
                        Collections.singletonList(open.uri)).getIntentSender(), REQ_WRITE, null, 0, 0, 0);
            } catch (Exception e) {
                Toast.makeText(this, R.string.couldnt_rename, Toast.LENGTH_SHORT).show();
            }
        }
    }

    // ---- playing ---------------------------------------------------------------------------------

    private void ensurePlayer() {
        if (player != null && playing == open.id) return;
        releasePlayer();
        try {
            if (open.uri == null) return;   // transcript only: the recording was deleted
            player = MediaPlayer.create(this, open.uri);
            playing = open.id;
            player.setOnCompletionListener(p -> updatePlayIcon());
        } catch (Exception e) {
            player = null;
        }
    }

    private void togglePlay() {
        if (RecorderService.recording) {
            Toast.makeText(this, R.string.stop_recording_first, Toast.LENGTH_SHORT).show();
            return;
        }
        ensurePlayer();
        if (player == null) {
            Toast.makeText(this, R.string.couldnt_play, Toast.LENGTH_SHORT).show();
            return;
        }
        if (player.isPlaying()) player.pause();
        else player.start();
        updatePlayIcon();
        main.post(tick);
    }

    private void skip(int ms) {
        ensurePlayer();
        if (player != null) player.seekTo(Math.max(0, Math.min(player.getDuration(), player.getCurrentPosition() + ms)));
        updatePlayer();
    }

    private void updatePlayIcon() {
        if (playBtn != null && playBtn.v != null)
            playBtn.v.setImageResource(player != null && player.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
            if (playBtn.box != null) playBtn.box.setContentDescription(getString(player != null && player.isPlaying() ? R.string.pause : R.string.play));
    }

    private Object litLine;

    private void updatePlayer() {
        if (seek == null || player == null || open == null || playing != open.id) return;
        int at;
        try {
            at = player.getCurrentPosition();
        } catch (Exception e) {
            return;
        }
        seek.setProgress(at);
        posText.setText(time(at));
        if (lineBox == null) return;
        Object lit = null;
        for (int i = 0; i < lineBox.getChildCount(); i++) {
            Object tag = lineBox.getChildAt(i).getTag();
            if (tag instanceof Store.Line && at >= ((Store.Line) tag).start && at < ((Store.Line) tag).end) lit = tag;
        }
        if (lit == litLine) return;
        litLine = lit;
        for (int i = 0; i < lineBox.getChildCount(); i++) {
            View r = lineBox.getChildAt(i);
            r.setBackground(r.getTag() == lit && lit != null ? round(CARD2, px(10)) : null);
        }
    }

    private void releasePlayer() {
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        playing = -1;
    }

    // ---- settings --------------------------------------------------------------------------------

    private void settings() {
        subTitle(getString(R.string.recordings), getString(R.string.transcripts));
        note(getString(R.string.settings_intro));
        header(getString(R.string.speech_model));
        LinearLayout c = card();
        int sel = prefs.getInt("model", 0);
        for (int i = 0; i < Whisper.MODELS.length; i++) {
            final int m = i;
            if (i > 0) divider(c);
            String[] md = Whisper.MODELS[i];
            boolean have = Whisper.have(this, i);
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(px(72));
            boolean local = Whisper.local(i);   // the Hindi model: switched on automatically, not chosen
            r.addView(icon((local ? have : sel == i) ? R.drawable.ic_check : 0, accent, 22));
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            tx.setPaddingRelative(px(12), px(10), px(8), px(10));
            tx.addView(text(Whisper.name(this, i) + " · " + md[1], 15, FG));
            TextView d = text(local ? Whisper.desc(this, i) + " " + getString(have ? R.string.model_on : R.string.model_not_here)
                    : Whisper.desc(this, i), 12, DIM);
            d.setLineSpacing(0, 1.15f);
            tx.addView(d);
            if (downloading == i) {
                ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                pb.setMax(1000);
                pb.setProgress(dlTotal > 0 ? (int) (dlDone * 1000 / dlTotal) : 0);
                pb.setProgressTintList(ColorStateList.valueOf(accent));
                LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, px(6));
                pl.topMargin = px(8);
                tx.addView(pb, pl);
                tx.addView(text(getString(R.string.downloading_mb, dlDone >> 20, Math.max(1, dlTotal >> 20)), 12, DIM));
            }
            r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            if (downloading == i) {
                r.addView(pill(getString(R.string.stop), false, v -> Whisper.stopDownload()));
            } else if (!have && !local) {
                TextView g = pill(getString(R.string.get), sel == i, v -> download(m));
                g.setEnabled(downloading < 0);
                r.addView(g);
            }
            r.setOnClickListener(v -> {
                if (local) {
                    Toast.makeText(this, R.string.hindi_model_auto, Toast.LENGTH_SHORT).show();
                    return;
                }
                prefs.edit().putInt("model", m).apply();
                show(SETTINGS);
            });
            r.setOnLongClickListener(v -> {
                if (!Whisper.have(this, m)) return false;
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle(getString(R.string.remove_model_title, Whisper.name(this, m)))
                        .setMessage(getString(R.string.remove_model_msg, md[1]))
                        .setPositiveButton(R.string.remove, (dd, w) -> {
                            //noinspection ResultOfMethodCallIgnored
                            Whisper.file(this, m).delete();
                            show(SETTINGS);
                        })
                        .setNegativeButton(R.string.cancel, null).show();
                return true;
            });
            c.addView(r);
        }
        note(getString(R.string.models_note));

        header(getString(R.string.defaults));
        LinearLayout d = card();
        String lang = prefs.getString("lang", "auto");
        d.addView(row(getString(R.string.spoken_language), pickName(lang), 0, () -> {
            String[] names = new String[Whisper.LANGUAGES.length];
            int s = 0;
            for (int i = 0; i < names.length; i++) {
                names[i] = pickName(Whisper.LANGUAGES[i]);
                if (Whisper.LANGUAGES[i].equals(lang)) s = i;
            }
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(R.string.spoken_language).setSingleChoiceItems(names, s, (dd, w) -> {
                        prefs.edit().putString("lang", Whisper.LANGUAGES[w]).apply();
                        pickLang = null;
                        dd.dismiss();
                        show(SETTINGS);
                    }).show();
        }));
        divider(d);
        String cl = chatLink(chat());
        d.addView(row(getString(R.string.claude_chat), cl != null ? cl.replace("https://", "") : getString(R.string.chat_not_set), 0, () -> {
            EditText f = new EditText(this);
            f.setText(chat());
            f.setSingleLine(true);
            f.setHint(R.string.chat_hint);
            FrameLayout fw = new FrameLayout(this);
            fw.setPadding(px(20), px(8), px(20), 0);
            fw.addView(f);
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(R.string.claude_chat)
                    .setMessage(R.string.chat_dialog_msg)
                    .setView(fw)
                    .setPositiveButton(R.string.save, (dd, w) -> {
                        String v = f.getText().toString().trim();
                        if (!v.isEmpty() && chatLink(v) == null) {
                            Toast.makeText(this, R.string.not_a_chat_link, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        prefs.edit().putString("chat", v).apply();
                        show(SETTINGS);
                    })
                    .setNegativeButton(R.string.cancel, null).show();
        }));
        divider(d);
        boolean del = prefs.getBoolean("autodel", true);
        d.addView(row(getString(R.string.delete_after_sending), getString(del ? R.string.autodel_on : R.string.autodel_off), 0, () -> {
            prefs.edit().putBoolean("autodel", !del).apply();
            show(SETTINGS);
        }));
        divider(d);
        boolean auto = prefs.getBoolean("auto", true);
        d.addView(row(getString(R.string.write_out_new), getString(auto ? R.string.auto_on : R.string.auto_off), 0, () -> {
            prefs.edit().putBoolean("auto", !auto).apply();
            show(SETTINGS);
        }));
    }

    private void download(int m) {
        downloading = m;
        dlDone = 0;
        dlTotal = 0;
        prefs.edit().putInt("model", m).apply();
        show(SETTINGS);
        main.post(tick);
        new Thread(() -> {
            String err = null;
            try {
                Whisper.download(this, m, (done, total) -> {
                    dlDone = done;
                    dlTotal = total;
                });
            } catch (Exception e) {
                err = e.getMessage();
            }
            String fe = err;
            main.post(() -> {
                downloading = -1;
                if (fe != null && !"Stopped".equals(fe))
                    Toast.makeText(this, getString(R.string.download_failed, fe), Toast.LENGTH_LONG).show();
                else if (fe == null) Toast.makeText(this, getString(R.string.model_ready, Whisper.name(this, m)), Toast.LENGTH_SHORT).show();
                if (tab == SETTINGS) show(SETTINGS);
            });
        }).start();
    }
}
