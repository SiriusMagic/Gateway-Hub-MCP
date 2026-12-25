import nativaReal from '../../specs/NativeArkaPaginas';
import {memoriaParaElModelo, noEsOrden, olvidarFrase} from '../paginas';

jest.mock('../../specs/NativeArkaPaginas', () => ({
  __esModule: true,
  default: {
    memoriaParaElModelo: jest.fn(),
    noEsOrden: jest.fn(),
    olvidarFrase: jest.fn(),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;

it('si la memoria falla, el chat sigue sin ella', async () => {
  nativa.memoriaParaElModelo.mockResolvedValueOnce('Datos');
  expect(await memoriaParaElModelo()).toBe('Datos');
  nativa.memoriaParaElModelo.mockRejectedValueOnce(new Error('no'));
  expect(await memoriaParaElModelo()).toBe('');
});

it('lee lo que contesta Android y no se calla un fallo', async () => {
  nativa.noEsOrden.mockResolvedValueOnce('{"problema":"STORAGE"}');
  expect((await noEsOrden('pon música')).problema).toBe('STORAGE');
  nativa.olvidarFrase.mockRejectedValueOnce(new Error('no'));
  await expect(olvidarFrase('a', 'b')).rejects.toThrow();
  expect(nativa.olvidarFrase).toHaveBeenCalledWith('b', 'a');
});
