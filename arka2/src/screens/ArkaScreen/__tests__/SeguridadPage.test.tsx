import React from 'react';

import Clipboard from '@react-native-clipboard/clipboard';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import {l10n, t} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaPaginas';
import {SeguridadPage} from '../SeguridadPage';

jest.mock('../../../specs/NativeArkaPaginas', () => ({
  __esModule: true,
  default: {
    seguridad: jest.fn(),
    borrarCierres: jest.fn(),
    puertos: jest.fn(),
    dejarDeMirar: jest.fn(),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.security;

const app = (mas = {}) => ({
  paquete: 'com.zirakusa.notas',
  nombre: 'Notas',
  riesgo: 'OK',
  entradas: [{tipo: 'HUB_LINK', donde: 'com.zirakusa.notas.hublink'}],
  permisos: [],
  avisos: [],
  ...mas,
});
const accesos = (mas = {}) => ({
  total: 0,
  rechazados: 0,
  rechazadosHoy: 0,
  alarma: false,
  sospechosos: [],
  ultimos: [],
  ...mas,
});
const con = (mas = {}) =>
  JSON.stringify({apps: [app()], accesos: accesos(), cierres: [], ...mas});

beforeEach(() => {
  jest.clearAllMocks();
  nativa.seguridad.mockResolvedValue(con());
  nativa.puertos.mockResolvedValue('[]');
});

it('al abrir mira los puertos conocidos, y todo solo si se pide', async () => {
  const p = render(<SeguridadPage />);
  await p.findByText(textos.ok);
  p.getByText(textos.portsNone);
  p.getByText(textos.exitOff);
  expect(nativa.puertos.mock.calls).toEqual([[false]]);

  nativa.puertos.mockResolvedValue(
    JSON.stringify([
      {
        puerto: 40022,
        nombre: '',
        riesgo: 'WATCH',
        protocolo: 'SSH',
        anunciado: true,
      },
    ]),
  );
  await act(async () => fireEvent.press(p.getByTestId('seguridad-todos')));
  expect(nativa.puertos).toHaveBeenLastCalledWith(true);
  p.getByText('40022');
  p.getByText(textos.watch);
  expect(p.queryByText(textos.ok)).toBeNull();
});

it('si algo no se pudo leer no dice que todo está en orden', async () => {
  nativa.puertos.mockRejectedValue(new Error('no'));
  const p = render(<SeguridadPage />);
  await p.findByText(textos.portsFailed);
  expect(p.queryByText(textos.ok)).toBeNull();
  expect(p.queryByText(textos.portsNone)).toBeNull();
  p.unmount();

  nativa.puertos.mockResolvedValue('[]');
  nativa.seguridad.mockRejectedValue(new Error('no'));
  const q = render(<SeguridadPage />);
  await q.findByText(textos.readFailed);
  expect(q.queryByText(textos.ok)).toBeNull();
});

it('se puede parar, y al salir se deja de mirar', async () => {
  nativa.puertos.mockReturnValue(new Promise(() => {}));
  const p = render(<SeguridadPage />);
  fireEvent.press(await p.findByTestId('seguridad-parar'));
  expect(nativa.dejarDeMirar).toHaveBeenCalledTimes(1);
  expect(p.queryByTestId('seguridad-parar')).toBeNull();
  p.unmount();
  expect(nativa.dejarDeMirar).toHaveBeenCalledTimes(2);
  await act(async () => {});
});

it('enseña quién intentó entrar, los avisos y los cierres', async () => {
  nativa.seguridad.mockResolvedValue(
    con({
      apps: [
        app({
          riesgo: 'WATCH',
          permisos: ['cámara'],
          avisos: [{codigo: 'CLEARTEXT', detalle: ''}],
        }),
      ],
      accesos: accesos({
        total: 3,
        rechazados: 3,
        rechazadosHoy: 3,
        alarma: true,
        sospechosos: [{de: 'com.example.spy', veces: 3}],
      }),
      cierres: [{cuando: 1, error: 'Error: x', informe: 'informe'}],
    }),
  );
  const p = render(<SeguridadPage />);
  await p.findByText(textos.accessAlarm);
  p.getByText(t(textos.suspect, {who: 'com.example.spy', n: '3'}));
  p.getByText(textos.issues.CLEARTEXT);
  fireEvent.press(p.getByTestId('seguridad-copiar'));
  expect(Clipboard.setString).toHaveBeenCalledWith('informe');
  nativa.seguridad.mockResolvedValue(con());
  await act(async () =>
    fireEvent.press(p.getByTestId('seguridad-borrar-cierres')),
  );
  expect(nativa.borrarCierres).toHaveBeenCalled();
  p.getByText(textos.crashesNone);
});
