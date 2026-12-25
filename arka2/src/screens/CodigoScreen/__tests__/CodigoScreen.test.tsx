import React from 'react';
import {Alert} from 'react-native';

import {runInAction} from 'mobx';
import {pick, saveDocuments} from '@react-native-documents/picker';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import {codigo} from '../../../arka/codigo/codigo';
import {l10n} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaCodigo';
import {CodigoScreen} from '../CodigoScreen';

jest.mock('../../../specs/NativeArkaCodigo', () => ({
  __esModule: true,
  default: Object.fromEntries(
    [
      'lista',
      'crear',
      'renombrar',
      'borrar',
      'estado',
      'charla',
      'ponerCharla',
      'leer',
      'quitar',
      'punto',
      'deshacer',
      'guardar',
      'descartar',
      'diferencias',
      'pagina',
      'exportar',
      'importar',
    ].map(n => [n, jest.fn()]),
  ),
}));
jest.mock('@react-native-documents/picker', () => ({
  pick: jest.fn(),
  pickDirectory: jest.fn(),
  saveDocuments: jest.fn(),
  types: {zip: 'application/zip'},
}));
jest.mock('../../../specs/ArkaVistaAisladaNativeComponent', () => {
  const {View} = require('react-native');
  return {__esModule: true, default: (p: object) => <View {...p} />};
});
let mockParams: object | undefined;
const mockNavigation = {
  navigate: jest.fn(),
  setOptions: jest.fn(),
  setParams: jest.fn(),
};
jest.mock('@react-navigation/native', () => ({
  ...jest.requireActual('@react-navigation/native'),
  useIsFocused: () => true,
  useNavigation: () => mockNavigation,
  useRoute: () => ({params: mockParams}),
}));

const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.code;
const estado = (cambio = {}) =>
  JSON.stringify({
    id: 'p1',
    nombre: 'Taller',
    archivos: [
      {nombre: 'index.html', bytes: 10},
      {nombre: 'app.js', bytes: 5},
    ],
    paginas: ['index.html'],
    sinGuardar: true,
    sePuedeDeshacer: true,
    saltados: [],
    ...cambio,
  });

const abrir = async () => {
  const p = render(<CodigoScreen />);
  await act(async () => {});
  return p;
};
const entrar = async () => {
  const p = await abrir();
  await act(async () => {
    fireEvent.press(p.getByTestId('codigo-abrir-p1'));
  });
  return p;
};
const toca = async (p: ReturnType<typeof render>, id: string) =>
  act(async () => {
    fireEvent.press(p.getByTestId(id));
  });

let pedir: jest.SpyInstance;
let alerta: jest.SpyInstance;
beforeEach(() => {
  jest.clearAllMocks();
  mockParams = undefined;
  codigo.salir();
  nativa.lista.mockResolvedValue(
    JSON.stringify([
      {id: 'p1', nombre: 'Taller', archivos: 2, sinGuardar: true},
      {id: 'p2', nombre: '', archivos: 0, danado: true},
    ]),
  );
  nativa.charla.mockResolvedValue('');
  ['estado', 'crear', 'guardar', 'descartar', 'deshacer', 'quitar'].forEach(n =>
    nativa[n].mockResolvedValue(estado()),
  );
  nativa.punto.mockResolvedValue(true);
  nativa.diferencias.mockResolvedValue(
    JSON.stringify([
      {
        nombre: 'app.js',
        que: 'cambiado',
        mas: 1,
        menos: 1,
        texto: true,
        lineas: ['-let a = 1;', '+let a = 2;'],
      },
    ]),
  );
  nativa.pagina.mockResolvedValue(
    JSON.stringify({
      html: '<p>hola</p>',
      faltan: ['https://cdn.example/x.js'],
      mapa: [
        [1, 'index.html', 1],
        [5, 'app.js', 1],
      ],
    }),
  );
  pedir = jest.spyOn(codigo, 'pedir').mockResolvedValue(undefined);
  alerta = jest.spyOn(Alert, 'alert').mockImplementation(() => {});
});
afterEach(() => {
  pedir.mockRestore();
  alerta.mockRestore();
});

