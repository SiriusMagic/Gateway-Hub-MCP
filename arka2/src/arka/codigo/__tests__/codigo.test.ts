import {runInAction} from 'mobx';

import {LocalCompletionEngine} from '../../../api/completionEngines';
import {MotorDelServidor, servidorStore} from '../../servidor';
import nativaReal from '../../../specs/NativeArkaCodigo';
import {modelStore} from '../../../store';
import {codigo, dondeEsta, type Mensaje} from '../codigo';
import {bajar, cargar, elPropuesto, PROPUESTOS} from '../modelos';
import {nombreDe} from '../nombres';

jest.mock('../../../specs/NativeArkaCodigo', () => ({
  __esModule: true,
  default: Object.fromEntries(
    [
      'lista',
      'crear',
      'borrar',
      'estado',
      'charla',
      'ponerCharla',
      'usar',
      'quitar',
      'punto',
      'cambiados',
    ].map(n => [n, jest.fn()]),
  ),
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;

let archivos: Record<string, string>;
let antes: Record<string, string>;
let guardada: string;
const estado = () =>
  JSON.stringify({
    id: 'p1',
    nombre: 'P',
    archivos: Object.keys(archivos).map(nombre => ({nombre, bytes: 1})),
    paginas: [],
    sinGuardar: true,
    sePuedeDeshacer: true,
    saltados: [],
  });

const tienda = modelStore as any;
let control: AbortController;
let respuestas: any[];
const prestar = () => {
  control = new AbortController();
  return {
    engine: {
      completion: async () =>
        respuestas.shift() ?? {text: 'LISTO', content: 'LISTO'},
      stopCompletion: async () => {},
    },
    signal: control.signal,
    abort: () => control.abort(),
    end: jest.fn(),
  };
};
const usa = (name: string, datos: object) => ({
  text: '',
  content: '',
  tool_calls: [
    {
      id: '1',
      type: 'function',
      function: {name, arguments: JSON.stringify(datos)},
    },
  ],
});

beforeEach(async () => {
  jest.clearAllMocks();
  archivos = {'a.txt': '1'};
  guardada = '';
  respuestas = [];
  nativa.lista.mockResolvedValue('[]');
  nativa.crear.mockImplementation(async () => estado());
  nativa.estado.mockImplementation(async () => estado());
  nativa.charla.mockImplementation(async () => guardada);
  nativa.ponerCharla.mockImplementation(async (_id, json) => {
    guardada = json;
    return true;
  });
  nativa.punto.mockImplementation(async () => {
    antes = {...archivos};
    return true;
  });
  nativa.usar.mockImplementation(async (_id, cual, datos) => {
    const {path, content} = JSON.parse(datos);
    if (cual === 'write_file') {
      archivos[path] = content;
    }
    return JSON.stringify({bien: true, texto: 'OK'});
  });
  nativa.quitar.mockImplementation(async (_id, nombre) => {
    delete archivos[nombre];
    return estado();
  });
  nativa.cambiados.mockImplementation(async () =>
    JSON.stringify(
      [...new Set([...Object.keys(antes), ...Object.keys(archivos)])]
        .filter(n => antes[n] !== archivos[n])
        .map(nombre => ({
          nombre,
          que: nombre in archivos ? 'nuevo' : 'borrado',
          mas: 1,
          menos: 0,
          texto: true,
          lineas: ['+secreto'],
        })),
    ),
  );
  runInAction(() => {
    tienda.engine = Object.create(LocalCompletionEngine.prototype);
  });
  tienda.tryLendGeneration = jest.fn(prestar);
  await codigo.crear('P');
});

it('pide, trabaja y deja en la conversación lo que pasó', async () => {
  respuestas = [usa('write_file', {path: 'index.html', content: 'x'})];
  expect(await codigo.pedir('  haz una página ')).toBeUndefined();
  const esperado: Mensaje[] = [
    {de: 'persona', texto: 'haz una página'},
    {
      de: 'arka',
      final: 'bien',
      cambios: [{nombre: 'index.html', que: 'nuevo', mas: 1, menos: 0}],
      fallidos: [],
      dice: '',
    },
  ];
  expect(codigo.charla).toEqual(esperado);
  expect(JSON.parse(guardada)).toEqual(esperado);
  expect(nativa.punto).toHaveBeenCalledWith('p1', 'haz una página');
  expect(codigo.trabajandoEn).toBeUndefined();
  expect(tienda.tryLendGeneration.mock.results[0].value.end).toHaveBeenCalled();
});

it('sin modelo del teléfono, u ocupado, no empieza ni toca nada', async () => {
  runInAction(() => {
    tienda.engine = {completion: jest.fn()};
  });
  expect(await codigo.pedir('x')).toBe('SIN_MODELO');
  runInAction(() => {
    tienda.engine = Object.create(LocalCompletionEngine.prototype);
  });
  tienda.tryLendGeneration = jest.fn(() => null);
  expect(await codigo.pedir('x')).toBe('OCUPADO');
  expect(nativa.punto).not.toHaveBeenCalled();
  expect(codigo.charla).toEqual([]);
});

it('con el teléfono servidor, solo si recuerda bastante', async () => {
  const contexto = (n: number) =>
    runInAction(() => {
      servidorStore.estado = {...servidorStore.estado, contexto: n};
    });
  runInAction(() => {
    tienda.engine = Object.create(MotorDelServidor.prototype);
  });
  contexto(4096);
  expect(await codigo.pedir('x')).toBe('SIN_MODELO');
  contexto(8192);
  respuestas = [usa('write_file', {path: 'index.html', content: 'x'})];
  expect(await codigo.pedir('x')).toBeUndefined();
  expect(codigo.charla).toHaveLength(2);
  contexto(0);
});

const hastaLaPregunta = async () => {
  for (let i = 0; i < 50 && !codigo.pregunta; i++) {
    await new Promise(r => setTimeout(r, 1));
  }
};

it('borrar espera a la persona', async () => {
  respuestas = [usa('delete_file', {path: './a.txt'})];
  let va = codigo.pedir('borra a.txt');
  await hastaLaPregunta();
  expect(codigo.pregunta).toBe('a.txt');
  expect(nativa.quitar).not.toHaveBeenCalled();
  expect(await codigo.pedir('otra cosa')).toBe('YA');
  codigo.contestar(false);
  await va;
  expect(nativa.quitar).not.toHaveBeenCalled();
  expect(codigo.pregunta).toBeUndefined();

  respuestas = [usa('delete_file', {path: 'a.txt'})];
  va = codigo.pedir('borra a.txt');
  await hastaLaPregunta();
  codigo.contestar(true);
  await va;
  expect(nativa.quitar).toHaveBeenCalledWith('p1', 'a.txt');
  expect(codigo.charla.at(-1)).toMatchObject({
    cambios: [{nombre: 'a.txt', que: 'borrado'}],
  });
});

it('Detener con la pregunta puesta es un no', async () => {
  respuestas = [usa('delete_file', {path: 'a.txt'})];
  const va = codigo.pedir('borra a.txt');
  await hastaLaPregunta();
  codigo.detener();
  await va;
  expect(nativa.quitar).not.toHaveBeenCalled();
  expect(codigo.charla.at(-1)).toMatchObject({final: 'parado', cambios: []});
});

it('si se sale del proyecto a medias, lo hecho queda en su conversación', async () => {
  respuestas = [usa('delete_file', {path: 'a.txt'})];
  const va = codigo.pedir('borra a.txt');
  await hastaLaPregunta();
  codigo.salir();
  codigo.contestar(true);
  await va;
  expect(codigo.charla).toEqual([]);
  expect(JSON.parse(guardada)).toHaveLength(2);
});

it('una conversación que no se lee empieza vacía', async () => {
  guardada = '[{"de":"per';
  await codigo.abrir('p1');
  expect(codigo.charla).toEqual([]);
});

it('la línea de la página lleva a su archivo', () => {
  const mapa: Array<[number, string, number]> = [
    [1, 'index.html', 1],
    [10, 'app.js', 1],
    [15, 'index.html', 11],
  ];
  expect(dondeEsta(mapa, 12)).toEqual({archivo: 'app.js', linea: 3});
  expect(dondeEsta(mapa, 15)).toEqual({archivo: 'index.html', linea: 11});
  expect(dondeEsta(mapa, 0)).toBeUndefined();
});

it.each([
  ['hazme una página web que calcule pintura', 'Calcule pintura'],
  ['Haz una página en index.html con un reloj.', 'Un reloj'],
  ['una calculadora', 'Una calculadora'],
  ['hazme una página web', 'Hazme una página web'],
  ['', ''],
])('nombre de «%s»', (pide, nombre) => {
  expect(nombreDe(pide)).toBe(nombre);
});
it('un nombre largo se corta por palabras', () => {
  const n = nombreDe('un texto muy largo '.repeat(9));
  expect(n.length).toBeLessThanOrEqual(40);
  expect(n).not.toMatch(/\s$/);
});

describe('modelos', () => {
  beforeEach(() => {
    runInAction(() => {
      tienda.models = [];
    });
  });

  it('baja la revisión probada', async () => {
    tienda.addHFModel = jest.fn(async () => ({id: 'm'}));
    tienda.checkSpaceAndDownload = jest.fn(async () => {});
    await bajar('normal');
    const [, fichero] = tienda.addHFModel.mock.calls[0];
    expect(fichero.url).toBe(
      `https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/${PROPUESTOS.normal.revision}/Qwen3.5-2B-Q4_K_M.gguf`,
    );
    expect(tienda.checkSpaceAndDownload).toHaveBeenCalledWith('m');
  });

  it('si ya está el mismo de otro repositorio, vale ese', () => {
    runInAction(() => {
      tienda.models = [
        {id: 'unsloth/Qwen3.5-2B-GGUF/Qwen3.5-2B-Q4_K_M.gguf'},
        {id: 'otro/Qwen3.5-2B-Q4_K_M.gguf', isDownloaded: true},
      ].map(m => ({...m, filename: 'Qwen3.5-2B-Q4_K_M.gguf'}));
    });
    expect(elPropuesto('normal')?.id).toBe('otro/Qwen3.5-2B-Q4_K_M.gguf');
    expect(elPropuesto('grande')).toBeUndefined();
  });

  it('carga con memoria bastante y, si no se puede, la deja como estaba', async () => {
    const m = {id: 'm', params: 1, size: 1} as any;
    tienda.setNContext = jest.fn((n: number) =>
      runInAction(() => {
        tienda.contextInitParams = {...tienda.contextInitParams, n_ctx: n};
      }),
    );
    tienda.setNContext(2048);
    tienda.initContext = jest.fn(async () => {});
    expect(await cargar(m)).toBe(true);
    expect(tienda.contextInitParams.n_ctx).toBe(8192);
    tienda.setNContext(2048);
    tienda.initContext = jest.fn().mockRejectedValue(new Error('no cabe'));
    expect(await cargar(m)).toBe(false);
    expect(tienda.contextInitParams.n_ctx).toBe(2048);
    tienda.setNContext(16384);
    tienda.initContext = jest.fn(async () => {});
    await cargar(m);
    expect(tienda.contextInitParams.n_ctx).toBe(16384);
  });
});
