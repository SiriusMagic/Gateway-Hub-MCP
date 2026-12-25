import {runInAction} from 'mobx';

import {LocalCompletionEngine} from '../../api/completionEngines';
import nativaReal from '../../specs/NativeArkaMotor';
import {
  asrStore,
  chatSessionStore,
  modelStore,
  voiceModeStore,
} from '../../store';
import {whisperAsrEngine} from '../../services/asr';
import {MotorDelWorkflow} from '../salida';
import {MotorDelServidor} from '../servidor';
import {l10n} from '../../locales';
import {prestarMotor} from '../motor';

jest.mock('../../specs/NativeArkaMotor', () => ({
  __esModule: true,
  default: {
    escuchando: jest.fn(),
    aceptar: jest.fn(),
    contestar: jest.fn(),
    rechazar: jest.fn(),
    onTexto: jest.fn(),
    onDictado: jest.fn(),
    onPara: jest.fn(),
    onSoltar: jest.fn(),
    avisarLuego: jest.fn(),
    noAvisar: jest.fn(),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;

const pedido = {
  id: 'p1',
  sistema: 'Eres un editor',
  usuario: 'pon música',
  temperatura: 0.2,
  limite: 256,
};
const completion = jest.fn();
const stopCompletion = jest.fn();
const ponMotor = (engine: unknown) =>
  runInAction(() => {
    modelStore.engine = engine as any;
  });
const vuelta = () => new Promise(r => setImmediate(r));
const ponVoz = (captureState: string) =>
  runInAction(() => {
    (asrStore as any).captureState = captureState;
  });

const ponVozLista = (lista: boolean) =>
  runInAction(() => {
    asrStore.downloadStates[asrStore.selectedTier] = lista
      ? 'ready'
      : 'not_installed';
  });

let pide: (p: typeof pedido) => void;
let dicta: (p: {id: string; audio: string}) => void;
let para: (id: string) => void;
let suelta: (a: {que: string; motivo: string}) => void;
let deja: () => void;

beforeEach(async () => {
  jest.clearAllMocks();
  completion.mockReset().mockResolvedValue({text: 'x', content: 'Mejor.'});
  stopCompletion.mockReset().mockResolvedValue(undefined);
  nativa.aceptar.mockResolvedValue(true);
  nativa.onTexto.mockImplementation(f => {
    pide = f;
    return {remove: jest.fn()};
  });
  nativa.onDictado.mockImplementation(f => {
    dicta = f;
    return {remove: jest.fn()};
  });
  nativa.onSoltar.mockImplementation(f => {
    suelta = f;
    return {remove: jest.fn()};
  });
  nativa.onPara.mockImplementation(f => {
    para = f;
    return {remove: jest.fn()};
  });
  ponMotor(new LocalCompletionEngine({completion, stopCompletion} as any));
  ponVoz('idle');
  ponVozLista(true);
  deja = prestarMotor();
  await vuelta();
});
afterEach(() => {
  deja();
  ponMotor(undefined);
  ponVoz('idle');
});

it('escribe con el modelo del teléfono y no toca el chat', async () => {
  pide(pedido);
  await vuelta();
  expect(nativa.escuchando).toHaveBeenCalledTimes(1);
  expect(completion.mock.calls[0][0]).toMatchObject({
    messages: [
      {role: 'system', content: 'Eres un editor'},
      {role: 'user', content: 'pon música'},
    ],
    n_predict: 256,
    enable_thinking: false,
  });
  expect(completion.mock.calls[0][0].tools).toBeUndefined();
  expect(nativa.contestar).toHaveBeenCalledWith('p1', 'Mejor.', '');
  expect(chatSessionStore.addMessageToCurrentSession).not.toHaveBeenCalled();
  expect(modelStore.isGenerationBusy).toBe(false);
});

it('sin modelo, con Tu Workflow o con el teléfono servidor, dice que no en el acto', () => {
  for (const motor of [
    undefined,
    new MotorDelWorkflow(() => l10n.es),
    new MotorDelServidor(
      () => l10n.es,
      () => undefined,
    ),
  ]) {
    ponMotor(motor);
    pide(pedido);
    expect(nativa.rechazar).toHaveBeenLastCalledWith('p1', 'SIN_MODELO');
  }
  expect(nativa.aceptar).not.toHaveBeenCalled();
});

it('si la persona usa el modelo o la voz, no se presta ni la interrumpe', () => {
  const suyo = modelStore.tryAcquireGeneration()!;
  pide(pedido);
  expect(nativa.rechazar).toHaveBeenLastCalledWith('p1', 'OCUPADO');
  expect(suyo.signal.aborted).toBe(false);
  suyo.end();

  ponVoz('recording');
  pide({...pedido, id: 'p2'});
  expect(nativa.rechazar).toHaveBeenLastCalledWith('p2', 'OCUPADO');
  ponVoz('idle');

  runInAction(() => voiceModeStore.setPhase('listening'));
  pide({...pedido, id: 'p3'});
  runInAction(() => voiceModeStore.setPhase('closed'));
  expect(nativa.rechazar).toHaveBeenLastCalledWith('p3', 'OCUPADO');
  expect(completion).not.toHaveBeenCalled();
});

it('la persona escribe a medias: el préstamo se corta y ella sigue', async () => {
  let acaba: (r: unknown) => void = () => {};
  completion.mockReturnValue(new Promise(r => (acaba = r)));
  stopCompletion.mockImplementation(async () =>
    acaba({text: 'a med', content: 'a med', interrupted: true}),
  );
  pide(pedido);
  await vuelta();
  const suyo = await modelStore.acquireGeneration();
  expect(stopCompletion).toHaveBeenCalledTimes(1);
  expect(suyo).not.toBeNull();
  expect(nativa.rechazar).toHaveBeenLastCalledWith('p1', 'OCUPADO');
  expect(nativa.contestar).not.toHaveBeenCalled();
  suyo!.end();
});

it('cancelar, llegar tarde, cortarse o fallar no deja nada ocupado', async () => {
  let acaba: (r: unknown) => void = () => {};
  completion.mockReturnValueOnce(new Promise(r => (acaba = r)));
  stopCompletion.mockImplementation(async () => acaba({text: '', content: ''}));
  pide(pedido);
  await vuelta();
  para('otro');
  expect(stopCompletion).not.toHaveBeenCalled();
  para('p1');
  await vuelta();
  expect(stopCompletion).toHaveBeenCalledTimes(1);

  nativa.aceptar.mockResolvedValueOnce(false);
  pide(pedido);
  await vuelta();
  expect(completion).toHaveBeenCalledTimes(1);

  completion.mockResolvedValueOnce({content: 'a me', stopped_limit: true});
  pide(pedido);
  await vuelta();
  expect(nativa.rechazar).toHaveBeenLastCalledWith('p1', 'FALLO');

  const avisos = jest.spyOn(console, 'warn').mockImplementation(() => {});
  completion.mockRejectedValueOnce(new Error('pon música'));
  pide(pedido);
  await vuelta();
  // El registro no lleva el texto de la nota.
  expect(JSON.stringify(avisos.mock.calls)).not.toContain('pon música');
  avisos.mockRestore();

  expect(nativa.contestar).not.toHaveBeenCalled();
  expect(modelStore.isGenerationBusy).toBe(false);
});

describe('dictado para otra app', () => {
  const trozos = [[0, 900, 'Hola.']];
  let presta: jest.SpyInstance;
  let cabe: jest.SpyInstance;
  beforeEach(() => {
    presta = jest
      .spyOn(whisperAsrEngine, 'transcribeLent')
      .mockResolvedValue(trozos as [number, number, string][]);
    cabe = jest
      .spyOn(asrStore, 'captureMemoryFit')
      .mockResolvedValue({status: 'fits', neededBytes: 0});
  });
  afterEach(() => {
    presta.mockRestore();
    cabe.mockRestore();
  });

  it('transcribe, y con el audio vacío solo dice si podría', async () => {
    dicta({id: 'd1', audio: ''});
    await vuelta();
    expect(nativa.contestar).toHaveBeenLastCalledWith('d1', '', '[]');
    expect(presta).not.toHaveBeenCalled();
    dicta({id: 'd2', audio: 'AAAA'});
    await vuelta();
    expect(presta).toHaveBeenCalledWith('AAAA', asrStore.selectedTier);
    expect(nativa.contestar).toHaveBeenLastCalledWith(
      'd2',
      '',
      JSON.stringify(trozos),
    );
    expect(chatSessionStore.addMessageToCurrentSession).not.toHaveBeenCalled();
  });

  it('sin modelo de voz, en uso o sin memoria, dice que no', async () => {
    const espera = async (motivo: string) => {
      dicta({id: 'd', audio: ''});
      await vuelta();
      expect(nativa.rechazar).toHaveBeenLastCalledWith('d', motivo);
      nativa.rechazar.mockClear();
    };
    ponVozLista(false);
    await espera('SIN_MODELO');
    ponVozLista(true);
    ponVoz('recording');
    await espera('OCUPADO');
    ponVoz('idle');
    const suyo = modelStore.tryAcquireGeneration()!;
    await espera('OCUPADO');
    suyo.end();
    cabe.mockResolvedValue({status: 'tight', neededBytes: 1});
    await espera('OCUPADO');
    cabe.mockResolvedValue({status: 'fits', neededBytes: 1});
    presta.mockResolvedValueOnce(null);
    dicta({id: 'd', audio: 'AAAA'});
    await vuelta();
    expect(nativa.rechazar).toHaveBeenLastCalledWith('d', 'OCUPADO');
    expect(nativa.contestar).not.toHaveBeenCalled();
  });

  it('suelta la voz cuando Android avisa, no con un reloj de aquí', async () => {
    const libera = jest
      .spyOn(whisperAsrEngine, 'release')
      .mockResolvedValue(undefined as never);
    dicta({id: 'd', audio: 'AAAA'});
    expect(nativa.noAvisar).toHaveBeenCalledWith('voz');
    await vuelta();
    expect(nativa.avisarLuego).toHaveBeenCalledWith('voz', 15_000);
    suelta({que: 'modelo', motivo: 'TIEMPO'});
    ponVoz('recording');
    suelta({que: 'voz', motivo: 'TIEMPO'});
    expect(libera).not.toHaveBeenCalled();
    ponVoz('idle');
    suelta({que: 'voz', motivo: 'TIEMPO'});
    expect(libera).toHaveBeenCalledTimes(1);
    libera.mockRestore();
  });

  it('al cancelar se para solo lo suyo', async () => {
    let acaba: (r: null) => void = () => {};
    presta.mockReturnValueOnce(new Promise(r => (acaba = r)));
    const corta = jest
      .spyOn(whisperAsrEngine, 'cancelTranscription')
      .mockImplementation(async () => acaba(null));
    para('d9');
    expect(corta).not.toHaveBeenCalled();
    dicta({id: 'd9', audio: 'AAAA'});
    await vuelta();
    para('d9');
    await vuelta();
    expect(corta).toHaveBeenCalledTimes(1);
    para('d9');
    expect(corta).toHaveBeenCalledTimes(1);
    corta.mockRestore();
  });
});
