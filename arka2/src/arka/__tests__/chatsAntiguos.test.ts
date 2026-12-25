/**
 * Con WatermelonDB de verdad (en memoria, con LokiJS) y no con su imitación: lo
 * que importa aquí es que cada chat entre entero, una sola vez y sin perderse.
 */
import {database} from '../../database';
import nativaReal from '../../specs/NativeArkaMigracion';
import {convertToChatMessages, derivedText} from '../../utils/chat';
import {copiarChatsAntiguos, type ChatAntiguo} from '../chatsAntiguos';

jest.mock('../../specs/NativeArkaMigracion', () => ({
  __esModule: true,
  default: {chats: jest.fn(), chatsHechos: jest.fn()},
}));
jest.mock('../../repositories/ChatSessionRepository', () =>
  jest.requireActual('../../repositories/ChatSessionRepository'),
);
jest.mock('../../database', () => jest.requireActual('../../database'));
// El «./» evita la imitación de jest.config.js.
jest.mock('@nozbe/watermelondb', () => {
  const real = '../../../node_modules/@nozbe/./watermelondb';
  const {default: Loki} = jest.requireActual(`${real}/adapters/lokijs`);
  return {
    __esModule: true,
    ...jest.requireActual(`${real}/decorators`),
    ...jest.requireActual(`${real}/Schema`),
    ...jest.requireActual(`${real}/Schema/migrations`),
    ...jest.requireActual(real),
    default: class extends Loki {
      constructor({schema, migrations}: any) {
        super({
          schema,
          migrations,
          useWebWorker: false,
          useIncrementalIndexedDB: false,
        });
      }
    },
  };
});

const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const CUANDO = Date.UTC(2026, 5, 1);
const chat = (n: number, mas: Partial<ChatAntiguo> = {}): ChatAntiguo => ({
  id: `arka1-${n}-${100 + n}`,
  titulo: `Chat ${n}`,
  cuando: CUANDO + n,
  aviso: '',
  mensajes: [
    {de: 'persona', texto: 'pon música', deArka: true, voz: true},
    {de: 'arka', texto: 'Suena música.', app: 'Música'},
    {de: 'persona', texto: '¿Qué tal?', deArka: false},
    {de: 'modelo', texto: 'Bien.', razona: 'Mmm', modelo: 'Qwen3'},
  ],
  ...mas,
});
const paginas = (...listas: Array<{chats: ChatAntiguo[]; danados?: number}>) =>
  nativa.chats.mockImplementation(async (desde: number) =>
    JSON.stringify({
      hecho: false,
      danados: 0,
      ...listas[desde],
      sigue: desde + 1 < listas.length ? desde + 1 : -1,
    }),
  );
const filas = async (tabla: string): Promise<any[]> =>
  (await database.get(tabla).query().fetch()) as any[];
const mensajesDe = async (id: string) =>
  (await filas('messages'))
    .filter(m => m.sessionId === id)
    .sort((a, b) => a.position - b.position)
    .map(m => m.toMessageObject());

beforeEach(async () => {
  jest.clearAllMocks();
  jest.spyOn(console, 'warn').mockImplementation(() => {});
  nativa.chatsHechos.mockResolvedValue(true);
  await database.write(() => database.unsafeResetDatabase());
});
afterEach(() => jest.restoreAllMocks());

it('copia cada chat con su fecha, y repetirlo nunca es una orden', async () => {
  paginas({chats: [chat(0), chat(1, {aviso: '⚠ ajeno'})]});
  await copiarChatsAntiguos();

  const sesiones = await filas('chat_sessions');
  expect(sesiones.map(s => [s.id, s.title, s.date])).toEqual([
    ['arka1-0-100', 'Chat 0', new Date(CUANDO).toISOString()],
    ['arka1-1-101', 'Chat 1', new Date(CUANDO + 1).toISOString()],
  ]);
  expect(await filas('completion_settings')).toHaveLength(2);

  const m = await mensajesDe('arka1-0-100');
  expect(m.map(derivedText)).toEqual([
    'pon música',
    'Suena música.',
    '¿Qué tal?',
    'Bien.',
  ]);
  expect(m.every(x => x.metadata.soloModelo)).toBe(true);
  expect(m[1].metadata.arka.app).toBe('Música');
  expect(m[3].steps[0].reasoningContent).toBe('Mmm');
  expect(m[3].createdAt).toBe(CUANDO);
  // El modelo no ve lo que resolvió Arka. (Los mensajes van del nuevo al viejo.)
  expect(JSON.stringify(convertToChatMessages([...m].reverse()))).not.toMatch(
    /música/,
  );

  expect((await mensajesDe('arka1-1-101')).map(derivedText)[0]).toBe(
    '⚠ ajeno',
  );
  expect(nativa.chatsHechos).toHaveBeenCalledWith(2, 0);
});

it('cortado a medias, sigue sin repetir ninguno', async () => {
  paginas({chats: [chat(0)]}, {chats: [chat(1), chat(2)], danados: 1});
  const batch = database.batch.bind(database);
  let veces = 0;
  jest.spyOn(database, 'batch').mockImplementation((async (x: any) => {
    if (++veces === 2) {
      throw new Error('database or disk is full');
    }
    return batch(x);
  }) as any);
  await copiarChatsAntiguos();
  expect(await filas('chat_sessions')).toHaveLength(1);
  expect(await filas('messages')).toHaveLength(4);
  expect(nativa.chatsHechos).not.toHaveBeenCalled();

  await copiarChatsAntiguos();
  await copiarChatsAntiguos();
  expect(await filas('chat_sessions')).toHaveLength(3);
  expect(await filas('messages')).toHaveLength(12);
  expect(nativa.chatsHechos).toHaveBeenLastCalledWith(3, 1);
});

it('si ya se hizo o no se puede leer, no toca nada', async () => {
  nativa.chats.mockResolvedValue('{"hecho":true}');
  await copiarChatsAntiguos();
  nativa.chats.mockRejectedValue(new Error('IOException'));
  await copiarChatsAntiguos();
  expect(await filas('chat_sessions')).toHaveLength(0);
  expect(nativa.chatsHechos).not.toHaveBeenCalled();
});