it('empezar crea el proyecto con nombre y se pone a ello', async () => {
  const p = await abrir();
  expect(p.getByTestId('codigo-empezar')).toBeDisabled();
  fireEvent.changeText(
    p.getByTestId('codigo-que'),
    'hazme una página con un reloj',
  );
  await toca(p, 'codigo-empezar');
  expect(nativa.crear).toHaveBeenCalledWith('Un reloj');
  expect(pedir).toHaveBeenCalledTimes(1);
  expect(pedir).toHaveBeenCalledWith('hazme una página con un reloj');
});

it('lo dicho en el chat llega escrito y sin enviar', async () => {
  mockParams = {pide: 'hazme una página web de recetas'};
  const p = await abrir();
  expect(p.getByTestId('codigo-que').props.value).toBe(
    'hazme una página web de recetas',
  );
  expect(nativa.crear).not.toHaveBeenCalled();
  expect(pedir).not.toHaveBeenCalled();
  expect(mockNavigation.setParams).toHaveBeenCalledWith({pide: undefined});
});

it('si no puede empezar, dice por qué y no pierde lo escrito', async () => {
  pedir.mockResolvedValue('OCUPADO');
  const p = await entrar();
  fireEvent.changeText(p.getByTestId('codigo-pide'), 'azul');
  await toca(p, 'codigo-enviar');
  expect(p.getByTestId('codigo-aviso')).toHaveTextContent(textos.why.OCUPADO);
  expect(p.getByTestId('codigo-pide').props.value).toBe('azul');
});

it('la página enseña su error con el archivo y la línea, y corregir solo al tocarlo', async () => {
  const p = await entrar();
  await toca(p, 'codigo-pagina');
  const vista = p.getByTestId('codigo-vista');
  expect(vista.props.html).toBe('<p>hola</p>');
  expect(p.getByTestId('codigo-faltan')).toHaveTextContent(/cdn\.example/);
  await act(async () => {
    vista.props.onFallo({
      nativeEvent: {que: `x is\nnot defined ${'y'.repeat(500)}`, linea: 7},
    });
    vista.props.onFallo({nativeEvent: {que: 'otro', linea: 1}});
  });
  expect(p.getByTestId('codigo-error')).toHaveTextContent(
    /app\.js, line 3: x is not defined/,
  );
  expect(pedir).not.toHaveBeenCalled();
  await toca(p, 'codigo-corregir');
  const [dicho] = pedir.mock.calls[0];
  expect(dicho).toContain('app.js, line 3');
  expect(dicho.length).toBeLessThan(350);
});

it('guardar enseña antes lo que cambia; descartar pregunta', async () => {
  const p = await entrar();
  await toca(p, 'codigo-cambios');
  expect(p.getByText('-let a = 1;')).toBeTruthy();
  expect(p.getByText('+let a = 2;')).toBeTruthy();
  await toca(p, 'codigo-descartar');
  expect(nativa.descartar).not.toHaveBeenCalled();
  await act(async () => alerta.mock.calls[0][2][1].onPress());
  expect(nativa.descartar).toHaveBeenCalledWith('p1');
  await toca(p, 'codigo-guardar');
  expect(nativa.guardar).toHaveBeenCalledWith('p1');
});

it('borrar un archivo pregunta por su nombre y se puede deshacer', async () => {
  nativa.leer.mockResolvedValue('let a = 1;');
  const p = await entrar();
  await toca(p, 'codigo-archivos');
  await toca(p, 'codigo-ver-app.js');
  expect(p.getByText('let a = 1;')).toBeTruthy();
  await toca(p, 'codigo-borrar-archivo');
  expect(alerta.mock.calls[0][0]).toContain('app.js');
  expect(nativa.quitar).not.toHaveBeenCalled();
  await act(async () => alerta.mock.calls[0][2][1].onPress());
  expect(nativa.punto).toHaveBeenCalledWith('p1', 'app.js');
  expect(nativa.quitar).toHaveBeenCalledWith('p1', 'app.js');
});

