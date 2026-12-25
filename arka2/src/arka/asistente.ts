/**
 * El asistente del teléfono visto desde Arka. El panel es nativo y no espera a
 * esta interfaz: aquí solo se le dice qué modelo de voz usa la persona, se lee
 * si Arka es el asistente y se avisa cuando el panel se abre encima.
 */
import {reaction} from 'mobx';

import nativa, {type EstadoDelAsistente} from '../specs/NativeArkaAsistente';
import {asrStore} from '../store';

export type {EstadoDelAsistente};

export const hayAsistente = (): boolean => !!nativa;

export const estadoDelAsistente = async (): Promise<
  EstadoDelAsistente | undefined
> => {
  try {
    return await nativa?.estado();
  } catch (e) {
    console.warn('[arka] asistente:', e);
    return undefined;
  }
};

/** La página de Android donde se elige o se quita. */
export const abrirAjustesDelAsistente = async (): Promise<boolean> => {
  try {
    return (await nativa?.ajustes()) ?? false;
  } catch {
    return false;
  }
};

/** El panel oye con el mismo modelo y en el mismo idioma que el dictado. */
export const seguirLaVoz = (): (() => void) => {
  if (!nativa) {
    return () => {};
  }
  let vivo = true;
  let dejar = () => {};
  // Antes de leer lo guardado, el modelo elegido todavía es el de fábrica.
  asrStore.whenReconciled().finally(() => {
    if (vivo) {
      dejar = reaction(
        () => [asrStore.selectedTier, asrStore.spokenLanguage ?? ''] as const,
        ([modelo, idioma]) => nativa?.voz(modelo, idioma),
        {fireImmediately: true},
      );
    }
  });
  return () => {
    vivo = false;
    dejar();
  };
};

/** El panel se abrió encima de Arka: dos micrófonos harían la orden dos veces. */
export const alAbrirElPanel = (hacer: () => void): (() => void) => {
  const oye = nativa?.onPanel(hacer);
  return () => oye?.remove();
};
