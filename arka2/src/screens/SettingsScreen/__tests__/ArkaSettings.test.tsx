import React from 'react';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import {l10n} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaAsistente';
import {uiStore} from '../../../store';
import {ROUTES} from '../../../utils/navigationConstants';
import {ArkaSettings} from '../ArkaSettings';

jest.mock('../../../specs/NativeArkaAsistente', () => ({
  __esModule: true,
  default: {estado: jest.fn(), ajustes: jest.fn()},
}));
const mockNavigate = jest.fn();
jest.mock('@react-navigation/native', () => ({
  ...jest.requireActual('@react-navigation/native'),
  useNavigation: () => ({navigate: mockNavigate}),
}));

const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const espera = () => act(async () => {});

beforeEach(() => {
  jest.clearAllMocks();
  nativa.estado.mockResolvedValue({elegida: false});
  nativa.ajustes.mockResolvedValue(true);
});

it('la fila dice si Arka es el asistente y abre la página de Android', async () => {
  const u = render(<ArkaSettings />);
  await espera();
  expect(u.getByText(l10n.en.arka.assistant.rowOff)).toBeTruthy();
  await act(async () => fireEvent.press(u.getByTestId('arka-asistente')));
  expect(nativa.ajustes).toHaveBeenCalledTimes(1);
  expect(mockNavigate).not.toHaveBeenCalled();
  // Este teléfono no tiene esa página: se explica en la nuestra.
  nativa.ajustes.mockResolvedValue(false);
  await act(async () => fireEvent.press(u.getByTestId('arka-asistente')));
  expect(mockNavigate).toHaveBeenLastCalledWith(ROUTES.ARKA, {
    pagina: 'asistente',
  });
  u.unmount();
  nativa.estado.mockResolvedValue({elegida: true});
  const otra = render(<ArkaSettings />);
  await espera();
  expect(otra.getByText(l10n.en.arka.assistant.rowOn)).toBeTruthy();
});

it('guarda «Órdenes en el chat» y abre las páginas de Arka', () => {
  const {getByTestId} = render(<ArkaSettings />);
  expect(getByTestId('arka-ordenes-switch').props.value).toBe(true);
  fireEvent(getByTestId('arka-ordenes-switch'), 'valueChange', false);
  expect(uiStore.setOrdenesEnChat).toHaveBeenCalledWith(false);
  for (const pagina of [
    'apps',
    'frases',
    'memoria',
    'salida',
    'tareas',
    'seguridad',
    'asistente',
  ]) {
    fireEvent.press(getByTestId(`arka-abrir-${pagina}`));
    expect(mockNavigate).toHaveBeenLastCalledWith(ROUTES.ARKA, {pagina});
  }
});
