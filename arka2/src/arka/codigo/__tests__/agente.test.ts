import type {CompletionEngine} from '../../../utils/completionTypes';
import {
  MAX_VUELTAS,
  topeDeLectura,
  trabajar,
  type Cambio,
  type Paso,
} from '../agente';

type Llamada = [cual: string, datos: Record<string, unknown> | string];
type Vuelta = {
  dice?: string;
  usa?: Llamada[];
  extra?: Record<string, unknown>;
  falla?: string;
};

/** Un modelo de mentira que contesta, por orden, lo que se le diga. */
const modelo = (vueltas: Vuelta[]) => {
  const visto: any[] = [];
  const engine: CompletionEngine = {
    completion: jest.fn(async params => {
      visto.push(JSON.parse(JSON.stringify(params)));
      const v = vueltas.shift() ?? {dice: 'LISTO'};
      if (v.falla) {
        throw new Error(v.falla);
      }
      return {
        text: v.dice ?? '',
        content: v.dice ?? '',
        tool_calls: v.usa?.map(([name, d], i) => ({
          id: `c${visto.length}-${i}`,
          type: 'function',
          function: {
            name,
            arguments: typeof d === 'string' ? d : JSON.stringify(d),
          },
        })),
        ...v.extra,
      } as any;
    }),
    stopCompletion: jest.fn(async () => {}),
  };
  return {engine, visto};
};

const proyecto = (inicio: Record<string, string>, siBorra = false) => {
  const f: Record<string, string> = {...inicio};
  const orden: string[] = [];
  let dentro = 0;
  return {
    f,
    orden,
    manos: {
      usar: async (cual: string, datos: string) => {
        expect(++dentro).toBe(1);
        await new Promise(r => setTimeout(r, 1));
        dentro--;
        const {path, content, old_text, new_text} = JSON.parse(datos);
        orden.push(`${cual} ${path}`);
        if (cual !== 'write_file' && !(path in f)) {
          return {bien: false, texto: `ERROR: no existe ${path}`};
        }
        if (cual === 'read_file') {
          return {bien: true, texto: f[path]};
        }
        if (cual === 'edit_file' && !f[path].includes(old_text)) {
          return {bien: false, texto: 'ERROR: old_text aparece 0 veces'};
        }
        f[path] =
          cual === 'write_file' ? content : f[path].replace(old_text, new_text);
        return {bien: true, texto: 'OK'};
      },
      borrar: jest.fn(async (n: string) => {
        if (siBorra) {
          delete f[n];
        }
        return siBorra ? ('borrado' as const) : ('no' as const);
      }),
      cambiados: async (): Promise<Cambio[]> =>
        [...new Set([...Object.keys(inicio), ...Object.keys(f)])]
          .filter(n => inicio[n] !== f[n])
          .map(nombre => ({
            nombre,
            que: !(nombre in inicio)
              ? 'nuevo'
              : nombre in f
                ? 'cambiado'
                : 'borrado',
            mas: 1,
            menos: 0,
            texto: true,
            lineas: ['+x'],
          })),
    },
  };
};

const hacer = (
  p: ReturnType<typeof proyecto>,
  engine: CompletionEngine,
  extra: Partial<Parameters<typeof trabajar>[0]> = {},
) =>
  trabajar({
    engine,
    signal: new AbortController().signal,
    manos: p.manos,
    pide: 'haz algo',
    archivos: Object.keys(p.f),
    antes: [],
    contexto: 8192,
    alPaso: () => {},
    ...extra,
  });

it('escribe, repasa una sola vez y cuenta lo que cambió de verdad', async () => {
  const p = proyecto({});
  const {engine, visto} = modelo([
    {usa: [['write_file', {path: 'index.html', content: '<p>a</p>'}]]},
    {dice: 'Hecho.'},
    {dice: 'index.html HECHA'},
  ]);
  const pasos: Paso[] = [];
  const r = await hacer(p, engine, {alPaso: x => pasos.push(x)});
  expect(r).toMatchObject({final: 'bien', fallidos: [], dice: ''});
  expect(r.cambios.map(c => c.nombre)).toEqual(['index.html']);
  expect(visto).toHaveLength(3);
  const ultimo = visto[2].messages.at(-1);
  expect(ultimo.role).toBe('user');
  expect(ultimo.content).toContain('«haz algo»');
  expect(ultimo.content).toContain('index.html (nuevo)');
  expect(pasos.map(x => x.que)).toEqual(['piensa', 'escribe', 'repasa']);
  // Ni pensar en voz alta, ni la red, ni otras herramientas.
  expect(visto[0].enable_thinking).toBe(false);
  expect(visto[0].tools.map((t: any) => t.function.name)).toEqual([
    'read_file',
    'write_file',
    'edit_file',
    'delete_file',
  ]);
});

