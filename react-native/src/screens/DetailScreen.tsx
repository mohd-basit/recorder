// One recording: play it, share, rename or delete it, and read, copy, share or send its transcript.
import React, { useEffect, useState } from 'react';
import { Pressable, ScrollView, Share, View } from 'react-native';
import { Button, Card, Divider, IconButton, ListRow, ProgressBar, SectionHeader, Slider, Text, useTheme } from '@personal/design-system';
import { native, type Memo, type Prefs, type Transcript } from '../../modules/recorder-native';
import { copy } from '../copy';
import { day, time, when } from '../format';
import { t } from '../i18n';
import { useOverlays } from '../overlays';
import { chatLink, DAYS_KEPT_AFTER_SENDING, DEFAULT_CHAT, forClaude, LANGUAGES, languageLabel, modelName, plain, spokenLabel } from '../recorder';
import { useStatus } from '../status';

export function DetailScreen({ memo, prefs, models, errorFor, onErrorFor, onRenamed, onGone, onSettings }: {
  memo: Memo; prefs: Prefs; models: boolean[]; errorFor: number | null; onErrorFor: (id: number) => void;
  onRenamed: (title: string) => void; onGone: () => void; onSettings: () => void;
}) {
  const { colors } = useTheme();
  const s = useStatus();
  const o = useOverlays();
  const [tr, setTr] = useState<Transcript | null>(() => native?.transcript(memo.id) ?? null);
  const [pickLang, setPickLang] = useState(prefs.lang);
  const [english, setEnglish] = useState(false);
  const writing = s.current === memo.id;
  const waiting = !writing && s.waiting.includes(memo.id);
  const busy = writing || waiting;

  // When this recording's transcript finishes (or stops), read it again.
  useEffect(() => {
    if (!busy) setTr(native?.transcript(memo.id) ?? null);
  }, [busy, memo.id]);

  const uri = memo.uri;
  const mine = s.playingId === memo.id;
  const position = mine ? s.position : 0;
  const playing = mine && s.isPlaying;
  const muteWhileRecording = () => { if (s.recording) { o.toast(t('stop_recording_first')); return true; } return false; };
  const toggle = () => {
    if (!uri || muteWhileRecording()) return;
    if (!native?.togglePlay(memo.id, uri)) o.toast(t('couldnt_play'));
  };
  const seek = (ms: number, start = false) => {
    if (!uri || muteWhileRecording()) return;
    native?.seek(memo.id, uri, ms, start);
  };

  const rename = async () => {
    if (!uri) return;
    const typed = await o.ask({ title: t('rename'), label: t('rename'), value: memo.title, action: t('save') });
    const n = typed?.trim().replace(/[/\\:*?"<>|]/g, '');
    if (!n) return;
    if (await native?.rename(uri, n)) onRenamed(n);
    else o.toast(t('couldnt_rename'));
  };

  const remove = async () => {
    if (!uri) return;
    if (await native?.deleteRecording(memo.id, uri)) onGone();
  };

  const removeTranscript = async () => {
    const ok = await o.confirm({ title: t('delete_transcript_title'), body: t('delete_transcript_msg'), action: t('delete'), destructive: true });
    if (!ok) return;
    native?.deleteTranscript(memo.id);
    onGone();
  };

  const start = () => {
    if (!uri || !native) return;
    if (!models[prefs.model]) { o.toast(t('download_model_first', modelName(prefs.model))); return; }
    onErrorFor(memo.id);
    native.transcribe(memo.id, uri, memo.title, pickLang, english, prefs.model);
  };

  const chooseLanguage = async () => {
    const i = await o.pick({ title: t('spoken_language'), items: LANGUAGES.map(languageLabel), selected: Math.max(0, LANGUAGES.indexOf(pickLang)) });
    if (i !== null) setPickLang(LANGUAGES[i]);
  };

  const lines = tr?.lines.filter((l) => l.text.trim()) ?? [];
  const lit = mine ? lines.find((l) => position >= l.start && position < l.end) : undefined;

  return (
    <ScrollView contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: 32, gap: 12 }}>
      <Text variant="body/medium/regular" color={colors['text/secondary']}>{when(memo.date, memo.duration)}</Text>

      {uri ? (
        <>
          <Card style="filled">
            <View style={{ gap: 8 }}>
              <Slider label={t('position')} value={Math.min(position, memo.duration)} min={0} max={Math.max(1, memo.duration)}
                step={250} format={time} onChange={(v) => seek(v)} />
              <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: 22 }}>
                <Button label="−15" style="text" hint={t('back_15')} onPress={() => seek(Math.max(0, position - 15000))} />
                <IconButton icon={playing ? 'pause' : 'play'} label={t(playing ? 'pause' : 'play')} style="filled" size={48} onPress={toggle} />
                <Button label="+15" style="text" hint={t('forward_15')} onPress={() => seek(Math.min(memo.duration, position + 15000))} />
              </View>
            </View>
          </Card>
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
            <Button label={t('share')} icon="share" style="secondary" onPress={() => native?.shareAudio(uri, t('share'))} />
            <Button label={t('rename')} icon="edit" style="secondary" onPress={rename} />
            <Button label={t('delete')} icon="delete" style="secondary" onPress={remove} />
          </View>
        </>
      ) : (
        <Text variant="body/medium/regular" color={colors['text/secondary']}>{t('deleted_note')}</Text>
      )}

      {group(t('transcript'))}
      {busy ? (
        <View style={{ gap: 10 }}>
          <Text variant="body/medium/regular" color={colors['text/secondary']} accessibilityLiveRegion="polite">
            {writing ? t('stage_percent', s.stage, s.percent) : t('waiting_other')}
          </Text>
          <ProgressBar progress={writing ? s.percent / 100 : 0} label={t('transcript')} />
          {writing ? s.live.map((l, i) => (
            <Text key={i} variant="body/large/regular">{l.text.trim()}</Text>
          )) : null}
          <View style={{ alignSelf: 'flex-start' }}>
            <Button label={t('stop')} icon="stop" style="secondary" onPress={() => native?.stopTranscribe(memo.id)} />
          </View>
          <Text variant="body/small/regular" color={colors['text/secondary']}>
            {t(prefs.model === 1 ? 'note_runs_slow' : 'note_runs_fast')}
          </Text>
        </View>
      ) : (
        <>
          {s.error && s.current === null && errorFor === memo.id ? (
            <Text variant="body/medium/regular" color={colors['text/danger']}>{s.error}</Text>
          ) : null}
          {tr ? (
            <>
              <Text variant="body/small/regular" color={colors['text/secondary']}>
                {t(tr.english ? 'transcript_meta_english' : 'transcript_meta', spokenLabel(tr.language), modelName(Math.min(tr.model, 2)))}
              </Text>
              <Card style="filled">
                {lines.length === 0 ? (
                  <Text variant="body/medium/regular" color={colors['text/secondary']}>{t('no_speech')}</Text>
                ) : lines.map((l, i) => (
                  <Pressable key={i} onPress={() => seek(l.start, true)} accessibilityHint={t('play')}
                    style={{ flexDirection: 'row', gap: 10, paddingVertical: 8, paddingHorizontal: 6, borderRadius: 10,
                      backgroundColor: l === lit ? colors['background/accent-subtle'] : undefined }}>
                    <Text variant="body/small/regular" color={colors['text/secondary']} style={{ width: 48, paddingTop: 2 }}>{time(l.start)}</Text>
                    <Text variant="body/large/regular" selectable style={{ flex: 1 }}>{l.text.trim()}</Text>
                  </Pressable>
                ))}
              </Card>
              <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
                <Button label={t('copy')} icon="copy" onPress={() => copy(t('transcript'), plain(tr.lines), o.toast)} />
                <Button label={t('share')} icon="share" style="secondary"
                  onPress={() => Share.share({ title: memo.title, message: plain(tr.lines) })} />
              </View>
              <SendToClaude memo={memo} tr={tr} prefs={prefs} onSent={() => setTr(native?.transcript(memo.id) ?? null)} />
              {uri ? (
                <>
                  {group(t('write_out_again'))}
                  {controls(false)}
                  <Text variant="body/small/regular" color={colors['text/secondary']}>{t('tap_line_note')}</Text>
                </>
              ) : (
                <View style={{ alignSelf: 'flex-start' }}>
                  <Button label={t('delete_transcript')} icon="delete" style="destructive" onPress={removeTranscript} />
                </View>
              )}
            </>
          ) : !uri ? null : !models[prefs.model] ? (
            <>
              <Text variant="body/medium/regular" color={colors['text/secondary']}>{t('need_model_note')}</Text>
              <View style={{ alignSelf: 'flex-start' }}>
                <Button label={t('open_settings')} icon="tune" onPress={onSettings} />
              </View>
            </>
          ) : (
            <>
              {controls(true)}
              <Text variant="body/small/regular" color={colors['text/secondary']}>{t('hinglish_note')}</Text>
            </>
          )}
        </>
      )}
    </ScrollView>
  );

  // The language, script and model to write it out with, then the button.
  function controls(first: boolean) {
    return (
      <>
        <Card style="filled">
          <ListRow title={t('language')} supporting={languageLabel(pickLang)} trailingIcon="chevron-right" onPress={chooseLanguage} divider />
          <ListRow title={t('write_it_in')} supporting={t(english ? 'english_translated' : 'the_language_spoken')}
            trailingIcon="chevron-right" onPress={() => setEnglish(!english)} divider />
          <ListRow title={t('model')} trailingIcon="chevron-right" onPress={onSettings}
            supporting={models[prefs.model] ? modelName(prefs.model) : t('model_not_downloaded', modelName(prefs.model))} />
        </Card>
        <Button label={t(first ? 'write_out_what_was_said' : 'write_out_again')} icon="sparkle" style={first ? 'primary' : 'secondary'}
          fullWidth onPress={start} />
      </>
    );
  }

  function group(title: string) {
    return <View style={{ marginHorizontal: -16 }}><SectionHeader title={title} /></View>;
  }
}

