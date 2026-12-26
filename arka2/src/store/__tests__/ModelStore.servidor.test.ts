jest.unmock('../ModelStore');
// Lo que cambia quién contesta usa la tienda de verdad.
jest.mock('..', () => ({
  get modelStore() {
    return require('../ModelStore').modelStore;
  },
  get uiStore() {
    return require('../UIStore').uiStore;
  },
}));

import {runInAction} from 'mobx';

import {MotorDelServidor, servidorStore} from '../../arka/servidor';
import {dejarServidor, usarServidor} from '../../arka/quienContesta';
import {serverStore} from '../ServerStore';
import {modelStore} from '../ModelStore';

const estado = {
  emparejado: true,
  nombre: 'El viejo',
  modelo: 'Qwen',
  contexto: 8192,
  directo: false,
};
const poner = (emparejado: boolean) =>
  runInAction(() => {
    servidorStore.estado = {...estado, emparejado};
  });

afterEach(() => {
  jest.restoreAllMocks();
  poner(false);
});

it('«Modelo de El viejo» solo está en la lista si está emparejado', () => {
  poner(false);
  expect(modelStore.servidorModels).toEqual([]);
  poner(true);
  const [m] = modelStore.servidorModels;
  expect(modelStore.availableModels).toContainEqual(m);
  expect(m.name).toContain('El viejo');
  expect(m.author).toBe('Qwen');
  expect(modelStore.displayModels).not.toContainEqual(m);
  expect(modelStore.remoteModels).toEqual([]);
});

it('se elige solo si contesta, y se deja cuando se pide', async () => {
  poner(true);
  const caps = jest.spyOn(serverStore, 'fetchRemoteModelCaps');
  const mira = jest
    .spyOn(servidorStore, 'mirar')
    .mockRejectedValueOnce(new Error('NO_ESTA'));
  await expect(usarServidor()).rejects.toThrow('NO_ESTA');
  expect(modelStore.engine).toBeUndefined();

  mira.mockResolvedValue(estado);
  await usarServidor();
  expect(modelStore.engine).toBeInstanceOf(MotorDelServidor);
  expect(modelStore.activeModel?.name).toContain('El viejo');
  expect(modelStore.lastUsedModelId).toBeUndefined();
  expect(caps).not.toHaveBeenCalled();

  // Si el otro teléfono cambia de modelo sigue siendo el mismo en la lista.
  runInAction(() => {
    servidorStore.estado = {...estado, modelo: 'Otro'};
  });
  expect(modelStore.activeModel?.author).toBe('Otro');

  // Vuelve al que haya en este teléfono, y la red directa se suelta.
  const suelta = jest.spyOn(servidorStore, 'soltar');
  const aqui = modelStore.modeloDeAqui;
  expect(aqui?.isDownloaded).toBe(true);
  expect(await dejarServidor()).toBe(aqui);
  expect(modelStore.activeModelId).toBe(aqui?.id);
  expect(suelta).toHaveBeenCalled();
  await usarServidor();

  // Sin ninguno aquí, el chat se queda sin modelo.
  const antes = modelStore.models;
  runInAction(() => {
    modelStore.models = [];
  });
  expect(await dejarServidor()).toBeUndefined();
  runInAction(() => {
    modelStore.models = antes;
  });
  expect(modelStore.engine).toBeUndefined();
});