it('si dice que lo hizo y no lo hizo, no hay nada hecho', async () => {
  const p = proyecto({'a.js': '1'});
  const {engine, visto} = modelo([
    {usa: [['edit_file', {path: 'a.js', old_text: 'no está', new_text: '2'}]]},
    {dice: 'Listo, ya cambié a.js.'},
  ]);
  const r = await hacer(p, engine);
  expect(r).toMatchObject({cambios: [], fallidos: ['a.js']});
  expect(visto[2].messages.at(-1).content).toContain('ninguno');
});

it('un archivo que falla y luego sale bien no queda como fallido', async () => {
  const p = proyecto({'a.js': '1'});
  const {engine} = modelo([
    {usa: [['edit_file', {path: 'a.js', old_text: 'x', new_text: '2'}]]},
    {usa: [['edit_file', {path: 'a.js', old_text: '1', new_text: '2'}]]},
  ]);
  expect(await hacer(p, engine)).toMatchObject({final: 'bien', fallidos: []});
  expect(p.f['a.js']).toBe('2');
});

it('varias herramientas a la vez van de una en una y en orden', async () => {
  const p = proyecto({'a.txt': '1'});
  const {engine} = modelo([
    {
      usa: [
        ['write_file', {path: 'b.txt', content: '1'}],
        ['read_file', {path: 'a.txt'}],
        ['edit_file', {path: 'b.txt', old_text: '1', new_text: '2'}],
      ],
    },
  ]);
  await hacer(p, engine);
  expect(p.orden).toEqual([
    'write_file b.txt',
    'read_file a.txt',
    'edit_file b.txt',
  ]);
  expect(p.f['b.txt']).toBe('2');
});

it('el mismo error tres veces lo para', async () => {
  const p = proyecto({});
  const {engine, visto} = modelo(
    Array.from({length: 9}, () => ({
      usa: [['read_file', {path: 'no.txt'}] as Llamada],
    })),
  );
  expect((await hacer(p, engine)).final).toBe('atascado');
  expect(visto).toHaveLength(3);
});

it('no da vueltas sin fin', async () => {
  const p = proyecto({});
  const {engine, visto} = modelo(
    Array.from({length: 30}, (_, i) => ({
      usa: [['write_file', {path: 'a', content: String(i)}] as Llamada],
    })),
  );
  expect((await hacer(p, engine)).final).toBe('vueltas');
  expect(visto.length).toBeLessThanOrEqual(MAX_VUELTAS + 1);
});

it('borrar pregunta; si la persona no quiere, se queda', async () => {
  const p = proyecto({'a.txt': '1'});
  const {engine, visto} = modelo([
    {usa: [['delete_file', {path: 'a.txt'}]]},
    {dice: 'Borrado.'},
  ]);
  const r = await hacer(p, engine);
  expect(p.manos.borrar).toHaveBeenCalledWith('a.txt');
  expect(r.cambios).toEqual([]);
  expect(visto[1].messages.at(-1).content).toContain('quiere conservarlo');

  const q = proyecto({'a.txt': '1'}, true);
  const m = modelo([{usa: [['delete_file', {path: 'a.txt'}]]}]);
  expect((await hacer(q, m.engine)).cambios).toMatchObject([
    {nombre: 'a.txt', que: 'borrado'},
  ]);
});

it('una pregunta se contesta y no se repasa', async () => {
  const p = proyecto({'a.txt': '1'});
  const {engine, visto} = modelo([
    {usa: [['read_file', {path: 'a.txt'}]]},
    {dice: 'Pone 1.'},
  ]);
  expect(await hacer(p, engine, {pide: '¿Qué pone?'})).toMatchObject({
    final: 'bien',
    cambios: [],
    dice: 'Pone 1.',
  });
  expect(visto).toHaveLength(2);
});

