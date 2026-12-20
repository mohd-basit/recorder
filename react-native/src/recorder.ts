// What Recorder knows besides the screens: languages, speech models, and the "Send to Claude" text.
import { native, type Line, type Memo } from '../modules/recorder-native';
import { time } from './format';
import { dateTime, t, tList } from './i18n';

/** Language codes Whisper is offered in. "auto" works it out from the first 30 seconds. */
export const LANGUAGES = [
  'auto', 'en', 'hi', 'ur', 'pa', 'bn', 'mr', 'gu', 'ta', 'te', 'kn', 'ml', 'ne', 'ar', 'fa',
  'es', 'fr', 'de', 'it', 'pt', 'ru', 'tr', 'zh', 'ja', 'ko', 'id', 'ms', 'th', 'vi', 'nl',
  'pl', 'uk', 'sw',
];

/** "Detect automatically" or the language's name in the phone's language. */
export function languageLabel(code: string): string {
  if (code === 'auto') return t('detect_automatically');
  return native?.languageName(code) ?? code;
}

/** The language a transcript was written in ("Unknown" when it wasn't recorded). */
export function spokenLabel(code: string): string {
  if (!code || code === 'auto') return t('lang_unknown');
  return native?.languageName(code) ?? code;
}

export const modelName = (i: number) => tList('model_names')[i] ?? '';
export const modelDesc = (i: number) => tList('model_descs')[i] ?? '';

/** The chat the owner set up for meetings (changeable in Settings). */
export const DEFAULT_CHAT = 'cse_01RUJv4DzwAE6XhGnSi54VTG';
export const DAYS_KEPT_AFTER_SENDING = 30;

/** Turns what was saved (a link, a chat ID or a session ID) into a claude.ai link, or null. */
export function chatLink(v: string | null | undefined): string | null {
  if (!v) return null;
  const s = v.trim();
  const link = s.match(/https:\/\/claude\.ai\/\S+/);
  if (link) return link[0];
  if (/^(cse|session)_[A-Za-z0-9]+$/.test(s)) return `https://claude.ai/code/${s}`;
  if (/^[0-9a-fA-F-]{36}$/.test(s)) return `https://claude.ai/chat/${s}`;
  return null;
}

/** All the lines as one paragraph, for copying, sharing and search. */
export const plain = (lines: Line[]) => lines.map((l) => l.text.trim()).filter(Boolean).join(' ');

/** The transcript as text for Claude: title, date and timestamped lines. */
export function forClaude(m: Memo, lines: Line[]): string {
  const out = [t('claude_meeting', m.title), dateTime(m.date), t('claude_transcript_header'), ''];
  for (const l of lines) {
    const x = l.text.trim();
    if (x) out.push(`[${time(l.start)}] ${x}`);
  }
  return out.join('\n') + '\n';
}
