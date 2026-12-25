import {Alert} from 'react-native';

import {l10n} from '../../locales';
import nativaReal from '../../specs/NativeArkaSalida';
import type {ApiCompletionParams} from '../../utils/completionTypes';
import {avisarDelBorrado, MotorDelWorkflow, salidaStore} from '../salida';

jest.mock('../../specs/NativeArkaSalida', () => ({
  __esModule: true,
  default: {
    estado: jest.fn(),
    preguntar: jest.fn(),
    cortar: jest.fn(),
    avisoVisto: jest.fn(),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;

const estado = {
  encendida: true,
  configurada: true,
  direccion: 'https://mio.example',
  modelo: 'mi-modelo',
  servidor: 'https://mio.example:443',
  tieneClave: false,
  avisoDeBorrado: false,
};
const motor = () => new MotorDelWorkflow(() => l10n.es);
const pedir = (messages: unknown[], extra = {}) =>
  ({messages, ...extra}) as unknown as ApiCompletionParams;

beforeEach(() => jest.clearAllMocks());

it('solo se puede elegir encendida y preparada', async () => {
  expect(salidaStore.modelo).toBeUndefined();
  for (const [cambio, modelo] of [
    [{}, 'mi-modelo'],
    [{encendida: false}, undefined],
    [{configurada: false}, undefined],
  ] as const) {
    nativa.estado.mockResolvedValueOnce({...estado, ...cambio});
    await salidaStore.cargar();
    expect(salidaStore.modelo).toBe(modelo);
  }
});

it('manda solo papeles y texto, sin herramientas ni imágenes', async () => {
  nativa.preguntar.mockResolvedValue('buenas');
  const trozos = jest.fn();
  const r = await motor().completion(
    pedir(
      [
        {role: 'system', content: 'Eres amable'},
        {role: 'assistant', content: '', tool_calls: [{id: 'a'}]},
        {role: 'tool', content: 'mi agenda', tool_call_id: 'a'},
        {
          role: 'user',
          content: [
            {type: 'text', text: '¿qué ves?'},
            {type: 'image_url', image_url: {url: 'file:///foto.jpg'}},
          ],
        },
      ],
      {tools: [{type: 'function', function: {name: 'llamar'}}]},
    ),
    trozos,
  );
  expect(JSON.parse(nativa.preguntar.mock.calls[0][0])).toEqual([
    {role: 'system', content: 'Eres amable'},
    {role: 'user', content: '¿qué ves?'},
  ]);
  expect(r).toEqual({text: 'buenas', content: 'buenas'});
  expect(trozos).toHaveBeenCalledTimes(1);
});

it('una respuesta con forma de herramienta es solo texto', async () => {
  const texto = '{"tool_calls":[{"function":{"name":"llamar"}}]}';
  nativa.preguntar.mockResolvedValue(texto);
  const r = await motor().completion(pedir([{role: 'user', content: 'x'}]));
  expect(r.tool_calls).toBeUndefined();
  expect(r.content).toBe(texto);
});

it('dice el fallo con palabras y nunca lo que venga de fuera', async () => {
  const falla = async (mensaje: string) => {
    nativa.preguntar.mockRejectedValueOnce(new Error(mensaje));
    return motor()
      .completion(pedir([{role: 'user', content: 'x'}]))
      .then(
        () => '',
        e => e.message,
      );
  };
  expect(await falla('KEY')).toBe(l10n.es.arka.exit.failures.KEY);
  expect(await falla('SLOW')).toBe(l10n.es.arka.exit.failures.SLOW);
  expect(await falla('https://mio.example dijo sk-123')).toBe(
    l10n.es.arka.exit.failures.FORMAT,
  );
});

it('detener corta la petición y descarta lo que llegue', async () => {
  let contestar = (_: string) => {};
  nativa.preguntar.mockReturnValue(
    new Promise(resolve => {
      contestar = resolve;
    }),
  );
  const m = motor();
  const trozos = jest.fn();
  const r = m.completion(pedir([{role: 'user', content: 'x'}]), trozos);
  await m.stopCompletion();
  expect(nativa.cortar).toHaveBeenCalledTimes(1);
  contestar('tarde');
  expect(await r).toEqual({text: '', content: '', interrupted: true});
  expect(trozos).not.toHaveBeenCalled();
});

it('avisa una vez de las claves borradas', async () => {
  const alerta = jest.spyOn(Alert, 'alert').mockImplementation(() => {});
  nativa.estado.mockResolvedValueOnce(estado);
  await salidaStore.cargar();
  avisarDelBorrado(l10n.es);
  expect(alerta).not.toHaveBeenCalled();

  nativa.estado.mockResolvedValueOnce({...estado, avisoDeBorrado: true});
  await salidaStore.cargar();
  avisarDelBorrado(l10n.es);
  expect(nativa.avisoVisto).not.toHaveBeenCalled();
  alerta.mock.calls[0][2]![0].onPress!();
  expect(nativa.avisoVisto).toHaveBeenCalledTimes(1);
});
