import React from 'react';

import {fireEvent, render} from '../../../../jest/test-utils';
import {uiStore} from '../../../store';
import {ROUTES} from '../../../utils/navigationConstants';
import {ArkaSettings} from '../ArkaSettings';

const mockNavigate = jest.fn();
jest.mock('@react-navigation/native', () => ({
  ...jest.requireActual('@react-navigation/native'),
  useNavigation: () => ({navigate: mockNavigate}),
}));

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
  ]) {
    fireEvent.press(getByTestId(`arka-abrir-${pagina}`));
    expect(mockNavigate).toHaveBeenLastCalledWith(ROUTES.ARKA, {pagina});
  }
});
