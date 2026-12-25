import {useMemo} from 'react';
import {StyleSheet} from 'react-native';

import {motivoDe} from '../../arka/codigo/codigo';
import {useTheme} from '../../hooks';
import {t} from '../../locales';
import type {Translations} from '../../locales/types';
import type {Theme} from '../../utils/types';

export type Textos = Translations['arka']['code'];

export const useEstilosDeCodigo = () => {
  const theme = useTheme();
  return useMemo(() => crear(theme), [theme]);
};

/** Lo que se le dice a la persona cuando algo no se pudo. */
export const porque = (textos: Textos, e: unknown): string => {
  const {motivo, que} =
    typeof e === 'string' ? {motivo: e, que: ''} : motivoDe(e);
  const texto = textos.why[motivo as keyof Textos['why']] ?? textos.why.FALLO;
  return t(texto as string, {what: que}).replace(/: $/, '.');
};

export const izquierda = StyleSheet.create({
  boton: {justifyContent: 'flex-start'},
});

const crear = (theme: Theme) =>
  StyleSheet.create({
    pantalla: {flex: 1, backgroundColor: theme.colors.surface},
    pestanas: {paddingHorizontal: 12, paddingVertical: 8},
    cuerpo: {flex: 1},
    lista: {padding: 16, paddingBottom: 24, gap: 12},
    persona: {
      alignSelf: 'flex-end',
      maxWidth: '88%',
      padding: 12,
      borderRadius: 16,
      color: theme.colors.onSurface,
      backgroundColor: theme.colors.surfaceVariant,
    },
    arka: {
      alignSelf: 'stretch',
      padding: 12,
      gap: 6,
      borderRadius: 12,
      backgroundColor: theme.colors.background,
    },
    texto: {color: theme.colors.onSurface},
    detalle: {color: theme.colors.onSurfaceVariant},
    fallo: {color: theme.colors.error},
    botones: {flexDirection: 'row', flexWrap: 'wrap', gap: 8},
    fila: {flexDirection: 'row', alignItems: 'center', gap: 8},
    crece: {flex: 1},
    escribir: {
      flexDirection: 'row',
      alignItems: 'flex-end',
      paddingHorizontal: 12,
      paddingTop: 8,
      paddingBottom: 8,
      gap: 4,
      backgroundColor: theme.colors.background,
    },
    campo: {flex: 1, maxHeight: 140, backgroundColor: theme.colors.background},
    encima: {paddingHorizontal: 16, paddingVertical: 8, gap: 6},
    pagina: {flex: 1},
    codigo: {
      fontFamily: 'monospace',
      fontSize: 12,
      lineHeight: 18,
      color: theme.colors.onSurface,
    },
    mas: {backgroundColor: 'rgba(46, 160, 67, 0.20)'},
    menos: {backgroundColor: 'rgba(248, 81, 73, 0.20)'},
  });
