/**
 * Jest setup file for test lifecycle hooks
 * This runs after the test environment is set up, so lifecycle hooks like afterEach are available
 */

import {mockModelStore} from '../__mocks__/stores/modelStore';
import {abrirPermiso} from '../src/net/puerta';

let cerrarRed: () => void;

beforeEach(() => {
  mockModelStore.resetGenerationSlot();
  // Las pruebas hablan con una red simulada, como si la persona hubiera pedido
  // la descarga. La puerta cerrada se prueba en src/net/__tests__.
  cerrarRed = abrirPermiso('buscar-modelos');
});

afterEach(() => cerrarRed());

afterEach(() => {
  // Clear all timers to prevent memory leaks
  jest.clearAllTimers();

  // Clear all mocks to prevent state leakage between tests
  jest.clearAllMocks();
});

afterAll(() => {
  // Restore real timers after all tests complete
  jest.useRealTimers();

  // Clear all remaining timers
  jest.clearAllTimers();
});
