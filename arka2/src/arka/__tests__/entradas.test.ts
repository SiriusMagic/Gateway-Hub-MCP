import nativaReal from '../../specs/NativeArkaEntradas';
import {entradas} from '../entradas';

jest.mock('../../specs/NativeArkaEntradas', () => ({
  __esModule: true,
  default: {tomar: jest.fn(), onEntrada: jest.fn()},
}));

const nativa = nativaReal as unknown as Record<
  'tomar' | 'onEntrada',
  jest.Mock
>;
const espera = () => new Promise(r => setImmediate(r));

describe('entradas de fuera', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    entradas.atender();
    nativa.tomar.mockResolvedValue({tipo: ''});
  });

  it('recoge lo que había al abrirse y lo que llega después', async () => {
    const quitar = jest.fn();
    nativa.onEntrada.mockReturnValue({remove: quitar});
    nativa.tomar.mockResolvedValueOnce({tipo: 'nuevo'});
    const dejar = entradas.escuchar();
    await espera();
    expect(entradas.atender()?.tipo).toBe('nuevo');
    expect(entradas.pendiente).toBeUndefined();

    nativa.tomar.mockResolvedValueOnce({tipo: 'hablar'});
    nativa.onEntrada.mock.calls[0][0]();
    await espera();
    expect(entradas.pendiente?.tipo).toBe('hablar');
    dejar();
    expect(quitar).toHaveBeenCalled();
  });

  it('sin nada pendiente, o si Android falla, no pasa nada', async () => {
    await entradas.recoger();
    expect(entradas.pendiente).toBeUndefined();
    nativa.tomar.mockRejectedValueOnce(new Error('x'));
    const aviso = jest.spyOn(console, 'warn').mockImplementation(() => {});
    await entradas.recoger();
    expect(entradas.pendiente).toBeUndefined();
    aviso.mockRestore();
  });
});
