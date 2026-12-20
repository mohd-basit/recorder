// The recorder, transcriber, model download and player all change over time; the screens read them
// a few times a second (faster while recording, for the clock and level meter), like the Java app did.
import React, { createContext, useContext, useEffect, useState } from 'react';
import { AppState } from 'react-native';
import { native, type Status } from '../modules/recorder-native';

const idle: Status = {
  recording: false, paused: false, elapsed: 0, level: 0, current: null, percent: 0, stage: '', error: null,
  live: [], waiting: [], downloading: -1, dlDone: 0, dlTotal: 0, dlResult: null, playingId: null, isPlaying: false, position: 0,
};

const Ctx = createContext<Status>(idle);
export const useStatus = () => useContext(Ctx);

export function StatusProvider({ children }: { children: React.ReactNode }) {
  const [s, setS] = useState<Status>(() => native?.status() ?? idle);
  const [active, setActive] = useState(AppState.currentState === 'active');
  useEffect(() => {
    const sub = AppState.addEventListener('change', (st) => setActive(st === 'active'));
    return () => sub.remove();
  }, []);
  useEffect(() => {
    if (!native || !active) return;
    let stop = false;
    let timer: ReturnType<typeof setTimeout>;
    const tick = () => {
      if (stop) return;
      const next = native!.status();
      setS(next);
      const busy = next.isPlaying || next.downloading >= 0 || next.current !== null;
      timer = setTimeout(tick, next.recording ? 100 : busy ? 300 : 1000);
    };
    tick();
    return () => { stop = true; clearTimeout(timer); };
  }, [active]);
  return <Ctx.Provider value={s}>{children}</Ctx.Provider>;
}
