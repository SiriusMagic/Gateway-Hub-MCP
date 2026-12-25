import React from 'react';

import Clipboard from '@react-native-clipboard/clipboard';
import {pick} from '@react-native-documents/picker';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import {revisar} from '../../../arka/revisar';
import {l10n} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaRevisar';
import {RevisarScreen} from '../RevisarScreen';

jest.mock('../../../specs/NativeArkaRevisar', () => ({
  __esModule: true,
  default: Object.fromEntries(
    [
      'apps',
      'busca',
      'activas',
      'archivo',
      'instalada',
      'parar',
      'lista',
      'texto',
      'paraElModelo',
      'olvida',
    ].map(n => [n, jest.fn()]),
  ),
}));
jest.mock('@react-native-documents/picker', () => ({
  pick: jest.fn(),
  types: {allFiles: '*/*'},
}));
let mockParams: object | undefined;
const mockNavigation = {setOptions: jest.fn(), setParams: jest.fn()};
jest.mock('@react-navigation/native', () => ({
  ...jest.requireActual('@react-navigation/native'),
  useIsFocused: () => true,
  useNavigation: () => mockNavigation,
  useRoute: () => ({params: mockParams}),
}));

const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.inspect;
const revision = (cambio = {}) =>
  JSON.stringify({
    id: 1,
    archivo: 'app.apk',
    bytes: 2048,
    sha256: 'abcd',
    nombre: 'Linterna',
    paquete: 'com.ejemplo.linterna',
    version: '1.0',
    codigo: 1,
    sdkMinimo: 26,
    sdkDestino: 35,
    poderes: [
      {
        id: 'leer_sms',
        peso: 'DELICADO',
        frase: 'Read your SMS.',
        pruebas: ['android.permission.READ_SMS'],
        concedido: true,
      },
    ],
    senales: [{id: 'sms_fuera', frase: 'It could send them elsewhere.'}],
    notas: [],
    faltas: [],
    limite: 'No warnings does not mean it is safe.',
    activa: [],
    instalada: '',
    mismaFirma: null,
    origen: '',
    firma: {
      esquemas: ['v2'],
      buena: false,
      certificados: [{huella: 'ff', dueno: 'CN=X', pruebas: false}],
    },
    banderas: {
      depurable: false,
      soloPruebas: false,
      claro: null,
      copia: true,
      redPropia: false,
    },
    permisos: [
      {nombre: 'android.permission.READ_SMS', hasta: 0, concedido: true},
    ],
    cuantosPermisos: 1,
    componentes: [],
    cuantosComponentes: 0,
    abiertos: 0,
    bibliotecas: [],
    abis: [],
    partes: [],
    dentro: [],
    archivos: 3,
    clases: 250,
    direcciones: 0,
    ...cambio,
  });

const abrir = async () => {
  const p = render(<RevisarScreen />);
  await act(async () => {});
  return p;
};
const toca = async (p: ReturnType<typeof render>, id: string) =>
  act(async () => {
    fireEvent.press(p.getByTestId(id));
  });

beforeEach(async () => {
  jest.clearAllMocks();
  mockParams = undefined;
  nativa.apps.mockResolvedValue(
    JSON.stringify([
      {nombre: 'Árbol', paquete: 'com.arbol'},
      {nombre: 'WhatsApp', paquete: 'com.whatsapp'},
    ]),
  );
  nativa.activas.mockResolvedValue(
    JSON.stringify([
      {
        id: 'ACCESIBILIDAD',
        papel: 'Accessibility',
        sabe: true,
        apps: [{nombre: 'Linterna', paquete: 'com.ejemplo.linterna'}],
      },
      {id: 'AVISOS', papel: 'Notifications', sabe: true, apps: []},
      {id: 'ADMINISTRADOR', papel: 'Admin', sabe: false, apps: []},
    ]),
  );
  nativa.archivo.mockResolvedValue(revision());
  nativa.instalada.mockResolvedValue(revision());
  nativa.olvida.mockResolvedValue(true);
  nativa.texto.mockResolvedValue('INFORME');
  (pick as jest.Mock).mockResolvedValue([{uri: 'content://x'}]);
  await act(async () => revisar.salir());
});

