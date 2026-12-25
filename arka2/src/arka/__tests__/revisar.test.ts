import nativaReal from '../../specs/NativeArkaRevisar';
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
      'olvida',
    ].map(n => [n, jest.fn()]),
  ),
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;

beforeEach(async () => {
  jest.clearAllMocks();
  let id = 0;
  nativa.archivo.mockImplementation(async () =>
    JSON.stringify({id: ++id, paquete: 'com.una'}),
  );
  nativa.instalada.mockImplementation(async () => JSON.stringify({id: ++id}));
  nativa.olvida.mockResolvedValue(true);
  revisar.salir();
  await revisar.archivo('content://x');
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
