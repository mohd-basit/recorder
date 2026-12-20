// The list of recordings: search across titles and what was said, a nudge to set up transcripts,
// and each recording's date, length and transcript progress.
import React, { useMemo } from 'react';
import { PermissionsAndroid, Pressable, ScrollView, View } from 'react-native';
import { Button, Card, Divider, EmptyState, Illustration, SearchField, Text, useTheme } from '@personal/design-system';
import { native, type Memo } from '../../modules/recorder-native';
import { ago, time } from '../format';
import { t } from '../i18n';
import { useStatus } from '../status';

export function ListScreen({ memos, canRead, onAllowed, query, onQuery, haveModel, onOpen, onSetup }: {
  memos: Memo[] | null; canRead: boolean; onAllowed: () => void; query: string; onQuery: (q: string) => void;
  haveModel: boolean; onOpen: (m: Memo) => void; onSetup: () => void;
}) {
  const { colors } = useTheme();
  const s = useStatus();
  const q = query.trim().toLowerCase();
  const shown = useMemo(() => (memos ?? []).filter((m) =>
    !q || m.title.toLowerCase().includes(q) || (m.text ?? '').toLowerCase().includes(q)), [memos, q]);

  if (!canRead) {
    return (
      <View style={{ padding: 16 }}>
        <Card style="filled">
          <View style={{ gap: 14 }}>
            <Text variant="body/large/regular">{t('read_access_why')}</Text>
            <View style={{ alignSelf: 'flex-start' }}>
              <Button label={t('allow_access')} onPress={async () => {
                const perm = native?.readPermission();
                if (!perm) return;
                const r = await PermissionsAndroid.request(perm as never);
                if (r === PermissionsAndroid.RESULTS.GRANTED) onAllowed();
              }} />
            </View>
          </View>
        </Card>
      </View>
    );
  }

  return (
    <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: 24, gap: 12 }}>
      <SearchField value={query} onChangeText={onQuery} placeholder={t('search_hint')} />
      {!haveModel ? (
        <Card style="filled">
          <View style={{ gap: 12 }}>
            <Text variant="body/medium/regular">{t('setup_promo')}</Text>
            <View style={{ alignSelf: 'flex-start' }}>
              <Button label={t('set_up_transcripts')} icon="sparkle" onPress={onSetup} />
            </View>
          </View>
        </Card>
      ) : null}
      {memos === null ? null : shown.length === 0 ? (
        q ? (
          <Text variant="body/medium/regular" color={colors['text/secondary']} style={{ paddingTop: 12 }}>
            {t('nothing_matches', query.trim())}
          </Text>
        ) : (
          <EmptyState illustration={<Illustration kind="No recordings" />} title={t('no_recordings')} />
        )
      ) : (
        <View>
          {shown.map((m, i) => {
            const writing = s.current === m.id;
            const waiting = !writing && s.waiting.includes(m.id);
            let said = m.text ?? '';
            if (q && said) {
              const at = said.toLowerCase().indexOf(q);
              if (at > 40) said = '…' + said.slice(at - 30);
            }
            return (
              <View key={m.id}>
                {i > 0 ? <Divider /> : null}
                <Pressable onPress={() => onOpen(m)} accessibilityRole="button"
                  accessibilityLabel={`${m.title}, ${time(m.duration)}`}
                  style={({ pressed }) => ({ paddingVertical: 12, paddingHorizontal: 4, gap: 4,
                    backgroundColor: pressed ? colors['background/surface-pressed'] : undefined, borderRadius: 12 })}>
                  <Text variant="body/large/medium" numberOfLines={2}>{m.title}</Text>
                  <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
                    <Text variant="body/small/regular" color={colors['text/secondary']} style={{ flex: 1 }}>{ago(m.date)}</Text>
                    {writing ? <Text variant="label/small" color={colors['text/accent']}>{t('writing_out_percent', s.percent)}</Text> : null}
                    {waiting ? <Text variant="label/small" color={colors['text/secondary']}>{t('waiting_to_write_out')}</Text> : null}
                    <Text variant="body/small/regular" color={colors['text/secondary']}>{time(m.duration)}</Text>
                  </View>
                  {said ? (
                    <Text variant="body/medium/regular" numberOfLines={2} color={colors['text/secondary']}>{said}</Text>
                  ) : null}
                </Pressable>
              </View>
            );
          })}
        </View>
      )}
    </ScrollView>
  );
}
