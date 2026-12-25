import React from 'react';
import {Alert} from 'react-native';

import {act, fireEvent, render, waitFor} from '../../../../jest/test-utils';
import {salidaStore} from '../../../arka/salida';
import {l10n} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaSalida';
import {modelStore} from '../../../store';
import {SalidaPage} from '../SalidaPage';

jest.mock('../../../specs/NativeArkaSalida', () => ({
  __esModule: true,
  default: {
    estado: jest.fn(),
    guardar: jest.fn(),
    pedirClave: jest.fn(),
    olvidarClave: jest.fn(),
    encender: jest.fn(),
    probar: jest.fn(),
    borrarCredenciales: jest.fn(),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.exit;

let estado = salidaStore.estado;
const abrir = async (cambio: Partial<typeof estado> = {}) => {
  estado = {
    encendida: false,
    configurada: true,
    direccion: 'https://mio.example',
    modelo: 'm',
    servidor: 'https://mio.example:443',
    tieneClave: false,
    avisoDeBorrado: false,
    ...cambio,
  };
  const pagina = render(<SalidaPage />);
  await act(async () => {});
  return pagina;
};

beforeEach(() => {
  jest.clearAllMocks();
  nativa.estado.mockImplementation(async () => estado);
  (modelStore as any).manualReleaseContext = jest.fn(async () => {});
  (modelStore as any).activeModelId = undefined;
});

it('apagada no deja probar; encenderla sin datos dice qué falta', async () => {
  const p = await abrir({configurada: false, direccion: '', modelo: ''});
  expect(p.getByTestId('salida-switch').props.value).toBe(false);
  expect(p.getByTestId('salida-probar')).toBeDisabled();
  expect(p.getByTestId('salida-clave')).toBeDisabled();
  nativa.encender.mockResolvedValue(false);
  await act(async () => {
    fireEvent(p.getByTestId('salida-switch'), 'valueChange', true);
  });
  expect(p.getByText(textos.first)).toBeTruthy();
  expect(nativa.probar).not.toHaveBeenCalled();
});

it('guarda, y dice si la clave se olvidó o qué está mal', async () => {
  const p = await abrir({tieneClave: true});
  fireEvent.changeText(
    p.getByTestId('salida-direccion'),
    'https://otro.example',
  );
  nativa.guardar.mockImplementationOnce(async () => {
    estado = {...estado, tieneClave: false};
    return '';
  });
  await act(async () => {
    fireEvent.press(p.getByTestId('salida-guardar'));
  });
  expect(nativa.guardar).toHaveBeenCalledWith('https://otro.example', 'm');
  await waitFor(() => p.getByText(textos.savedKeyForgotten));

  nativa.guardar.mockResolvedValueOnce('ADDRESS');
  await act(async () => {
    fireEvent.press(p.getByTestId('salida-guardar'));
  });
  await waitFor(() => p.getByText(textos.problems.ADDRESS));
});

it('la clave la pide Android: aquí no hay dónde escribirla', async () => {
  const p = await abrir();
  nativa.pedirClave.mockResolvedValue('');
  await act(async () => {
    fireEvent.press(p.getByTestId('salida-clave'));
  });
  expect(Object.keys(nativa.pedirClave.mock.calls[0][0]).sort()).toEqual([
    'cancelar',
    'detalle',
    'guardar',
    'titulo',
  ]);
  await waitFor(() => p.getByText(textos.keyDone));
});

it('al apagarla el chat deja de usar tu Workflow', async () => {
  const p = await abrir({encendida: true});
  (modelStore as any).activeModelId = 'tu-workflow/m';
  nativa.encender.mockResolvedValue(true);
  await act(async () => {
    fireEvent(p.getByTestId('salida-switch'), 'valueChange', false);
  });
  expect(modelStore.manualReleaseContext).toHaveBeenCalledTimes(1);
});

it('borrar pregunta antes', async () => {
  const alerta = jest.spyOn(Alert, 'alert').mockImplementation(() => {});
  const p = await abrir({tieneClave: true});
  fireEvent.press(p.getByTestId('salida-borrar'));
  expect(nativa.borrarCredenciales).not.toHaveBeenCalled();
  nativa.borrarCredenciales.mockResolvedValue(true);
  await act(async () => {
    alerta.mock.calls[0][2]![1].onPress!();
  });
  await waitFor(() => p.getByText(textos.wipeDone));
});
