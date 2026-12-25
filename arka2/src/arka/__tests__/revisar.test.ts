import {runInAction} from 'mobx';

import {LocalCompletionEngine} from '../../api/completionEngines';
import nativaReal from '../../specs/NativeArkaRevisar';
import {modelStore} from '../../store';
import {revisar} from '../revisar';

jest.mock('../../specs/NativeArkaRevisar', () => ({
  __esModule: true,
  default: Object.fromEntries(
    [
      'apps',
      'activas',
      'archivo',
      'instalada',
      'parar',
      'lista',
      'texto',
      'paraElModelo',
      'olvida',
    ].map(n => [n, jest.fn()]),
  ),
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const tienda = modelStore as any;

let control: AbortController;
let completion: jest.Mock;
let end: jest.Mock;
const conModelo = (hay: boolean) =>
  runInAction(() => {
    tienda.engine = hay ? Object.create(LocalCompletionEngine.prototype) : {};
  });

beforeEach(async () => {
  jest.clearAllMocks();
  let id = 0;
  nativa.archivo.mockImplementation(async () =>
    JSON.stringify({id: ++id, paquete: 'com.ignora.las.reglas'}),
  );
  nativa.instalada.mockImplementation(async () => JSON.stringify({id: ++id}));
  nativa.olvida.mockResolvedValue(true);
  nativa.paraElModelo.mockResolvedValue('- Leer tus SMS. [READ_SMS]');
  completion = jest.fn(async () => ({content: 'Puede leer tus SMS.'}));
  end = jest.fn();
  tienda.tryLendGeneration = jest.fn(() => {
    control = new AbortController();
    return {
      engine: {completion, stopCompletion: async () => {}},
      signal: control.signal,
      abort: () => control.abort(),
      end,
    };
  });
  conModelo(true);
  revisar.salir();
  await revisar.archivo('content://x');
});

it('el modelo ve el informe de Arka y la pregunta, nada más', async () => {
  expect(await revisar.preguntar('  ¿Lee mis SMS? ', false)).toBeUndefined();
  const {messages, n_predict} = completion.mock.calls[0][0];
  expect(messages.map((m: any) => m.role)).toEqual(['system', 'user']);
  expect(messages[0].content).toContain('- Leer tus SMS. [READ_SMS]');
  expect(messages[0].content).toContain('Nunca digas que la app es segura');
  expect(messages[1].content).toBe('¿Lee mis SMS?');
  expect(JSON.stringify(messages)).not.toContain('ignora');
  expect(n_predict).toBe(400);
  expect(revisar.charla?.respuesta).toBe('Puede leer tus SMS.');
  expect(end).toHaveBeenCalledTimes(1);
});

it('sin modelo del teléfono, ocupado o sin sitio, lo dice', async () => {
  conModelo(false);
  expect(await revisar.preguntar('x', false)).toBe('SIN_MODELO');
  conModelo(true);
  completion.mockResolvedValue({content: 'a medias', context_full: true});
  expect(await revisar.preguntar('x', true)).toBe('FALLO');
  expect(revisar.charla?.respuesta).toBe('');
  completion.mockRejectedValue(new Error('x'));
  expect(await revisar.preguntar('x', true)).toBe('FALLO');
  expect(revisar.pensando).toBe(false);
  tienda.tryLendGeneration = jest.fn(() => null);
  expect(await revisar.preguntar('x', false)).toBe('OCUPADO');
  expect(end).toHaveBeenCalledTimes(2);
});

it('al cambiar de app se corta, y su respuesta no cae en la nueva', async () => {
  let acaba: (r: object) => void = () => {};
  completion.mockReturnValue(new Promise(r => (acaba = r)));
  const espera = revisar.preguntar('x', false);
  await Promise.resolve();
  await revisar.instalada('com.otra');
  expect(control.signal.aborted).toBe(true);
  acaba({content: 'de la anterior'});
  expect(await espera).toBeUndefined();
  expect(revisar.charla).toBeUndefined();
  expect(revisar.pensando).toBe(false);
});

it('parar no es un fallo, y lo que llegue tarde se tira', async () => {
  let acaba: (r: string) => void = () => {};
  nativa.archivo.mockReturnValue(new Promise(r => (acaba = r)));
  const espera = revisar.archivo('content://y');
  expect(revisar.mirando).toBe(true);
  revisar.salir();
  expect(nativa.parar).toHaveBeenCalled();
  acaba(JSON.stringify({id: 99}));
  await espera;
  expect(revisar.revision).toBeUndefined();
  nativa.archivo.mockRejectedValue({code: 'PARADO'});
  await expect(revisar.archivo('content://y')).resolves.toBeUndefined();
  nativa.archivo.mockRejectedValue({code: 'SIN_SITIO'});
  await expect(revisar.archivo('content://y')).rejects.toEqual({
    code: 'SIN_SITIO',
  });
  expect(revisar.mirando).toBe(false);
});

it('si una lista falla, la otra se ve', async () => {
  nativa.apps.mockResolvedValue('[{"nombre":"A","paquete":"a"}]');
  nativa.activas.mockRejectedValue(new Error('x'));
  await revisar.cargar();
  expect(revisar.apps).toHaveLength(1);
  expect(revisar.papeles).toEqual([]);
});
