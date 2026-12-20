// Recorder: voice recordings with transcripts in Hindi, English and 30+ languages, written on the phone
// with whisper.cpp. Audio never leaves the phone; only the speech model is downloaded once.
import React, { useCallback, useEffect, useRef, useState } from 'react';
import { AppState, BackHandler, PermissionsAndroid, View } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { StatusBar } from 'expo-status-bar';
import { EmptyState, Illustration, ThemeProvider, TopBar, useDesignSystemFonts, useTheme } from '@personal/design-system';
import { native, type Memo, type Model, type Prefs } from './modules/recorder-native';
import { t } from './src/i18n';
import { OverlayHost, useOverlays } from './src/overlays';
import { RecordPanel } from './src/RecordPanel';
import { modelName } from './src/recorder';
import { DetailScreen } from './src/screens/DetailScreen';
import { ListScreen } from './src/screens/ListScreen';
import { SettingsScreen } from './src/screens/SettingsScreen';
import { StatusProvider, useStatus } from './src/status';

type Open = { kind: 'detail'; memo: Memo } | { kind: 'settings' };

function Root() {
  const { colors } = useTheme();
  const s = useStatus();
  const { toast } = useOverlays();
  const [stack, setStack] = useState<Open[]>([]);
  const [memos, setMemos] = useState<Memo[] | null>(null);
  const [query, setQuery] = useState('');
  const [canRead, setCanRead] = useState(true);
  const [prefs, setPrefs] = useState<Prefs>(() => native!.prefs());
  const [models, setModels] = useState<Model[]>(() => native!.models());
  const [errorFor, setErrorFor] = useState<number | null>(null);
  const open = stack[stack.length - 1];

  const reload = useCallback(() => { native!.memos().then(setMemos).catch(() => setMemos([])); }, []);
  const refresh = useCallback(() => { setPrefs(native!.prefs()); setModels(native!.models()); }, []);

  const checkRead = useCallback(async () => {
    const ok = await PermissionsAndroid.check(native!.readPermission() as never);
    setCanRead(ok);
    if (ok) reload();
    return ok;
  }, [reload]);

  // On opening: list the recordings, then delete the ones sent to Claude 30+ days ago (if that's on).
  useEffect(() => {
    checkRead().then((ok) => {
      if (ok && native!.prefs().autodel) native!.cleanUp().then(reload).catch(() => {});
    });
    const sub = AppState.addEventListener('change', (st) => { if (st === 'active') { checkRead(); refresh(); } });
    return () => sub.remove();
  }, [checkRead, reload, refresh]);

  // A recording was saved, or a transcript finished: list again.
  const was = useRef({ recording: s.recording, current: s.current });
  useEffect(() => {
    if (was.current.recording !== s.recording || was.current.current !== s.current) reload();
    was.current = { recording: s.recording, current: s.current };
  }, [s.recording, s.current, reload]);

  // A model download ended.
  const lastDownload = useRef(-1);
  if (s.downloading >= 0) lastDownload.current = s.downloading;
  useEffect(() => {
    if (s.dlResult === null) return;
    if (s.dlResult === '') toast(t('model_ready', modelName(lastDownload.current)));
    else if (s.dlResult !== 'Stopped') toast(t('download_failed', s.dlResult));
    native!.clearDownloadResult();
    refresh();
  }, [s.dlResult, toast, refresh]);

  const push = (o: Open) => setStack((st) => [...st, o]);
  const pop = useCallback(() => {
    setStack((st) => {
      const top = st[st.length - 1];
      if (top?.kind === 'detail') native!.releasePlayer();
      return st.slice(0, -1);
    });
  }, []);
  const depth = useRef(0);
  depth.current = stack.length;
  useEffect(() => {
    const h = BackHandler.addEventListener('hardwareBackPress', () => {
      if (!depth.current) return false;
      pop();
      return true;
    });
    return () => h.remove();
  }, [pop]);

  const title = !open ? t('recordings') : open.kind === 'detail' ? open.memo.title : t('transcripts');
  const showPanel = !open || s.recording;

  return (
    <View style={{ flex: 1, backgroundColor: colors['background/canvas'] }}>
      <TopBar title={title} size={open ? 'small' : 'large'} onBack={open ? pop : undefined}
        actions={!open && canRead ? [{ icon: 'tune', label: t('transcript_settings'), onPress: () => push({ kind: 'settings' }) }] : []} />
      <View style={{ flex: 1 }}>
        {!open ? (
          <ListScreen memos={memos} canRead={canRead} onAllowed={checkRead} query={query} onQuery={setQuery}
            haveModel={models.some((m, i) => m.have && (i < 2))} onOpen={(m) => push({ kind: 'detail', memo: m })}
            onSetup={() => push({ kind: 'settings' })} />
        ) : open.kind === 'detail' ? (
          <DetailScreen key={open.memo.id} memo={open.memo} prefs={prefs} models={models.map((m) => m.have)}
            errorFor={errorFor} onErrorFor={setErrorFor}
            onRenamed={(name) => { setStack((st) => st.map((o) => (o.kind === 'detail' && o.memo.id === open.memo.id ? { ...o, memo: { ...o.memo, title: name } } : o))); reload(); }}
            onGone={() => { pop(); reload(); }} onSettings={() => push({ kind: 'settings' })} />
        ) : (
          <SettingsScreen prefs={prefs} models={models} onChange={refresh} />
        )}
      </View>
      {showPanel ? <RecordPanel /> : null}
    </View>
  );
}

/** iPhone: the recorder and speech model are Android code for now. */
function NotReady() {
  const { colors } = useTheme();
  return (
    <View style={{ flex: 1, backgroundColor: colors['background/canvas'] }}>
      <TopBar title={t('recordings')} size="large" />
      <View style={{ padding: 16 }}>
        <EmptyState illustration={<Illustration kind="No recordings" />} title={t('iphone_not_ready')} body={t('iphone_not_ready_body')} />
      </View>
    </View>
  );
}

export default function App() {
  const fonts = useDesignSystemFonts();
  if (!fonts) return null;
  return (
    <SafeAreaProvider>
      <ThemeProvider>
        <StatusBar style="auto" />
        <OverlayHost>
          {native ? <StatusProvider><Root /></StatusProvider> : <NotReady />}
        </OverlayHost>
      </ThemeProvider>
    </SafeAreaProvider>
  );
}
