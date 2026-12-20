// One place for the app's pop-ups, all built from design-system components:
// toast() → Snackbar, confirm() → Dialog, ask() → Dialog with a text field, pick() → Sheet with a checked list.
import React, { createContext, useCallback, useContext, useMemo, useState } from 'react';
import { View } from 'react-native';
import { Dialog, ListRow, Sheet, Snackbar, TextField, type ButtonStyle } from '@personal/design-system';
import { t } from './i18n';

type Confirm = { title: string; body?: string; action: string; destructive?: boolean; resolve: (ok: boolean) => void };
type Ask = { title: string; body?: string; label: string; value: string; action: string; resolve: (v: string | null) => void };
type Pick = { title: string; items: string[]; selected: number; hint?: string; resolve: (i: number | null) => void };

type Overlays = {
  toast: (message: string) => void;
  confirm: (o: Omit<Confirm, 'resolve'>) => Promise<boolean>;
  pick: (o: Omit<Pick, 'resolve'>) => Promise<number | null>;
  ask: (o: Omit<Ask, 'resolve'>) => Promise<string | null>;
};

const Ctx = createContext<Overlays | null>(null);
export const useOverlays = () => useContext(Ctx)!;

export function OverlayHost({ children }: { children: React.ReactNode }) {
  const [snack, setSnack] = useState<{ id: number; message: string } | null>(null);
  const [dialog, setDialog] = useState<Confirm | null>(null);
  const [sheet, setSheet] = useState<Pick | null>(null);
  const [asking, setAsking] = useState<Ask | null>(null);
  const [typed, setTyped] = useState('');

  const toast = useCallback((message: string) => setSnack({ id: Date.now(), message }), []);
  const confirm = useCallback((o: Omit<Confirm, 'resolve'>) => new Promise<boolean>((resolve) => setDialog({ ...o, resolve })), []);
  const pick = useCallback((o: Omit<Pick, 'resolve'>) => new Promise<number | null>((resolve) => setSheet({ ...o, resolve })), []);
  const ask = useCallback((o: Omit<Ask, 'resolve'>) => new Promise<string | null>((resolve) => { setTyped(o.value); setAsking({ ...o, resolve }); }), []);
  const api = useMemo(() => ({ toast, confirm, pick, ask }), [toast, confirm, pick, ask]);
  const closeAsk = (v: string | null) => { asking?.resolve(v); setAsking(null); };

  const closeDialog = (ok: boolean) => { dialog?.resolve(ok); setDialog(null); };
  const closeSheet = (i: number | null) => { sheet?.resolve(i); setSheet(null); };
  const actionStyle: ButtonStyle = dialog?.destructive ? 'destructive' : 'primary';

  return (
    <Ctx.Provider value={api}>
      {children}
      {snack ? (
        <View pointerEvents="box-none" style={{ position: 'absolute', left: 16, right: 16, bottom: 104 }}>
          <Snackbar key={snack.id} message={snack.message} onDismiss={() => setSnack(null)} timeoutMs={3500} />
        </View>
      ) : null}
      <Dialog
        visible={!!dialog}
        title={dialog?.title ?? ''}
        body={dialog?.body}
        onDismiss={() => closeDialog(false)}
        actions={[
          { label: t('cancel'), onPress: () => closeDialog(false), style: 'text' },
          { label: dialog?.action ?? '', onPress: () => closeDialog(true), style: actionStyle },
        ]}
      />
      <Dialog
        visible={!!asking}
        title={asking?.title ?? ''}
        body={asking?.body}
        onDismiss={() => closeAsk(null)}
        actions={[
          { label: t('cancel'), onPress: () => closeAsk(null), style: 'text' },
          { label: asking?.action ?? '', onPress: () => closeAsk(typed), style: 'primary' },
        ]}>
        <TextField label={asking?.label ?? ''} value={typed} onChangeText={setTyped} autoFocus selectTextOnFocus
          onSubmitEditing={() => closeAsk(typed)} />
      </Dialog>
      <Sheet visible={!!sheet} title={sheet?.title ?? ''} hint={sheet?.hint} onClose={() => closeSheet(null)}>
        <View>
          {sheet?.items.map((label, i) => (
            <ListRow key={label} title={label} role="checkbox" checked={i === sheet.selected}
              trailingIcon={i === sheet.selected ? 'check' : undefined}
              trailing={i === sheet.selected ? undefined : <View style={{ width: 20 }} />}
              onPress={() => closeSheet(i)} divider={i < sheet.items.length - 1} />
          ))}
        </View>
      </Sheet>
    </Ctx.Provider>
  );
}
