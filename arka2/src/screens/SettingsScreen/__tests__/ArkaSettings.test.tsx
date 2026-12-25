import React from 'react';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import nativaReal from '../../../specs/NativeArkaBrain';
import {uiStore} from '../../../store';
import {ArkaSettings} from '../ArkaSettings';

jest.mock('../../../specs/NativeArkaBrain', () => ({
  __esModule: true,
  default: {mcpLocal: jest.fn(), ponerMcpLocal: jest.fn()},
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;

it('enseña y guarda «Órdenes en el chat» y «Permitir MCP local»', async () => {
  nativa.mcpLocal.mockResolvedValue(true);
  const {getByTestId} = render(<ArkaSettings />, {withNavigation: true});
  await act(async () => {});
  expect(getByTestId('arka-ordenes-switch').props.value).toBe(true);
  expect(getByTestId('arka-mcp-switch').props.value).toBe(true);

  fireEvent(getByTestId('arka-ordenes-switch'), 'valueChange', false);
  expect(uiStore.setOrdenesEnChat).toHaveBeenCalledWith(false);
  fireEvent(getByTestId('arka-mcp-switch'), 'valueChange', false);
  expect(nativa.ponerMcpLocal).toHaveBeenCalledWith(false);
  expect(getByTestId('arka-mcp-switch').props.value).toBe(false);
});
