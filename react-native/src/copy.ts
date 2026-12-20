import * as Clipboard from 'expo-clipboard';
import { t } from './i18n';

/** Copies text and says what was copied. */
export async function copy(what: string, text: string, toast: (m: string) => void) {
  await Clipboard.setStringAsync(text);
  toast(t('copied', what));
}
