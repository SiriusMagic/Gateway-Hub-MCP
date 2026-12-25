import nativaReal from '../../../../../specs/NativeArkaCohere';
import {abrirCohere} from '..';

jest.mock('../../../../../specs/NativeArkaCohere', () => ({
  __esModule: true,
  default: {
    cargar: jest.fn().mockResolvedValue(undefined),
    transcribir: jest.fn(),
    parar: jest.fn(),
    soltar: jest.fn().mockResolvedValue(undefined),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;

beforeEach(() => jest.clearAllMocks());

it('se porta como un contexto de Whisper', async () => {
  const c = await abrirCohere('/d', '/e');
  expect(nativa.cargar).toHaveBeenCalledWith('/d', '/e');
  nativa.transcribir!.mockResolvedValue(
    '[[0,8050,"Hola."],[8050,9000,"Adiós."]]',
  );
  await expect(
    c.transcribeData('audio', {language: 'es', prompt: 'antes'}).promise,
  ).resolves.toEqual({
    result: 'Hola. Adiós.',
    language: '',
    segments: [
      {text: 'Hola.', t0: 0, t1: 805},
      {text: 'Adiós.', t0: 805, t1: 900},
    ],
    isAborted: false,
  });
  expect(nativa.transcribir).toHaveBeenCalledWith('audio', 'es');
  await c.release();
  expect(nativa.soltar).toHaveBeenCalled();
});

it('sin idioma, y parado a medias', async () => {
  const c = await abrirCohere('/d', '/e');
  nativa.transcribir!.mockResolvedValue('');
  const {stop, promise} = c.transcribeData('audio', {language: 'auto'});
  await stop();
  expect(nativa.parar).toHaveBeenCalledTimes(1);
  expect(nativa.transcribir).toHaveBeenCalledWith('audio', '');
  await expect(promise).resolves.toMatchObject({isAborted: true, result: ''});
});
