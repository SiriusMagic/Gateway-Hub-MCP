import React from 'react';
import {AppState, Linking, PermissionsAndroid} from 'react-native';

import {runInAction} from 'mobx';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import {l10n} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaAsistente';
import {asrStore} from '../../../store';
import {AsistentePage} from '../AsistentePage';

jest.mock('../../../specs/NativeArkaAsistente', () => ({
  __esModule: true,
  default: {estado: jest.fn(), ajustes: jest.fn()},
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.assistant;
const con = (mas = {}) =>
  nativa.estado.mockResolvedValue({
    elegida: false,
    microfono: false,
    voz: '',
    tardo: 0,
    ...mas,
  });
const monta = async () => {
  const u = render(<AsistentePage />);
  await act(async () => {});
  return u;
};

describe('Página del asistente', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    con();
    nativa.ajustes.mockResolvedValue(true);
  });

  it('de fábrica no lo es, y dice qué falta', async () => {
    const u = await monta();
    expect(u.getByText(textos.isOff)).toBeTruthy();
    expect(u.getByText(textos.micMissing)).toBeTruthy();
    expect(u.getByText(textos.voiceMissing)).toBeTruthy();
    expect(u.queryByTestId('asistente-tardo')).toBeNull();
    await act(async () => fireEvent.press(u.getByTestId('asistente-ajustes')));
    expect(nativa.ajustes).toHaveBeenCalledTimes(1);
    expect(u.queryByText(textos.noSettings)).toBeNull();
    nativa.ajustes.mockResolvedValue(false);
    await act(async () => fireEvent.press(u.getByTestId('asistente-ajustes')));
    expect(u.getByText(textos.noSettings)).toBeTruthy();
  });

  it('al volver de Android lo mira otra vez', async () => {
    const oye = jest.spyOn(AppState, 'addEventListener');
    const u = await monta();
    con({elegida: true, microfono: true, voz: 'base', tardo: 123.4});
    const avisar = oye.mock.calls.filter(c => c[0] === 'change').pop()![1];
    await act(async () => avisar('active'));
    expect(u.getByText(textos.isOn)).toBeTruthy();
    expect(u.queryByTestId('asistente-microfono')).toBeNull();
    expect(u.queryByTestId('asistente-voz')).toBeNull();
    expect(u.getByTestId('asistente-tardo')).toHaveTextContent(/123 ms/);
  });

  it('pide el micrófono; si Android ya no pregunta, abre sus ajustes', async () => {
    const pide = jest.spyOn(PermissionsAndroid, 'request');
    const ajustes = jest
      .spyOn(Linking, 'openSettings')
      .mockResolvedValue(undefined as any);
    const u = await monta();
    pide.mockResolvedValue('denied');
    await act(async () =>
      fireEvent.press(u.getByTestId('asistente-microfono')),
    );
    expect(pide).toHaveBeenCalledWith('android.permission.RECORD_AUDIO');
    expect(ajustes).not.toHaveBeenCalled();
    pide.mockResolvedValue('never_ask_again');
    await act(async () =>
      fireEvent.press(u.getByTestId('asistente-microfono')),
    );
    expect(ajustes).toHaveBeenCalledTimes(1);
  });

  it('descarga el modelo de voz solo al tocar, y al acabar lo mira', async () => {
    const baja = jest.spyOn(asrStore, 'downloadModel');
    const u = await monta();
    expect(baja).not.toHaveBeenCalled();
    fireEvent.press(u.getByTestId('asistente-voz'));
    expect(baja).toHaveBeenCalledWith(asrStore.setupTier);
    con({voz: 'base'});
    await act(async () => {
      runInAction(() => {
        asrStore.downloadStates = {
          ...asrStore.downloadStates,
          [asrStore.setupTier]: 'ready',
        };
      });
    });
    expect(u.getByText(textos.voiceOk)).toBeTruthy();
  });
});
