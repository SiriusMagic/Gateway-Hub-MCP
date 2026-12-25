/** Cambiar entre el modelo de este teléfono y el del teléfono servidor, siempre porque la persona lo pide. */
import {modelStore} from '../store';
import {ID_DEL_SERVIDOR} from '../utils/arka';
import type {Model} from '../utils/types';

import {servidorStore} from './servidor';

export const contestaElServidor = (): boolean =>
  !!modelStore.activeModelId?.startsWith(`${ID_DEL_SERVIDOR}/`);

/** Primero se mira si está: si no, falla con el motivo y no cambia nada. */
export const usarServidor = async (): Promise<void> => {
  await servidorStore.mirar();
  const modelo = modelStore.servidorModels[0];
  if (modelo && !contestaElServidor()) {
    await modelStore.selectModel(modelo);
  }
};

/** Vuelve al último modelo de aquí. Sin ninguno, el chat queda sin modelo. */
export const dejarServidor = async (): Promise<Model | undefined> => {
  const modelo = modelStore.modeloDeAqui;
  if (!contestaElServidor()) {
    return modelo;
  }
  if (modelo) {
    await modelStore.selectModel(modelo);
  } else {
    await modelStore.manualReleaseContext();
  }
  return modelo;
};
