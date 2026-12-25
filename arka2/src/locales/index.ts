import _ from 'lodash';
import dayjs from 'dayjs';

import enData from './en.json';

import type {Translations} from './types';

// ─── Language Registry (single source of truth) ──────────────────────
// Arka se ofrece en español e inglés, completos. Los otros JSON siguen en
// esta carpeta, pero nada los pide y no entran en el APK.
// To add a language: 1) add entry here, 2) place JSON in src/locales/,
// 3) add case to requireLanguageData(), 4) add getter to l10n object,
// 5) add the dayjs locale to initLocale(), 6) run `yarn verify:fonts` — if it
// reports letters missing from the bundled Fraunces subset, add the locale to
// NON_LATIN_LOCALES in src/theme/tokens/typography.ts so headlines fall back
// to Inter. 7) add it to Kotlin's `Idioma` and to both strings.xml.
const languageRegistry = {
  en: {displayName: 'English (EN)'},
  es: {displayName: 'Español (ES)'},
} as const;

export type AvailableLanguage = keyof typeof languageRegistry;
export const supportedLanguages = Object.keys(
  languageRegistry,
) as AvailableLanguage[];

export const languageDisplayNames: Record<AvailableLanguage, string> = {
  en: languageRegistry.en.displayName,
  es: languageRegistry.es.displayName,
};

/**
 * El idioma de Arka para un código cualquiera (el del teléfono, o uno guardado
 * que ya no se ofrece): español si es español de cualquier país; si no, inglés.
 */
export const idiomaDe = (codigo: string | undefined): AvailableLanguage =>
  /^es(?![a-z])/i.test(codigo ?? '') ? 'es' : 'en';

// ─── Lazy Loading ────────────────────────────────────────────────────
const cache: Partial<Record<AvailableLanguage, Translations>> = {
  en: enData,
};

// Metro bundles these at build time, but JS doesn't parse them until require() is called
function requireLanguageData(lang: AvailableLanguage): object | null {
  switch (lang) {
    case 'es':
      return require('./es.json');
    default:
      return null;
  }
}

function getTranslations(lang: AvailableLanguage): Translations {
  if (cache[lang]) {
    return cache[lang]!;
  }
  const langData = requireLanguageData(lang);
  const merged: Translations = langData
    ? _.merge({}, enData, langData)
    : enData;
  cache[lang] = merged;
  return merged;
}

// Expose cache keys for testing lazy-loading behavior
export function _testGetCacheKeys(): string[] {
  return Object.keys(cache);
}

// ─── Getter-based l10n object ────────────────────────────────────────
// Looks like {en: Translations, es: Translations} but only loads
// non-en languages on first property access.
export const l10n = {
  get en(): Translations {
    return enData;
  },
  get es(): Translations {
    return getTranslations('es');
  },
};

// ─── Interpolation helper ────────────────────────────────────────────
/**
 * Typed interpolation helper.
 * Replaces all {{placeholder}} patterns in the template with values from the params object.
 *
 * @example
 * t(l10n.en.storage.lowStorage, { modelSize: '4 GB', freeSpace: '2 GB' })
 * // => 'Storage low! Model 4 GB > 2 GB free'
 */
export function t(
  template: string,
  params: Record<string, string | number>,
): string {
  return template.replace(/\{\{(\w+)\}\}/g, (_match, key) =>
    String(params[key] ?? `{{${key}}}`),
  );
}

// ─── Dayjs locale ───────────────────────────────────────────────────
export const initLocale = (locale?: AvailableLanguage) => {
  const locales: Record<AvailableLanguage, unknown> = {
    en: require('dayjs/locale/en'),
    es: require('dayjs/locale/es'),
  };

  locale ? locales[locale] : locales.en;
  dayjs.locale(locale);
};
