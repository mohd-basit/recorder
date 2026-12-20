import { dateTime, locale, t } from './i18n';

/** 0:07, 12:45, 1:02:03 — the way the Java app showed lengths and positions. */
export function time(ms: number): string {
  const s = Math.max(0, Math.floor(ms / 1000));
  const two = (n: number) => String(n).padStart(2, '0');
  if (s >= 3600) return `${Math.floor(s / 3600)}:${two(Math.floor(s / 60) % 60)}:${two(s % 60)}`;
  return `${Math.floor(s / 60)}:${two(s % 60)}`;
}

/** "5 minutes ago", "yesterday", or a date, in the phone's language. */
export function ago(ms: number): string {
  const diff = ms - Date.now();
  const abs = Math.abs(diff);
  try {
    const rtf = new Intl.RelativeTimeFormat(locale, { numeric: 'auto' });
    if (abs < 60_000) return rtf.format(0, 'minute');
    if (abs < 3_600_000) return rtf.format(Math.round(diff / 60_000), 'minute');
    if (abs < 86_400_000) return rtf.format(Math.round(diff / 3_600_000), 'hour');
    if (abs < 7 * 86_400_000) return rtf.format(Math.round(diff / 86_400_000), 'day');
  } catch {
    // Older engines without relative time: fall through to the date.
  }
  return day(ms);
}

/** A date without the time, e.g. "20 Dec 2026". */
export function day(ms: number): string {
  try {
    return new Intl.DateTimeFormat(locale, { day: 'numeric', month: 'short', year: 'numeric' }).format(new Date(ms));
  } catch {
    return new Date(ms).toDateString();
  }
}

/** Date, time and length for a recording's header. */
export function when(ms: number, duration: number): string {
  return `${dateTime(ms)} · ${time(duration)}`;
}

export const lang = (code: string, name: (c: string) => string) =>
  code === 'auto' ? t('detect_automatically') : name(code);
