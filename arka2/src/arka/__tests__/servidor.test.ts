import {Alert} from 'react-native';

import {l10n} from '../../locales';
import nativaReal, {
  type TrozoDelServidor,
} from '../../specs/NativeArkaServidor';
import type {ApiCompletionParams} from '../../utils/completionTypes';
import {
  MotorDelServidor,
  peticion,
  resultado,
  servidorStore,
} from '../servidor';

jest.mock('../../specs/NativeArkaServidor', () => ({
  __esModule: true,
  default: {
    estado: jest.fn(),
    mirar: jest.fn(),
    generar: jest.fn(),
    cortar: jest.fn(),
    onTrozo: jest.fn(),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.es.arka.server;

const estado = {
  emparejado: true,
  nombre: 'El viejo',
  modelo: 'Qwen',
  contexto: 8192,
  directo: false,
};
const usar = jest.fn();
const motor = (hay = true) =>
  new MotorDelServidor(
    () => l10n.es,
    () => (hay ? {nombre: 'Aquí', usar} : undefined),
  );
const pedir = (messages: unknown[], extra = {}) =>
  ({messages, ...extra}) as unknown as ApiCompletionParams;
const hola = pedir([{role: 'user', content: 'hola'}]);

let oye: (t: TrozoDelServidor) => void;
const dejar = jest.fn();
let alerta: jest.SpyInstance;

beforeEach(async () => {
  jest.clearAllMocks();
  nativa.estado.mockResolvedValue(estado);
  nativa.onTrozo.mockImplementation(f => {
    oye = f;
    return {remove: dejar};
  });
  alerta = jest.spyOn(Alert, 'alert').mockImplementation(() => {});
  await servidorStore.cargar();
});

it('manda mensajes, herramientas y muestreo; ni imágenes ni lo demás', () => {
  const p = JSON.parse(
    peticion(
      pedir(
        [
          {
            role: 'user',
            content: [
              {type: 'text', text: '¿qué ves?'},
              {type: 'image_url', image_url: {url: 'file:///foto.jpg'}},
            ],
          },
          {role: 'assistant', content: '', tool_calls: [{id: 'a'}]},
          {role: 'tool', content: '4', tool_call_id: 'a', name: 'calcular'},
        ],
        {
          temperature: 0.2,
          tools: [{type: 'function', function: {name: 'calcular'}}],
          tool_choice: 'auto',
          enable_thinking: true,
          grammar: 'root ::= "x"',
          chat_template: '{{x}}',
          media_paths: ['/datos/secreto'],
          stop: ['fin'],
          seed: null,
        },
      ),
      8192,
    ),
  );
  expect(p).toEqual({
    temperature: 0.2,
    tools: [{type: 'function', function: {name: 'calcular'}}],
    tool_choice: 'auto',
    enable_thinking: true,
    reasoning_budget_tokens: 4096,
    stop: ['fin'],
    messages: [
      {role: 'user', content: '¿qué ves?'},
      {role: 'assistant', content: '', tool_calls: [{id: 'a'}]},
      {role: 'tool', content: '4', tool_call_id: 'a', name: 'calcular'},
    ],
  });
});

it('suma los trozos y da la respuesta como el motor de aquí', async () => {
  nativa.generar.mockImplementation(async id => {
    const di = (dice: object, texto = true, de = id) =>
      oye({id: de, texto, dice: JSON.stringify(dice)});
    di({van: 5, total: 10}, false);
    di({r: 'pienso'});
    di({c: 'Ho'});
    di({c: 'la'});
    di({c: 'NO'}, true, 'otro');
    oye({id, texto: true, dice: 'basura'});
    di({h: [{i: 0, n: 'write_file', a: '{"pa'}]});
    di({
      h: [
        {i: 0, a: 'th":"a"}'},
        {i: 99999999, a: 'x'},
      ],
    });
    return JSON.stringify({
      content: 'Hola',
      reasoning_content: 'pienso',
      tool_calls: [
        {id: 'x', function: {name: 'write_file', arguments: '{"path":"a"}'}},
        {function: {name: 7}},
      ],
      motivo: 'fin',
      leidos: 10,
      guardados: 90,
      leer_ms: 100,
      escritos: 20,
      escribir_ms: 2000,
    });
  });
  const trozos = jest.fn();
  const r = await motor().completion(hola, trozos);
  expect(trozos).toHaveBeenCalledTimes(5);
  const ultimo = trozos.mock.calls[4][0];
  expect(ultimo).toMatchObject({content: 'Hola', reasoning_content: 'pienso'});
  expect(ultimo.tool_calls).toHaveLength(1);
  expect(ultimo.tool_calls[0].function).toEqual({
    name: 'write_file',
    arguments: '{"path":"a"}',
  });
  expect(r).toMatchObject({
    content: 'Hola',
    tokens_evaluated: 100,
    tokens_predicted: 20,
    stopped_limit: 0,
    context_full: false,
    timings: {prompt_n: 10, cache_n: 90, predicted_per_second: 10},
  });
  expect(r.tool_calls).toHaveLength(1);
  expect(dejar).toHaveBeenCalledTimes(1);
});

it('dice si se acabó el sitio', () => {
  expect(resultado('{"motivo":"limite"}').stopped_limit).toBe(1);
  expect(resultado('{"motivo":"contexto"}').context_full).toBe(true);
});

it('si se cae lo dice y ofrece el de aquí, pero no cambia solo', async () => {
  const falla = async (mensaje: string, m = motor()) => {
    nativa.generar.mockRejectedValueOnce(new Error(mensaje));
    return m.completion(hola).then(
      () => '',
      e => e.message,
    );
  };
  expect(await falla('SE_CORTO')).toBe(textos.failures.SE_CORTO);
  const [titulo, texto, botones] = alerta.mock.calls[0];
  expect(titulo).toContain('El viejo');
  expect(texto).toContain(textos.fellOffer);
  expect(usar).not.toHaveBeenCalled();
  botones[1].onPress();
  expect(usar).toHaveBeenCalledTimes(1);
  // Sin ninguno aquí no se ofrece nada.
  await falla('NO_ESTA', motor(false));
  expect(alerta.mock.calls[1][2]).toHaveLength(1);
  // Nunca lo que venga de fuera.
  expect(await falla('192.168.1.41 dijo <b>hola</b>')).toBe(
    textos.failures.RESPUESTA,
  );
  // Lo que el chat y Código ya saben explicar.
  alerta.mockClear();
  expect(await falla('CONTEXTO')).toBe('Context is full');
  expect(alerta).not.toHaveBeenCalled();
});

it('ningún otro fallo se confunde con la falta de sitio o con internet', () => {
  for (const idioma of [l10n.es, l10n.en]) {
    for (const texto of Object.values(idioma.arka.server.failures)) {
      expect(texto).not.toMatch(/context|n_ctx|network/i);
    }
  }
});

it('detener corta, se queda con lo escrito y no avisa', async () => {
  let acaba = (_: Error) => {};
  nativa.generar.mockReturnValue(
    new Promise((_, no) => {
      acaba = no;
    }),
  );
  const m = motor();
  const trozos = jest.fn();
  const r = m.completion(hola, trozos);
  const id = nativa.generar.mock.calls[0][0];
  oye({id, texto: true, dice: '{"c":"a medias"}'});
  await m.stopCompletion();
  oye({id, texto: true, dice: '{"c":" y tarde"}'});
  expect(nativa.cortar).toHaveBeenCalledTimes(1);
  acaba(new Error('SE_CORTO'));
  expect(await r).toMatchObject({content: 'a medias', interrupted: true});
  expect(trozos).toHaveBeenCalledTimes(1);
  expect(alerta).not.toHaveBeenCalled();
});
