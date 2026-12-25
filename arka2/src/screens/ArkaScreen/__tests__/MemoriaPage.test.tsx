import React from 'react';
import {Alert} from 'react-native';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import {l10n} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaPaginas';
import {MemoriaPage} from '../MemoriaPage';

jest.mock('../../../specs/NativeArkaPaginas', () => ({
  __esModule: true,
  default: {
    memoria: jest.fn(),
    encenderMemoria: jest.fn(),
    guardarRecuerdo: jest.fn(),
    olvidarRecuerdo: jest.fn(),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.memory;
const con = (datos: Array<[string, string]>, mas = {}) =>
  JSON.stringify({
    encendida: true,
    problema: '',
    datos: datos.map(([id, texto]) => ({id, texto})),
    ...mas,
  });

beforeEach(() => {
  jest.clearAllMocks();
  nativa.memoria.mockResolvedValue(con([['1', 'Soy zurdo']]));
});

it('añade, corrige, apaga y olvida', async () => {
  const p = render(<MemoriaPage />);
  await p.findByText('Soy zurdo');

  nativa.guardarRecuerdo.mockResolvedValue(
    con([
      ['2', 'Vivo en Quito'],
      ['1', 'Soy zurdo'],
    ]),
  );
  fireEvent.changeText(p.getByTestId('memoria-nuevo'), 'Vivo en Quito');
  await act(async () => fireEvent.press(p.getByTestId('memoria-guardar')));
  expect(nativa.guardarRecuerdo).toHaveBeenLastCalledWith('', 'Vivo en Quito');
  expect(p.getByTestId('memoria-nuevo').props.value).toBe('');

  fireEvent.press(p.getByTestId('memoria-editar-1'));
  fireEvent.changeText(p.getByTestId('memoria-editado'), 'Soy diestro');
  await act(async () =>
    fireEvent.press(p.getByTestId('memoria-guardar-editado')),
  );
  expect(nativa.guardarRecuerdo).toHaveBeenLastCalledWith('1', 'Soy diestro');

  nativa.olvidarRecuerdo.mockResolvedValue(con([]));
  await act(async () => fireEvent.press(p.getByTestId('memoria-olvidar-2')));
  expect(nativa.olvidarRecuerdo).toHaveBeenLastCalledWith('2');
  p.getByText(textos.none);

  nativa.encenderMemoria.mockResolvedValue(con([], {encendida: false}));
  await act(async () =>
    fireEvent(p.getByTestId('memoria-switch'), 'valueChange', false),
  );
  expect(p.getByTestId('memoria-switch').props.value).toBe(false);
});

it('olvidar todo pregunta antes', async () => {
  const alerta = jest.spyOn(Alert, 'alert').mockImplementation(() => {});
  nativa.olvidarRecuerdo.mockResolvedValue(con([]));
  const p = render(<MemoriaPage />);
  fireEvent.press(await p.findByTestId('memoria-olvidar-todo'));
  expect(nativa.olvidarRecuerdo).not.toHaveBeenCalled();
  await act(async () => alerta.mock.calls[0][2]![1].onPress!());
  expect(nativa.olvidarRecuerdo).toHaveBeenCalledWith('');
});

it('dice por qué no se guardó y no borra lo escrito', async () => {
  const p = render(<MemoriaPage />);
  await p.findByText('Soy zurdo');
  nativa.guardarRecuerdo.mockResolvedValue(
    con([['1', 'Soy zurdo']], {problema: 'YA_ESTA'}),
  );
  fireEvent.changeText(p.getByTestId('memoria-nuevo'), 'soy zurdo');
  await act(async () => fireEvent.press(p.getByTestId('memoria-guardar')));
  p.getByText(textos.problems.YA_ESTA);
  expect(p.getByTestId('memoria-nuevo').props.value).toBe('soy zurdo');
  nativa.guardarRecuerdo.mockRejectedValue(new Error('no'));
  await act(async () => fireEvent.press(p.getByTestId('memoria-guardar')));
  p.getByText(textos.readFailed);
});