it('elegir un archivo enseña primero lo que puede hacer', async () => {
  const p = await abrir();
  await toca(p, 'revisar-elegir');
  expect(nativa.archivo).toHaveBeenCalledWith('content://x');
  p.getByText('Read your SMS.');
  p.getByText(`${textos.granted} · READ_SMS`);
  p.getByText('It could send them elsewhere.');
  p.getByText('No warnings does not mean it is safe.');
  p.getByText(`v2 · ${textos.signedBad}`);
  await toca(p, 'revisar-copiar');
  expect(Clipboard.setString).toHaveBeenCalledWith('INFORME');
});

it('dice quién manda ahora y deja revisarla; lo que no se sabe, también', async () => {
  const p = await abrir();
  p.getByText(textos.nobody);
  p.getByText(textos.unknown);
  await toca(p, 'revisar-ACCESIBILIDAD-com.ejemplo.linterna');
  expect(nativa.instalada).toHaveBeenCalledWith('com.ejemplo.linterna');
});

it('busca entre las instaladas sin acentos', async () => {
  const p = await abrir();
  fireEvent.changeText(p.getByTestId('revisar-buscar'), 'arbol');
  p.getByTestId('revisar-app-com.arbol');
  expect(p.queryByTestId('revisar-app-com.whatsapp')).toBeNull();
});

it('cerrar el selector no es un fallo; que no quepa, sí', async () => {
  const p = await abrir();
  (pick as jest.Mock).mockRejectedValueOnce({code: 'OPERATION_CANCELED'});
  await toca(p, 'revisar-elegir');
  expect(p.queryByTestId('revisar-aviso')).toBeNull();
  nativa.archivo.mockRejectedValueOnce({code: 'SIN_SITIO'});
  await toca(p, 'revisar-elegir');
  p.getByText(textos.why.SIN_SITIO);
});

it('la app que se nombró en el chat se revisa al llegar', async () => {
  mockParams = {dicho: 'qué puede hacer la app Linterna'};
  nativa.busca.mockResolvedValue('com.ejemplo.linterna');
  const p = await abrir();
  expect(nativa.busca).toHaveBeenCalledWith('qué puede hacer la app Linterna');
  expect(nativa.instalada).toHaveBeenCalledWith('com.ejemplo.linterna');
  expect(mockNavigation.setParams).toHaveBeenCalledWith({dicho: undefined});
  p.getByText('Read your SMS.');
});

it('y si no está entre las que se ven, se dice', async () => {
  mockParams = {dicho: 'qué puede hacer la app Rara'};
  nativa.busca.mockResolvedValue('');
  const p = await abrir();
  p.getByText(textos.notFound);
  expect(nativa.instalada).not.toHaveBeenCalled();
});

it('las listas largas se piden por trozos y con lo buscado', async () => {
  const p = await abrir();
  await toca(p, 'revisar-elegir');
  expect(nativa.lista).not.toHaveBeenCalled();
  nativa.lista.mockImplementation(async (_id, _cual, q, desde) =>
    JSON.stringify({
      total: q ? 1 : 2,
      filas: [{t: q ? 'com.Hallada' : `com.C${desde}`, bytes: -1}],
    }),
  );
  await toca(p, 'revisar-lista-clases');
  p.getByText('com.C0');
  await toca(p, 'revisar-lista-clases-mas');
  expect(nativa.lista).toHaveBeenLastCalledWith(1, 'clases', '', 1);
  p.getByText('com.C1');
  await act(async () => {
    fireEvent.changeText(p.getByTestId('revisar-lista-clases-buscar'), 'hal');
  });
  expect(nativa.lista).toHaveBeenLastCalledWith(1, 'clases', 'hal', 0);
  p.getByText('com.Hallada');
  expect(p.queryByText('com.C0')).toBeNull();
});

it('sin modelo cargado, la pregunta dice qué falta', async () => {
  const p = await abrir();
  await toca(p, 'revisar-elegir');
  await toca(p, 'revisar-explica');
  p.getByText(textos.noAnswer.SIN_MODELO);
});
