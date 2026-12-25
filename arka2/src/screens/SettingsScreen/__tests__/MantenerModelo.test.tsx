import React from 'react';

import {runInAction} from 'mobx';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import {modelStore} from '../../../store';
import {SettingsScreen} from '../SettingsScreen';

jest.mock('../../../arka/ordenes', () => ({hayArka: () => true}));

it('viene encendido, avisa de la memoria y solo sale si Arka suelta el modelo', async () => {
  const p = render(<SettingsScreen />, {
    withSafeArea: true,
    withNavigation: true,
  });
  const boton = p.getByTestId('mantener-modelo-switch');
  expect(boton.props.value).toBe(true);
  p.getByText(/5 minutes.*several GB/);
  await act(async () => fireEvent(boton, 'valueChange', false));
  expect(modelStore.updateMantenerModelo).toHaveBeenCalledWith(false);

  act(() => runInAction(() => (modelStore.useAutoRelease = false)));
  p.rerender(<SettingsScreen />);
  expect(p.queryByTestId('mantener-modelo-switch')).toBeNull();
  act(() => runInAction(() => (modelStore.useAutoRelease = true)));
});
