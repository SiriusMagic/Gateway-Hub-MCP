import React from 'react';

import Clipboard from '@react-native-clipboard/clipboard';

import {act, fireEvent, render, waitFor} from '../../../../jest/test-utils';
import type {AppConectada, Canal} from '../../../arka/paginas';
import {l10n} from '../../../locales';
import brainReal from '../../../specs/NativeArkaBrain';
import nativaReal from '../../../specs/NativeArkaPaginas';
import {AppsPage} from '../AppsPage';

jest.mock('../../../specs/NativeArkaPaginas', () => ({
  __esModule: true,
  default: {
    apps: jest.fn(),
    conectar: jest.fn(),
    conectarTodas: jest.fn(),
    abrir: jest.fn(),
  },
}));
jest.mock('../../../specs/NativeArkaBrain', () => ({
  __esModule: true,
  default: {mcpLocal: jest.fn(), ponerMcpLocal: jest.fn()},
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const brain = brainReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.apps;

const canal = (c: Partial<Canal>): Canal => ({
  encendido: null,
  soloPersona: false,
  dias: 0,
  queda: 0,
  hasta: 0,
  porque: '',
  donde: '',
  mensaje: '',
  ...c,
});
const app = (
  paquete: string,
  nombre: string,
  c: Partial<Canal>,
  mas: Partial<AppConectada> = {},
): AppConectada => ({
  paquete,
  nombre,
  version: '1.0',
  estado: c.encendido ? 'LISTED' : 'IPC_OFF',
  canal: canal(c),
  problema: '',
  herramientas: [],
  ejemplos: [],
  ...mas,
});
const DIA = 86_400_000;
const sms = app('com.zirakusa.sms', 'SMS', {
  encendido: false,
  soloPersona: true,
  porque: 'EXPIRED',
  donde: 'SMS › Ajustes',
});
const telefono = app('com.zirakusa.telefono', 'Teléfono', {
  encendido: true,
  soloPersona: true,
  dias: 7,
  queda: 3 * DIA,
  hasta: Date.now() + 3 * DIA,
});
const notas = app(
  'com.zirakusa.notas',
  'Notas',
  {encendido: true},
  {ejemplos: ['anota comprar pan']},
);

const abrir = async (...lista: AppConectada[]) => {
  nativa.apps.mockResolvedValue(JSON.stringify(lista));
  const p = render(<AppsPage />);
  await act(async () => {});
  return p;
};

beforeEach(() => {
  jest.clearAllMocks();
  brain.mcpLocal.mockResolvedValue(true);
  nativa.abrir.mockResolvedValue(true);
});

// De ProposedTest (1.1.2): theCardsSayHowEachChannelIs.
it('cada tarjeta dice cómo está su conexión', async () => {
  const p = await abrir(sms, telefono, notas);
  expect(
    p.getByText(`${textos.why.EXPIRED}\nTurn it on in SMS › Ajustes.`),
  ).toBeTruthy();
  expect(
    p.getByText(/^On until .+\. 3 days left\. Allowed for 7 days\.$/),
  ).toBeTruthy();
  expect(p.getByText(textos.onNoEnd)).toBeTruthy();
  await act(async () => {
    fireEvent.press(p.getByTestId('apps-conexion-com.zirakusa.sms'));
  });
  expect(nativa.abrir).toHaveBeenCalledWith('com.zirakusa.sms', true);
});

// De ProposedTest (1.1.2): allAppsAtOnceListsThoseOnlyThePersonCanSwitchOn.
it('encender todas dice cuáles solo puede encender la persona', async () => {
  const p = await abrir(sms, telefono, notas);
  expect(p.getByText('Connections on: 2 of 3.')).toBeTruthy();
  nativa.conectarTodas.mockResolvedValue(
    JSON.stringify({
      encendidas: true,
      hechas: [{paquete: 'a.a', nombre: 'Notas'}],
      persona: [
        {paquete: 'com.zirakusa.sms', nombre: 'SMS'},
        // Se encendió mientras tanto dentro de ella: ya no falta.
        {paquete: 'com.zirakusa.telefono', nombre: 'Teléfono'},
      ],
      calladas: [{paquete: 'b.b', nombre: 'Clima'}],
    }),
  );
  await act(async () => {
    fireEvent.press(p.getByTestId('apps-encender-todas'));
  });
  expect(nativa.conectarTodas).toHaveBeenCalledWith(true);
  await waitFor(() => p.getByText('On now: Notas.'));
  expect(p.getByText(textos.person)).toBeTruthy();
  expect(p.getAllByText('Turn on in SMS')).toHaveLength(2);
  expect(p.queryByText('Turn on in Teléfono')).toBeNull();
  expect(p.getByText('No answer from: Clima.')).toBeTruthy();
});

it('si la app no deja encenderla, sigue apagada y dice sus palabras', async () => {
  const p = await abrir(sms);
  nativa.conectar.mockResolvedValue(
    JSON.stringify(canal({encendido: false, mensaje: 'Enciéndela en SMS'})),
  );
  const interruptor = p.getByTestId('app-switch-com.zirakusa.sms');
  await act(async () => {
    fireEvent(interruptor, 'valueChange', true);
  });
  await waitFor(() => p.getByText(/Enciéndela en SMS/));
  expect(p.getByTestId('app-switch-com.zirakusa.sms').props.value).toBe(false);
});

it('un ejemplo se copia y no se ejecuta', async () => {
  const p = await abrir(notas);
  fireEvent.press(p.getByTestId('app-ejemplos-com.zirakusa.notas'));
  fireEvent.press(p.getByText('anota comprar pan'));
  expect(Clipboard.setString).toHaveBeenCalledWith('anota comprar pan');
  expect(p.getByText(/Copied: “anota comprar pan”/)).toBeTruthy();
});

it('«Permitir MCP local» se guarda aquí', async () => {
  const p = await abrir();
  expect(p.getByTestId('arka-mcp-switch').props.value).toBe(true);
  await act(async () => {
    fireEvent(p.getByTestId('arka-mcp-switch'), 'valueChange', false);
  });
  expect(brain.ponerMcpLocal).toHaveBeenCalledWith(false);
  expect(p.getByText(textos.none)).toBeTruthy();
});

it('si no se pueden leer, lo dice', async () => {
  nativa.apps.mockRejectedValue(new Error('x'));
  const p = render(<AppsPage />);
  await waitFor(() => p.getByText(textos.readFailed));
});
