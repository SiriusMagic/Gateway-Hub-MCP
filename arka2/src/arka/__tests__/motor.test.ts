import {runInAction} from 'mobx';

import {LocalCompletionEngine} from '../../api/completionEngines';
import nativaReal from '../../specs/NativeArkaMotor';
import {
  asrStore,
  chatSessionStore,
  modelStore,
  voiceModeStore,
} from '../../store';
import {MotorDelWorkflow} from '../salida';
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
    onPara: jest.fn(),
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

let pide: (p: typeof pedido) => void;
let para: (id: string) => void;
let deja: () => void;

beforeEach(() => {
  jest.clearAllMocks();
  completion.mockReset().mockResolvedValue({text: 'x', content: 'Mejor.'});
  stopCompletion.mockReset().mockResolvedValue(undefined);
  nativa.aceptar.mockResolvedValue(true);
  nativa.onTexto.mockImplementation(f => {
    pide = f;
    return {remove: jest.fn()};
  });
  nativa.onPara.mockImplementation(f => {
    para = f;
    return {remove: jest.fn()};
  });
  ponMotor(new LocalCompletionEngine({completion, stopCompletion} as any));
  ponVoz('idle');
  deja = prestarMotor();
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

it('sin modelo, o con Tu Workflow, dice que no en el acto', () => {
  for (const motor of [undefined, new MotorDelWorkflow(() => l10n.es)]) {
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
