// Android-only native side of Recorder (modules/recorder-native/android): recording into the phone's
// Recordings folder, writing transcripts with whisper.cpp, speech-model downloads and playback.
// On iPhone the module is absent and the app says recording isn't ready there yet.
import { requireOptionalNativeModule } from 'expo';

export type Memo = { id: number; uri: string | null; title: string; date: number; duration: number; text: string | null };
export type Line = { start: number; end: number; text: string };
export type Transcript = { language: string; english: boolean; model: number; sent: number; lines: Line[] };
export type Model = { size: string; have: boolean; local: boolean };
export type Prefs = { model: number; lang: string; auto: boolean; autodel: boolean; chat: string | null };
export type Status = {
  recording: boolean; paused: boolean; elapsed: number; level: number;
  current: number | null; percent: number; stage: string; error: string | null; live: Line[]; waiting: number[];
  downloading: number; dlDone: number; dlTotal: number; dlResult: string | null;
  playingId: number | null; isPlaying: boolean; position: number;
};

type RecorderNative = {
  prefs(): Prefs;
  setInt(key: string, v: number): void;
  setBool(key: string, v: boolean): void;
  setString(key: string, v: string): void;
  readPermission(): string;
  memos(): Promise<Memo[]>;
  transcript(id: number): Transcript | null;
  markSent(id: number, title: string, date: number): void;
  deleteTranscript(id: number): void;
  languageName(code: string): string;
  cleanUp(): Promise<boolean>;
  deleteRecording(id: number, uri: string): Promise<boolean>;
  rename(uri: string, name: string): Promise<boolean>;
  record(action: 'start' | 'pause' | 'resume' | 'stop'): void;
  transcribe(id: number, uri: string, title: string, language: string, english: boolean, model: number): void;
  stopTranscribe(id: number): void;
  models(): Model[];
  download(model: number): void;
  stopDownload(): void;
  clearDownloadResult(): void;
  removeModel(model: number): boolean;
  status(): Status;
  togglePlay(id: number, uri: string): boolean;
  seek(id: number, uri: string, ms: number, start: boolean): boolean;
  releasePlayer(): void;
  shareAudio(uri: string, title: string): boolean;
  claudeInstalled(): boolean;
  openClaudeChat(link: string, label: string, text: string): boolean;
  sendText(subject: string, text: string, toClaude: boolean, chooserTitle: string): boolean;
};

export const native = requireOptionalNativeModule<RecorderNative>('RecorderNative');
