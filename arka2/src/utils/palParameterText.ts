import {l10n as allL10n} from '../locales';
import type {Translations} from '../locales/types';
import type {ParameterDefinition} from '../types/pal';

type BuiltInKey = keyof Translations['components']['palParameters'];

/**
 * A built-in parameter with its texts in the app's language. Built-in schemas
 * are stored in English with each pal; a parameter the person wrote or
 * renamed keeps its own text.
 */
export const localizePalParameter = (
  l10n: Translations,
  parameter: ParameterDefinition,
): ParameterDefinition => {
  const builtIn = allL10n.en.components.palParameters[
    parameter.key as BuiltInKey
  ];
  if (!builtIn || builtIn.label !== parameter.label) {
    return parameter;
  }
  const text = l10n.components.palParameters[parameter.key as BuiltInKey];
  return {
    ...parameter,
    label: text.label,
    ...(parameter.description && {description: text.description}),
    ...(parameter.placeholder && {placeholder: text.placeholder}),
  };
};