/**
 * "Send to Claude": the transcript goes to the Claude app (to the meetings chat when one is set, via the
 * clipboard). The send date is remembered; 30 days later the recording is deleted if that setting is on.
 */
function SendToClaude({ memo, tr, prefs, onSent }: { memo: Memo; tr: Transcript; prefs: Prefs; onSent: () => void }) {
  const { colors } = useTheme();
  const o = useOverlays();
  const hasApp = native?.claudeInstalled() ?? false;
  const link = hasApp ? chatLink(prefs.chat ?? DEFAULT_CHAT) : null;
  const send = () => {
    if (!native) return;
    const text = forClaude(memo, tr.lines);
    const ok = link
      ? native.openClaudeChat(link, t('transcript'), text)
      : native.sendText(memo.title, text, hasApp, t('send_to_claude'));
    if (!ok) { o.toast(t(link ? 'couldnt_open_chat' : 'couldnt_open_claude')); return; }
    if (link) o.toast(t('transcript_copied_paste'));
    native.markSent(memo.id, memo.title, memo.date);
    setTimeout(onSent, 600);
  };
  let note: string;
  if (tr.sent > 0) {
    const sent = day(tr.sent);
    note = memo.uri && prefs.autodel
      ? t('sent_on_will_delete', sent, day(tr.sent + DAYS_KEPT_AFTER_SENDING * 86_400_000))
      : t('sent_on', sent);
  } else note = t(link ? 'send_note_chat' : hasApp ? 'send_note_app' : 'send_note_install');
  return (
    <View style={{ gap: 8 }}>
      <Divider />
      <Button label={t(tr.sent > 0 ? 'send_to_claude_again' : 'send_to_claude')} icon="arrow-up"
        style={tr.sent > 0 ? 'secondary' : 'primary'} fullWidth onPress={send} />
      <Text variant="body/small/regular" color={colors['text/secondary']}>{note}</Text>
    </View>
  );
}
