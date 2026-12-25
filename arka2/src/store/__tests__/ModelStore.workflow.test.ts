jest.unmock('../ModelStore');

import {runInAction} from 'mobx';

import {MotorDelWorkflow, salidaStore} from '../../arka/salida';
import {serverStore} from '../ServerStore';
import {modelStore} from '../ModelStore';

const poner = (encendida: boolean) =>
  runInAction(() => {
    salidaStore.estado = {
      encendida,
      configurada: true,
      direccion: 'https://mio.example',
      modelo: 'org/m',
      servidor: 'https://mio.example:443',
      tieneClave: false,
      avisoDeBorrado: false,
    };
  });

afterEach(() => poner(false));

it('«Tu Workflow» solo está en la lista con la salida encendida', () => {
  poner(false);
  expect(modelStore.workflowModels).toEqual([]);
  poner(true);
  const [m] = modelStore.workflowModels;
  expect(modelStore.availableModels).toContainEqual(m);
  expect(m.name).toMatch(/ · org\/m$/);
  // Ni en la página de modelos ni entre los servidores de PocketPal.
  expect(modelStore.displayModels).not.toContainEqual(m);
  expect(modelStore.remoteModels).toEqual([]);
});

it('elegirlo usa su motor, sin preguntar nada a ningún servidor', async () => {
  poner(true);
  const caps = jest.spyOn(serverStore, 'fetchRemoteModelCaps');
  await modelStore.selectModel(modelStore.workflowModels[0]);
  expect(modelStore.engine).toBeInstanceOf(MotorDelWorkflow);
  expect(modelStore.activeModel?.remoteModelId).toBe('org/m');
  expect(modelStore.activeRemoteBinding).toBeUndefined();
  expect(modelStore.lastUsedModelId).toBeUndefined();
  expect(caps).not.toHaveBeenCalled();
  await modelStore.manualReleaseContext();
  expect(modelStore.engine).toBeUndefined();
});
