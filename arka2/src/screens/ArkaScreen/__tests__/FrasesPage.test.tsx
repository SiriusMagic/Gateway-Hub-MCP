import React from 'react';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import {l10n, t} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaPaginas';
import {FrasesPage} from '../FrasesPage';

let mockParams: {texto?: string} | undefined;
jest.mock('@react-navigation/native', () => ({
  ...jest.requireActual('@react-navigation/native'),
  useRoute: () => ({params: mockParams}),
}));
jest.mock('../../../specs/NativeArkaPaginas', () => ({
  __esModule: true,
  default: {
    frases: jest.fn(),
    ordenes: jest.fn(),
    ensenar: jest.fn(),
    olvidarFrase: jest.fn(),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.phrases;
const linterna = {
  intento: 'lucia.flashlight_on',
  nombre: 'Encender la linterna',
  app: 'Sistema',
};
const con = (mas = {}) =>
  JSON.stringify({ensenadas: [], charla: [], problema: '', ...mas});

beforeEach(() => {
  jest.clearAllMocks();
  mockParams = undefined;
  nativa.frases.mockResolvedValue(con());
  nativa.ordenes.mockResolvedValue(
    JSON.stringify([
      linterna,
      {intento: 'x', nombre: 'Subir el volumen', app: 'Sistema'},
    ]),
  );
});

it('enseña la frase que viene del chat', async () => {
  mockParams = {texto: 'dame luz porfa'};
  const p = render(<FrasesPage />);
  await p.findByText(textos.none);
  expect(p.getByTestId('frases-dicho').props.value).toBe('dame luz porfa');
  fireEvent.press(p.getByTestId('frases-elegir'));
  fireEvent.changeText(p.getByTestId('frases-buscar'), 'LINTÉRNA');
  expect(p.queryByTestId('frases-orden-x')).toBeNull();
  fireEvent.press(p.getByTestId('frases-orden-lucia.flashlight_on'));
  nativa.ensenar.mockResolvedValue(
    con({
      ensenadas: [
        {
          texto: 'dame luz porfa',
          intento: linterna.intento,
          orden: 'enciende la linterna',
          app: 'Sistema',
        },
      ],
    }),
  );
  await act(async () => fireEvent.press(p.getByTestId('frases-ensenar')));
  expect(nativa.ensenar).toHaveBeenCalledWith(
    'dame luz porfa',
    linterna.intento,
  );
  p.getByText(t(textos.taught, {text: 'dame luz porfa'}));
  nativa.olvidarFrase.mockResolvedValue(con());
  await act(async () =>
    fireEvent.press(p.getByTestId('frases-olvidar-dame luz porfa')),
  );
  expect(nativa.olvidarFrase).toHaveBeenCalledWith(
    linterna.intento,
    'dame luz porfa',
  );
});

it('dice por qué no la aprendió y olvida las que no son órdenes', async () => {
  nativa.frases.mockResolvedValue(con({charla: ['pon música']}));
  const p = render(<FrasesPage />);
  await p.findByText('pon música');
  fireEvent.changeText(p.getByTestId('frases-dicho'), 'a<');
  fireEvent.press(p.getByTestId('frases-elegir'));
  fireEvent.press(p.getByTestId('frases-orden-x'));
  nativa.ensenar.mockResolvedValue(
    con({problema: 'VARIANTS', charla: ['pon música']}),
  );
  await act(async () => fireEvent.press(p.getByTestId('frases-ensenar')));
  p.getByText(textos.problems.VARIANTS);
  expect(p.getByTestId('frases-dicho').props.value).toBe('a<');
  nativa.olvidarFrase.mockResolvedValue(con());
  await act(async () =>
    fireEvent.press(p.getByTestId('frases-olvidar-pon música')),
  );
  expect(nativa.olvidarFrase).toHaveBeenCalledWith('', 'pon música');
});

it('si no se puede leer, lo dice', async () => {
  nativa.frases.mockRejectedValue(new Error('no'));
  const p = render(<FrasesPage />);
  await p.findByText(textos.readFailed);
});
