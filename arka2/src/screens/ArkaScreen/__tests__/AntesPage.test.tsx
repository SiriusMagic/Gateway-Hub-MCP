import React from 'react';
import {Alert} from 'react-native';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import {migracionStore} from '../../../arka/migracion';
import {l10n} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaMigracion';
import {AntesPage} from '../AntesPage';

jest.mock('../../../specs/NativeArkaMigracion', () => ({
  __esModule: true,
  default: {estado: jest.fn(), borrar: jest.fn(), reintentar: jest.fn()},
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.before;
const con = (mas = {}) =>
  JSON.stringify({
    chats: 0,
    danados: 0,
    traidos: [],
    pendientes: [],
    sobran: [],
    enlazados: [],
    aviso: false,
    ...mas,
  });
const sobran = [
  {id: 'v/c.gguf', nombre: 'c.gguf', bytes: 2e9, porque: 'NO_SIRVE'},
  {id: 'd.gguf', nombre: 'd.gguf', bytes: 1e9, porque: 'DANADO'},
];

beforeEach(() => {
  jest.clearAllMocks();
  migracionStore.estado = undefined;
});

it('dice qué ocupa cada uno y borra solo tras confirmarlo', async () => {
  nativa.estado.mockResolvedValue(con({chats: 3, sobran}));
  nativa.borrar.mockResolvedValue(con({chats: 3, sobran: [sobran[1]]}));
  const alerta = jest.spyOn(Alert, 'alert').mockImplementation(() => {});
  const p = render(<AntesPage />);
  await p.findByText('Chats copied: 3.');
  p.getByText(/c\.gguf · 2/);
  p.getByText(textos.why.DANADO);
  p.getByText(/^3.* in total/);
  expect(p.queryByTestId('antes-reintentar-v/c.gguf')).toBeNull();

  fireEvent.press(p.getByTestId('antes-borrar-v/c.gguf'));
  expect(nativa.borrar).not.toHaveBeenCalled();
  const botones = alerta.mock.calls[0][2]!;
  expect(botones[0].style).toBe('cancel');
  await act(async () => botones[1].onPress?.());
  expect(nativa.borrar).toHaveBeenCalledWith('v/c.gguf');
  expect(p.queryByText(/c\.gguf · 2/)).toBeNull();

  await act(async () =>
    fireEvent.press(p.getByTestId('antes-reintentar-d.gguf')),
  );
  expect(nativa.reintentar).toHaveBeenCalledWith('d.gguf');
});

it('sin nada de antes, lo dice; si no se puede leer, también', async () => {
  nativa.estado.mockResolvedValue(con());
  const p = render(<AntesPage />);
  await p.findByText(textos.nothing);
  p.unmount();
  migracionStore.estado = undefined;
  nativa.estado.mockRejectedValue(new Error('x'));
  await render(<AntesPage />).findByText(textos.failed);
});