it('si el repaso dice que falta algo y no lo hace, se le pide una vez', async () => {
  const p = proyecto({'a.txt': '1'});
  const {engine, visto} = modelo([
    {dice: 'Hecho.'},
    {dice: '- El precio: FALTA'},
    {usa: [['edit_file', {path: 'a.txt', old_text: '1', new_text: '2'}]]},
    {dice: 'FALTA'},
  ]);
  expect((await hacer(p, engine)).cambios).toHaveLength(1);
  expect(visto).toHaveLength(4);
});

it('una herramienta inventada no hace nada', async () => {
  const p = proyecto({'a.txt': '1'});
  const {engine} = modelo([{usa: [['run_shell', {path: 'a.txt'}]]}]);
  const r = await hacer(p, engine);
  expect(p.orden).toEqual([]);
  expect(r.cambios).toEqual([]);
});

it('lo cortado, lo que no cabe y lo que falla se dicen', async () => {
  const limite = {stopped_limit: 1};
  const uno = modelo([{extra: limite}, {extra: limite}]);
  expect((await hacer(proyecto({}), uno.engine)).final).toBe('cortado');
  expect(uno.visto[1].messages.at(-1).content).toContain('se cortó');

  const dos = modelo([{extra: {context_full: true}}]);
  expect((await hacer(proyecto({}), dos.engine)).final).toBe('lleno');

  const tres = modelo([{falla: 'algo'}]);
  expect((await hacer(proyecto({}), tres.engine)).final).toBe('fallo');
});

it('un archivo cortado a la mitad no se guarda, y se pide más corto', async () => {
  const p = proyecto({'a.html': 'entero'});
  const {engine, visto} = modelo([
    {
      usa: [
        ['write_file', {path: 'b.css', content: 'b'}],
        ['write_file', {path: 'a.html', content: 'la mit'}],
      ],
      extra: {stopped_limit: 1},
    },
    {
      usa: [['write_file', {path: 'a.html', content: 'otra mit'}]],
      extra: {stopped_limit: 1},
    },
    {dice: 'LISTO'},
  ]);
  await hacer(p, engine);
  expect(p.f).toEqual({'a.html': 'entero', 'b.css': 'b'});
  expect(visto[2].messages.at(-1).content).toContain('se cortó');
});

it('Detener para el modelo, y lo ya escrito se cuenta', async () => {
  const control = new AbortController();
  const p = proyecto({});
  const {engine} = modelo([
    {usa: [['write_file', {path: 'a.txt', content: '1'}]]},
  ]);
  const seguir = engine.completion;
  let soltar = () => {};
  engine.stopCompletion = jest.fn(async () => soltar());
  let n = 0;
  engine.completion = async (...a) => {
    if (++n === 2) {
      setTimeout(() => control.abort(), 5);
      await new Promise<void>(si => {
        soltar = si;
      });
    }
    return seguir(...a);
  };
  const r = await hacer(p, engine, {signal: control.signal});
  expect(r.final).toBe('parado');
  expect(r.cambios).toHaveLength(1);
  expect(engine.stopCompletion).toHaveBeenCalled();
});

it('un archivo largo se lee a trozos según lo que cabe', async () => {
  const largo = 'x'.repeat(50_000);
  const {engine, visto} = modelo([{usa: [['read_file', {path: 'a.js'}]]}]);
  await hacer(proyecto({'a.js': largo}), engine);
  const leido = visto[1].messages.at(-1).content;
  expect(leido.length).toBeLessThan(topeDeLectura(8192) + 100);
  expect(leido).toContain('de 50000 caracteres');
});

it('recuerda los últimos turnos, con lo que pasó', async () => {
  const {engine, visto} = modelo([]);
  await hacer(proyecto({}), engine, {
    antes: [1, 2, 3, 4].map(i => ({pide: `p${i}`, hizo: `h${i}`})),
  });
  expect(visto[0].messages.map((m: any) => m.content).slice(1)).toEqual([
    'p2',
    'h2',
    'p3',
    'h3',
    'p4',
    'h4',
    'haz algo',
  ]);
});
