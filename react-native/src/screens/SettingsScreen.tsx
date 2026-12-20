// Transcript settings: which speech model to use (and downloading it once), the default language,
// the Claude chat for meetings, and the two automatic behaviours.
import React from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { Button, Card, Divider, Icon, IconButton, ListRow, ProgressBar, SectionHeader, Switch, Text, useTheme } from '@personal/design-system';
import { native, type Model, type Prefs } from '../../modules/recorder-native';
import { t } from '../i18n';
import { useOverlays } from '../overlays';
import { chatLink, DEFAULT_CHAT, LANGUAGES, languageLabel, modelDesc, modelName } from '../recorder';
import { useStatus } from '../status';

export function SettingsScreen({ prefs, models, onChange }: { prefs: Prefs; models: Model[]; onChange: () => void }) {
  const { colors } = useTheme();
  const s = useStatus();
  const o = useOverlays();
  const group = (title: string) => <View style={{ marginHorizontal: -16 }}><SectionHeader title={title} /></View>;
  const note = (text: string) => <Text variant="body/small/regular" color={colors['text/secondary']}>{text}</Text>;

  const choose = (i: number, m: Model) => {
    if (m.local) { o.toast(t('hindi_model_auto')); return; }
    native?.setInt('model', i);
    onChange();
  };
  const remove = async (i: number, m: Model) => {
    const ok = await o.confirm({ title: t('remove_model_title', modelName(i)), body: t('remove_model_msg', m.size), action: t('remove'), destructive: true });
    if (!ok) return;
    native?.removeModel(i);
    onChange();
  };
  const download = (i: number) => {
    native?.setInt('model', i);
    native?.download(i);
    onChange();
  };

  const chooseLanguage = async () => {
    const i = await o.pick({ title: t('spoken_language'), items: LANGUAGES.map(languageLabel), selected: Math.max(0, LANGUAGES.indexOf(prefs.lang)) });
    if (i === null) return;
    native?.setString('lang', LANGUAGES[i]);
    onChange();
  };

  const chat = prefs.chat ?? DEFAULT_CHAT;
  const link = chatLink(chat);
  const editChat = async () => {
    const v = await o.ask({ title: t('claude_chat'), body: t('chat_dialog_msg'), label: t('chat_hint'), value: chat, action: t('save') });
    if (v === null) return;
    const typed = v.trim();
    if (typed && !chatLink(typed)) { o.toast(t('not_a_chat_link')); return; }
    native?.setString('chat', typed);
    onChange();
  };

  return (
    <ScrollView contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: 32, gap: 12 }}>
      {note(t('settings_intro'))}
      {group(t('speech_model'))}
      <Card style="filled">
        {models.map((m, i) => {
          const on = m.local ? m.have : prefs.model === i;
          const loading = s.downloading === i;
          return (
            <View key={i}>
              {i > 0 ? <Divider /> : null}
              <Pressable onPress={() => choose(i, m)} onLongPress={m.have && !m.local ? () => remove(i, m) : undefined}
                accessibilityRole="radio" accessibilityState={{ checked: on }}
                style={({ pressed }) => ({ flexDirection: 'row', alignItems: 'center', gap: 12, paddingVertical: 12,
                  backgroundColor: pressed ? colors['background/surface-pressed'] : undefined, borderRadius: 12 })}>
                <View style={{ width: 24 }}>{on ? <Icon name="check" color={colors['foreground/accent']} /> : null}</View>
                <View style={{ flex: 1, gap: 2 }}>
                  <Text variant="body/large/regular">{`${modelName(i)} · ${m.size}`}</Text>
                  <Text variant="body/small/regular" color={colors['text/secondary']}>
                    {m.local ? `${modelDesc(i)} ${t(m.have ? 'model_on' : 'model_not_here')}` : modelDesc(i)}
                  </Text>
                  {loading ? (
                    <View style={{ gap: 6, paddingTop: 8 }}>
                      <ProgressBar progress={s.dlTotal > 0 ? s.dlDone / s.dlTotal : undefined} label={modelName(i)} />
                      <Text variant="body/small/regular" color={colors['text/secondary']}>
                        {s.dlTotal > 0
                          ? t('downloading_mb', Math.floor(s.dlDone / 1048576), Math.max(1, Math.floor(s.dlTotal / 1048576)))
                          : t('download_starting')}
                      </Text>
                    </View>
                  ) : null}
                </View>
                {loading ? (
                  <Button label={t('stop')} style="secondary" onPress={() => native?.stopDownload()} />
                ) : !m.have && !m.local ? (
                  <Button label={t('get')} icon="save" style={prefs.model === i ? 'primary' : 'secondary'}
                    disabled={s.downloading >= 0} onPress={() => download(i)} />
                ) : m.have && !m.local ? (
                  <IconButton icon="delete" label={t('remove_model_title', modelName(i))} onPress={() => remove(i, m)} />
                ) : null}
              </Pressable>
            </View>
          );
        })}
      </Card>
      {note(t('models_note'))}

      {group(t('defaults'))}
      <Card style="filled">
        <ListRow title={t('spoken_language')} supporting={languageLabel(prefs.lang)} trailingIcon="chevron-right" onPress={chooseLanguage} divider />
        <ListRow title={t('claude_chat')} supporting={link ? link.replace('https://', '') : t('chat_not_set')}
          trailingIcon="chevron-right" onPress={editChat} divider />
        <ListRow title={t('delete_after_sending')} supporting={t(prefs.autodel ? 'autodel_on' : 'autodel_off')}
          onPress={() => { native?.setBool('autodel', !prefs.autodel); onChange(); }} divider
          trailing={<Switch label={t('delete_after_sending')} value={prefs.autodel}
            onValueChange={(v) => { native?.setBool('autodel', v); onChange(); }} />} />
        <ListRow title={t('write_out_new')} supporting={t(prefs.auto ? 'auto_on' : 'auto_off')}
          onPress={() => { native?.setBool('auto', !prefs.auto); onChange(); }}
          trailing={<Switch label={t('write_out_new')} value={prefs.auto}
            onValueChange={(v) => { native?.setBool('auto', v); onChange(); }} />} />
      </Card>
    </ScrollView>
  );
}
