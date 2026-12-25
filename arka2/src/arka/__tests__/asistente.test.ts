import {runInAction} from 'mobx';

import nativaReal from '../../specs/NativeArkaAsistente';
import {asrStore} from '../../store';
import {
  abrirAjustesDelAsistente,
  alAbrirElPanel,
  estadoDelAsistente,
  seguirLaVoz,
} from '../asistente';

jest.mock('../../specs/NativeArkaAsistente', () => ({
  __esModule: true,
  default: {
    estado: jest.fn(),
    ajustes: jest.fn(),
    voz: jest.fn(),
    onPanel: jest.fn(),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const espera = () => new Promise(r => setImmediate(r));

beforeEach(() => jest.clearAllMocks());

it('le dice al panel el modelo de voz del dictado, y sus cambios', async () => {
  const dejar = seguirLaVoz();
  expect(nativa.voz).not.toHaveBeenCalled();
  await espera();
  expect(nativa.voz).toHaveBeenLastCalledWith(asrStore.selectedTier, '');
  runInAction(() => {
    asrStore.selectedTier = 'cohere';
  });
  expect(nativa.voz).toHaveBeenLastCalledWith('cohere', '');
  dejar();
  runInAction(() => {
    asrStore.selectedTier = 'base';
  });
  expect(nativa.voz).toHaveBeenCalledTimes(2);
  // Quitado antes de haber leído lo guardado: no dice nada.
  seguirLaVoz()();
  await espera();
  expect(nativa.voz).toHaveBeenCalledTimes(2);
});

it('si Android falla, no pasa nada', async () => {
  const aviso = jest.spyOn(console, 'warn').mockImplementation(() => {});
  nativa.estado.mockRejectedValue(new Error('no'));
  nativa.ajustes.mockRejectedValue(new Error('no'));
  expect(await estadoDelAsistente()).toBeUndefined();
  expect(await abrirAjustesDelAsistente()).toBe(false);
  aviso.mockRestore();
});

it('avisa cuando se abre el panel, hasta que se deja de escuchar', () => {
  const remove = jest.fn();
  nativa.onPanel.mockReturnValue({remove});
  const hacer = jest.fn();
  const dejar = alAbrirElPanel(hacer);
  nativa.onPanel.mock.calls[0][0]();
  expect(hacer).toHaveBeenCalledTimes(1);
  dejar();
  expect(remove).toHaveBeenCalled();
});