it('el ZIP va donde elija la persona; cerrar el selector no es un fallo', async () => {
  nativa.exportar.mockResolvedValue('/data/cache/codigo/Mi taller.zip');
  (saveDocuments as jest.Mock).mockRejectedValueOnce({
    code: 'OPERATION_CANCELED',
  });
  const p = await entrar();
  await toca(p, 'codigo-archivos');
  await toca(p, 'codigo-guardar-zip');
  expect(p.queryByTestId('codigo-archivos-aviso')).toBeNull();
  (saveDocuments as jest.Mock).mockResolvedValueOnce([{uri: 'x', error: null}]);
  await toca(p, 'codigo-guardar-zip');
  expect(saveDocuments).toHaveBeenLastCalledWith({
    sourceUris: ['file:///data/cache/codigo/Mi%20taller.zip'],
    fileName: 'Mi taller.zip',
    mimeType: 'application/zip',
  });
  expect(p.getByTestId('codigo-archivos-aviso')).toHaveTextContent(
    textos.zipSaved,
  );
});

it('un ZIP que no vale lo dice', async () => {
  (pick as jest.Mock).mockResolvedValue([{uri: 'content://x', name: 'a.zip'}]);
  nativa.importar.mockRejectedValue({code: 'NO_ES_ZIP', message: ''});
  const p = await abrir();
  await toca(p, 'codigo-zip');
  expect(nativa.importar).toHaveBeenCalledWith('content://x', false, 'a');
  expect(p.getByTestId('codigo-aviso')).toHaveTextContent(textos.why.NO_ES_ZIP);
});

it('borrar un proyecto pregunta; el dañado no se abre pero se puede borrar', async () => {
  const p = await abrir();
  expect(p.getByTestId('codigo-abrir-p2')).toBeDisabled();
  await toca(p, 'codigo-borrar-p2');
  expect(nativa.borrar).not.toHaveBeenCalled();
  await act(async () => alerta.mock.calls[0][2][1].onPress());
  expect(nativa.borrar).toHaveBeenCalledWith('p2');
});

it('la respuesta cuenta lo que cambió, no lo que dice el modelo', async () => {
  nativa.charla.mockResolvedValue(
    JSON.stringify([
      {de: 'persona', texto: 'ponlo azul'},
      {
        de: 'arka',
        final: 'atascado',
        cambios: [],
        fallidos: ['app.js'],
        dice: 'Ya está azul.',
      },
    ]),
  );
  const p = await entrar();
  expect(p.getByText(textos.nothing)).toBeTruthy();
  expect(p.getByText(textos.end.atascado)).toBeTruthy();
  expect(p.getByText('Could not change: app.js')).toBeTruthy();
  expect(p.queryByTestId('codigo-deshacer')).toBeNull();
});

it('la pregunta de borrar del modelo y Detener', async () => {
  const p = await entrar();
  const contestar = jest.spyOn(codigo, 'contestar').mockImplementation();
  const detener = jest.spyOn(codigo, 'detener').mockImplementation();
  await act(async () =>
    runInAction(() => {
      codigo.trabajandoEn = 'p1';
      codigo.paso = {que: 'escribe', archivo: 'app.js', letras: 120};
      codigo.pregunta = 'app.js';
    }),
  );
  expect(p.getByTestId('codigo-paso')).toHaveTextContent(
    'Writing app.js · 120 characters',
  );
  expect(p.getByTestId('codigo-enviar')).toBeDisabled();
  await toca(p, 'codigo-no-borrar');
  expect(contestar).toHaveBeenLastCalledWith(false);
  await toca(p, 'codigo-si-borrar');
  expect(contestar).toHaveBeenLastCalledWith(true);
  await toca(p, 'codigo-detener');
  expect(detener).toHaveBeenCalled();
  await act(async () =>
    runInAction(() => {
      codigo.trabajandoEn = undefined;
      codigo.paso = undefined;
      codigo.pregunta = undefined;
    }),
  );
  contestar.mockRestore();
  detener.mockRestore();
});
