import {Alert} from 'react-native';

import AsyncStorage from '@react-native-async-storage/async-storage';
import {runInAction} from 'mobx';

import nativaReal from '../../specs/NativeArkaMigracion';
import {l10n} from '../../locales';
import {asrStore, modelStore} from '../../store';
import {contarMigracion, migracionStore} from '../migracion';

jest.mock('../../specs/NativeArkaMigracion', () => ({
  __esModule: true,
  default: Object.fromEntries(
    [
      'estado',
      'mover',
      'registrado',
      'devolver',
      'reintentar',
      'borrar',
      'borrarChats',
      'avisoVisto',
    ].map(n => [n, jest.fn()]),
  ),
}));
jest.mock('@react-native-async-storage/async-storage', () => ({
  __esModule: true,
  default: {getItem: jest.fn()},
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const RUTA = '/files/models/local/';

let pendientes: Array<{id: string; nombre: string; tipo: string}>;
let sobran: any[];
let guarda: boolean;
let abre: boolean;
const mas = (id: string, tipo = 'chat') => ({
  id,
  nombre: id,
  tipo,
  bytes: 1e9,
});

beforeEach(() => {
  jest.clearAllMocks();
  jest.useFakeTimers();
  jest.spyOn(console, 'warn').mockImplementation(() => {});
  pendientes = [];
  sobran = [];
  guarda = true;
  abre = true;
  nativa.estado.mockImplementation(async () =>
    JSON.stringify({
      chats: 2,
      danados: 0,
      traidos: ['a'],
      pendientes,
      sobran,
      enlazados: [],
      aviso: true,
    }),
  );
  nativa.mover.mockImplementation(async id =>
    JSON.stringify({ruta: RUTA + id}),
  );
  nativa.registrado.mockImplementation(async id => {
    pendientes = pendientes.filter(p => p.id !== id);
    return true;
  });
  nativa.devolver.mockResolvedValue(true);
  runInAction(() => {
    modelStore.models = [];
    asrStore.downloadStates['large-turbo'] = 'not_installed';
  });
  (modelStore.addLocalModel as jest.Mock).mockImplementation(async fullPath =>
    runInAction(() => {
      modelStore.models.push({
        id: fullPath,
        fullPath,
        ggufMetadata: abre ? {} : undefined,
      } as any);
    }),
  );
  (AsyncStorage.getItem as jest.Mock).mockImplementation(async () =>
    JSON.stringify({models: guarda ? modelStore.models : []}),
  );
});
afterEach(() => {
  jest.useRealTimers();
  jest.restoreAllMocks();
});
const traer = async () => {
  const p = migracionStore.traerModelos();
  await jest.advanceTimersByTimeAsync(10_000);
  await p;
};

it('trae uno a uno; si uno falla, sigue con los demás', async () => {
  pendientes = [mas('a.gguf'), mas('malo.gguf'), mas('t', 'large-turbo')];
  nativa.mover.mockImplementation(async id => {
    if (id === 'malo.gguf') {
      throw new Error('DANADO');
    }
    return JSON.stringify({ruta: RUTA + id});
  });
  await traer();
  expect(modelStore.addLocalModel).toHaveBeenCalledTimes(1);
  expect(asrStore.tierInstalled).toHaveBeenCalledWith('large-turbo');
  expect(nativa.registrado.mock.calls).toEqual([['a.gguf'], ['t']]);
  expect(migracionStore.trabajando).toBe('');
});

it('solo lo da por traído cuando la lista está guardada, y no lo repite', async () => {
  pendientes = [mas('a.gguf')];
  guarda = false;
  await traer();
  expect(nativa.registrado).not.toHaveBeenCalled();
  guarda = true;
  await traer();
  await traer();
  expect(modelStore.addLocalModel).toHaveBeenCalledTimes(1);
  expect(nativa.registrado).toHaveBeenCalledTimes(1);
  expect(modelStore.models).toHaveLength(1);
});

it('el que el motor no abre vuelve a su sitio', async () => {
  pendientes = [mas('a.gguf')];
  abre = false;
  await traer();
  expect(nativa.devolver).toHaveBeenCalledWith('a.gguf');
  expect(modelStore.removeModelByFullPath).toHaveBeenCalledWith(
    `${RUTA}a.gguf`,
  );
  expect(nativa.registrado).not.toHaveBeenCalled();
});

it('los dos ficheros de Cohere se dan por traídos cuando están los dos', async () => {
  pendientes = [mas('dec', 'cohere'), mas('mmproj', 'cohere')];
  (asrStore.tierInstalled as jest.Mock).mockResolvedValueOnce(false);
  await traer();
  expect(nativa.mover).toHaveBeenCalledTimes(2);
  expect(nativa.registrado.mock.calls).toEqual([['dec'], ['mmproj']]);
});

it('no se cruza con una descarga de voz en marcha', async () => {
  pendientes = [mas('t', 'large-turbo')];
  runInAction(() => {
    asrStore.downloadStates['large-turbo'] = 'downloading';
  });
  await traer();
  expect(nativa.mover).not.toHaveBeenCalled();
});

it('lo cuenta al terminar, una vez, y nunca borra solo', async () => {
  const alerta = jest.spyOn(Alert, 'alert').mockImplementation(() => {});
  sobran = [{...mas('x.bin'), porque: 'NO_SIRVE'}];
  await traer();
  contarMigracion(l10n.es);
  const [, texto, botones] = alerta.mock.calls[0];
  expect(texto).toContain('Chats copiados: 2.');
  expect(texto).toMatch(/Archivos que esta versión no usa: 1\. Ocupan 1/);
  expect(botones).toHaveLength(1);
  botones?.[0].onPress?.();
  expect(nativa.avisoVisto).toHaveBeenCalled();
  expect(nativa.borrar).not.toHaveBeenCalled();
});

it('el archivo de chats antiguo: si Android se niega, falla y sigue ahí', async () => {
  nativa.estado.mockResolvedValue(JSON.stringify({chats: 0, antiguo: 0}));
  nativa.borrarChats.mockResolvedValue(false);
  await expect(migracionStore.borrarChats()).rejects.toThrow();
  expect(nativa.estado).not.toHaveBeenCalled();
  nativa.borrarChats.mockResolvedValue(true);
  await migracionStore.borrarChats();
  expect(nativa.estado).toHaveBeenCalled();
});
