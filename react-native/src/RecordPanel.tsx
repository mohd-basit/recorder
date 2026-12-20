// The record button at the bottom: start, pause or resume, stop and save, with the clock and a level meter.
import React from 'react';
import { PermissionsAndroid, Platform, Pressable, View, type Permission } from 'react-native';
import { IconButton, Text, useTheme } from '@personal/design-system';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { native } from '../modules/recorder-native';
import { time } from './format';
import { t } from './i18n';
import { useOverlays } from './overlays';
import { useStatus } from './status';

export function RecordPanel() {
  const { colors } = useTheme();
  const insets = useSafeAreaInsets();
  const s = useStatus();
  const { toast } = useOverlays();
  const on = s.recording;

  const press = async () => {
    if (!native) return;
    if (on) {
      native.record('stop');
      toast(t('saved'));
      return;
    }
    if (Platform.OS === 'android') {
      // The notification is how you see and stop a recording from anywhere, so it's asked for together.
      const want: Permission[] = [PermissionsAndroid.PERMISSIONS.RECORD_AUDIO];
      if (Number(Platform.Version) >= 33) want.push(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
      const got = await PermissionsAndroid.requestMultiple(want);
      if (got[PermissionsAndroid.PERMISSIONS.RECORD_AUDIO] !== PermissionsAndroid.RESULTS.GRANTED) return;
    }
    native.record('start');
  };

  const red = colors['foreground/danger'];
  return (
    <View style={{
      backgroundColor: colors['background/surface-raised'], borderTopLeftRadius: 24, borderTopRightRadius: 24,
      paddingTop: 14, paddingBottom: 14 + insets.bottom, paddingHorizontal: 16, alignItems: 'center',
      borderTopWidth: 1, borderColor: colors['border/subtle'],
    }}>
      {on ? (
        <View style={{ alignItems: 'center', marginBottom: 12 }}>
          <Text variant="data/large" accessibilityRole="timer">{time(s.elapsed)}</Text>
          <Text variant="label/medium" accessibilityLiveRegion="polite"
            color={s.paused ? colors['text/secondary'] : colors['text/danger']}>
            {t(s.paused ? 'state_paused' : 'state_recording')}
          </Text>
          <View accessible={false} style={{ width: 200, height: 6, borderRadius: 3, marginTop: 10, backgroundColor: colors['background/surface'] }}>
            <View style={{ width: Math.round(200 * s.level), height: 6, borderRadius: 3, backgroundColor: red }} />
          </View>
        </View>
      ) : null}
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 30 }}>
        <View style={{ width: 56, alignItems: 'center', opacity: on ? 1 : 0 }} pointerEvents={on ? 'auto' : 'none'}
          importantForAccessibility={on ? 'auto' : 'no-hide-descendants'}>
          <IconButton icon={s.paused ? 'mic' : 'pause'} label={t(s.paused ? 'resume' : 'pause')} style="filled" size={48}
            onPress={() => native?.record(s.paused ? 'resume' : 'pause')} />
        </View>
        <Pressable onPress={press} accessibilityRole="button" accessibilityLabel={t(on ? 'stop_and_save' : 'start_recording')}
          style={({ pressed }) => ({
            width: 76, height: 76, borderRadius: 38, borderWidth: 4, borderColor: colors['border/strong'],
            alignItems: 'center', justifyContent: 'center', opacity: pressed ? 0.8 : 1,
          })}>
          <View style={{ width: on ? 30 : 58, height: on ? 30 : 58, borderRadius: on ? 7 : 29, backgroundColor: red }} />
        </Pressable>
        <View style={{ width: 56 }} />
      </View>
    </View>
  );
}
