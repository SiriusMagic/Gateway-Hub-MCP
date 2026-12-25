import {runInAction} from 'mobx';

import nativaReal from '../../specs/NativeArkaMotor';
import {ModelOrigin} from '../../utils/types';
import {MANTENER_MS, modelStore} from '../ModelStore';

jest.unmock('../../store');
jest.mock('../../specs/NativeArkaMotor', () => ({
  __esModule: true,
  default: {avisarLuego: jest.fn(), noAvisar: jest.fn(), onSoltar: jest.fn()},
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
// La tienda escucha al crearse.
const suelta = nativa.onSoltar.mock.calls[0][0];
const vuelta = () => new Promise(r => setImmediate(r));
const release = jest.fn();

beforeEach(async () => {
  await modelStore.conLista;
  jest.clearAllMocks();
  runInAction(() => {
    modelStore.useAutoRelease = true;
    modelStore.mantenerAlSalir = false;
    modelStore.wasAutoReleased = false;
    modelStore.models = [];
    modelStore.context = {release} as any;
    modelStore.activeModelId = 'm';
    modelStore.appState = 'active';
  });
});

it('de fábrica se suelta al salir, como siempre', async () => {
  await modelStore.handleAppStateChange('background');
  expect(release).toHaveBeenCalledTimes(1);
  expect(nativa.avisarLuego).not.toHaveBeenCalled();
});

describe('encendido', () => {
  beforeEach(() => modelStore.updateMantenerAlSalir(true));

  it.each(['TIEMPO', 'MEMORIA'])('sigue cargado hasta %s', async motivo => {
    expect(MANTENER_MS).toBe(300_000);
    await modelStore.handleAppStateChange('background');
    expect(nativa.avisarLuego).toHaveBeenCalledWith('modelo', MANTENER_MS);
    suelta({que: 'voz', motivo});
    await vuelta();
    expect(release).not.toHaveBeenCalled();
    suelta({que: 'modelo', motivo});
    await vuelta();
    expect(release).toHaveBeenCalledTimes(1);
    // Al volver se carga otra vez.
    expect(modelStore.wasAutoReleased).toBe(true);
  });

  it('si vuelve antes, ni se suelta ni se recarga', async () => {
    await modelStore.handleAppStateChange('background');
    await modelStore.handleAppStateChange('active');
    expect(nativa.noAvisar).toHaveBeenCalledWith('modelo');
    suelta({que: 'modelo', motivo: 'TIEMPO'});
    await vuelta();
    expect(release).not.toHaveBeenCalled();
    expect(modelStore.wasAutoReleased).toBe(false);
  });

  it('no corta lo que escribe para otra app, salvo que falte memoria', async () => {
    await modelStore.handleAppStateChange('background');
    runInAction(() => {
      modelStore.engine = {stopCompletion: jest.fn()} as any;
    });
    const turno = modelStore.tryLendGeneration()!;
    expect(modelStore.isGenerationBusy).toBe(true);
    suelta({que: 'modelo', motivo: 'TIEMPO'});
    await vuelta();
    expect(release).not.toHaveBeenCalled();
    expect(nativa.avisarLuego).toHaveBeenCalledTimes(2);
    suelta({que: 'modelo', motivo: 'MEMORIA'});
    await vuelta();
    turno.end();
    await vuelta();
    expect(release).toHaveBeenCalledTimes(1);
  });

  it('no aplica a un modelo remoto ni con la liberación apagada', async () => {
    modelStore.updateUseAutoRelease(false);
    await modelStore.handleAppStateChange('background');
    modelStore.updateUseAutoRelease(true);
    runInAction(() => {
      modelStore.appState = 'active';
      modelStore.models = [{id: 'm', origin: ModelOrigin.REMOTE} as any];
    });
    await modelStore.handleAppStateChange('background');
    expect(nativa.avisarLuego).not.toHaveBeenCalled();
    expect(release).not.toHaveBeenCalled();
  });
});
