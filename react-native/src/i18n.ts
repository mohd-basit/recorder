// The app follows the phone's language (21 languages, copied from the Java app's strings.xml).
import { getLocales } from 'expo-localization';
import { I18nManager } from 'react-native';
import { packs } from './i18n-packs';

const en = packs.en as Record<string, string | string[]>;
const phone = getLocales()[0];
const code = (phone?.languageCode ?? 'en').toLowerCase();

/** The language the app shows, e.g. "hi"; English when the phone's language isn't translated. */
export const lang = packs[code] ? code : 'en';
/** BCP-47 tag for dates and numbers, e.g. "hi-IN". */
export const locale = phone?.languageTag ?? 'en-US';
export const rtl = lang === 'ar' || lang === 'ur';
I18nManager.allowRTL(true);

const pack = packs[lang] as Record<string, string | string[]>;

/** Words the Java app never needed (it ran on Android only). English until translated. */
const extra: Record<string, string> = {
  iphone_not_ready: 'Recording on iPhone is coming',
  iphone_not_ready_body: 'This version records and writes transcripts on Android. The iPhone version needs its own recorder and speech model, which are not built yet.',
};

/** The design system draws its own icons and pass/fail marks, so drop the text symbols the Java app used. */
function tidy(s: string) {
  return s.replace(/^[‹✓✕⇄★+]\s+/, '').replace(/ {2,}/g, ' ');
}

/** A string in the phone's language; {1}, {2}… are filled with args. */
export function t(key: string, ...args: (string | number)[]): string {
  const raw = pack[key] ?? en[key] ?? extra[key];
  if (typeof raw !== 'string') return key;
  return tidy(raw).replace(/%%/g, '%').replace(/\{(\d)\}/g, (_, n) => String(args[Number(n) - 1] ?? ''));
}

/** A date and time the way the phone's language writes it. */
export function dateTime(ms: number, long = false): string {
  try {
    return new Intl.DateTimeFormat(locale, long
      ? { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit', second: '2-digit', timeZoneName: 'short' }
      : { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit', second: '2-digit' }).format(new Date(ms));
  } catch {
    return new Date(ms).toString();
  }
}

/** A list of strings (Android string-array), e.g. the model names. */
export function tList(key: string): string[] {
  const raw = pack[key] ?? en[key];
  return Array.isArray(raw) ? raw.map(tidy) : [];
}
