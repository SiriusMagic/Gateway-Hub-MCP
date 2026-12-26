import React from 'react';
import {Alert, PermissionsAndroid} from 'react-native';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import * as quien from '../../../arka/quienContesta';
import {servidorStore} from '../../../arka/servidor';
import {l10n} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaServidor';
import {ServidorPage} from '../ServidorPage';

jest.mock('../../../specs/NativeArkaServidor', () => ({
  __esModule: true,
  default: {
    estado: jest.fn(),
    mirar: jest.fn(),
    escanear: jest.fn(),
    pegar: jest.fn(),
    olvidar: jest.fn(async () => {}),
    cortar: jest.fn(),
    onEspera: jest.fn(),
  },
}));
jest.mock('../../../arka/quienContesta', () => ({
  contestaElServidor: jest.fn(() => false),
  usarServidor: jest.fn(async () => {}),
  dejarServidor: jest.fn(async () => ({name: 'Qwen de aquí'})),
}));
let mockParams: object | undefined;
const mockSetParams = jest.fn();
const mockNavigation = {setParams: mockSetParams};
jest.mock('@react-navigation/native', () => ({
  ...jest.requireActual('@react-navigation/native'),
  useRoute: () => ({params: mockParams}),
  useNavigation: () => mockNavigation,
}));

const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.server;
let estado = servidorStore.estado;
const viejo = {
  emparejado: true,
  nombre: 'El viejo',
  modelo: 'Qwen',
  contexto: 8192,
  directo: false,
};
const abrir = async (e: Partial<typeof estado> = {}) => {
  estado = {
    emparejado: false,
    nombre: '',
    modelo: '',
    contexto: 0,
    directo: false,
    ...e,
  };
  const p = render(<ServidorPage />);
  await act(async () => {});
  return p;
};
const toca = (p: ReturnType<typeof render>, id: string) =>
  act(async () => {
    fireEvent.press(p.getByTestId(id));
  });
let permiso: jest.SpyInstance;

beforeEach(() => {
  jest.clearAllMocks();
  mockParams = undefined;
  nativa.estado.mockImplementation(async () => estado);
  nativa.onEspera.mockReturnValue({remove: jest.fn()});
  permiso = jest
    .spyOn(PermissionsAndroid, 'request')
    .mockResolvedValue('granted');
});

it('empareja con la cámara y dice que falta tocar en el otro', async () => {
  const p = await abrir();
  expect(p.getByText(textos.none)).toBeTruthy();
  expect(permiso).not.toHaveBeenCalled();
  let acaba = (_: string) => {};
  nativa.escanear.mockReturnValue(
    new Promise(r => {
      acaba = r;
    }),
  );
  await toca(p, 'servidor-escanear');
  expect(permiso).toHaveBeenCalledWith('android.permission.CAMERA');
  await act(async () => nativa.onEspera.mock.calls[0][0]());
  expect(p.getByText(textos.waiting)).toBeTruthy();
  estado = viejo;
  await act(async () => acaba(''));
  expect(p.getByText(textos.ready)).toBeTruthy();
  expect(p.getByText('Paired with El viejo')).toBeTruthy();
});

it('sin cámara queda pegar el código', async () => {
  permiso.mockResolvedValue('denied');
  const p = await abrir();
  await toca(p, 'servidor-escanear');
  expect(nativa.escanear).not.toHaveBeenCalled();
  expect(p.getByText(textos.cameraDenied)).toBeTruthy();
  nativa.pegar.mockResolvedValue('CODIGO');
  await toca(p, 'servidor-pegar');
  expect(p.getByText(textos.failures.CODIGO)).toBeTruthy();
  nativa.pegar.mockResolvedValue('CANCEL');
  await toca(p, 'servidor-pegar');
  expect(p.queryByTestId('servidor-aviso')).toBeNull();
});

it('usarlo falla sin cambiar nada, y se dice', async () => {
  const p = await abrir(viejo);
  (quien.usarServidor as jest.Mock).mockRejectedValueOnce(new Error('NO_ESTA'));
  await toca(p, 'servidor-usar');
  expect(p.getByText(textos.failures.NO_ESTA)).toBeTruthy();
  await toca(p, 'servidor-usar');
  expect(p.getByText('Now Qwen answers, on the other phone.')).toBeTruthy();
});

it('por la red directa: se explica, y sus fallos no cambian nada', async () => {
  const p = await abrir({...viejo, directo: true});
  expect(p.getByText(textos.directHow)).toBeTruthy();
  for (const motivo of ['RED_DIRECTA', 'SIN_DIRECTO'] as const) {
    (quien.usarServidor as jest.Mock).mockRejectedValueOnce(new Error(motivo));
    await toca(p, 'servidor-usar');
    expect(p.getByText(textos.failures[motivo])).toBeTruthy();
  }
  expect(quien.dejarServidor).not.toHaveBeenCalled();
  // «Cancelar» mientras Android pregunta no es un fallo.
  (quien.usarServidor as jest.Mock).mockRejectedValueOnce(new Error('CUT'));
  await toca(p, 'servidor-usar');
  expect(p.queryByTestId('servidor-aviso')).toBeNull();
  p.unmount();
  expect((await abrir(viejo)).queryByText(textos.directHow)).toBeNull();
});

it('«usa» y «deja de usar» se hacen una vez al abrir', async () => {
  mockParams = {hacer: 'usar'};
  const antes = await abrir(viejo);
  expect(quien.usarServidor).toHaveBeenCalledTimes(1);
  expect(mockSetParams).toHaveBeenCalledWith({hacer: undefined});
  antes.unmount();
  mockParams = {hacer: 'dejar'};
  const p = await abrir(viejo);
  expect(quien.dejarServidor).toHaveBeenCalledTimes(1);
  expect(p.getByText('Now Qwen de aquí answers, on this phone.')).toBeTruthy();
});

it('olvidar pregunta antes', async () => {
  const alerta = jest.spyOn(Alert, 'alert').mockImplementation(() => {});
  const p = await abrir(viejo);
  await toca(p, 'servidor-olvidar');
  expect(nativa.olvidar).not.toHaveBeenCalled();
  estado = {...viejo, emparejado: false};
  await act(async () => alerta.mock.calls[0][2]![1].onPress!());
  expect(nativa.olvidar).toHaveBeenCalledTimes(1);
  expect(p.getByText(textos.forgotten)).toBeTruthy();
});
