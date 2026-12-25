import React from 'react';
import {Alert, PermissionsAndroid} from 'react-native';

import {act, fireEvent, render} from '../../../../jest/test-utils';
import type {Tarea} from '../../../arka/paginas';
import {l10n} from '../../../locales';
import nativaReal from '../../../specs/NativeArkaPaginas';
import {leerHora, TareasPage} from '../TareasPage';

jest.mock('../../../specs/NativeArkaPaginas', () => ({
  __esModule: true,
  default: {
    tareas: jest.fn(),
    guardarTarea: jest.fn(),
    encenderTarea: jest.fn(),
    borrarTarea: jest.fn(),
  },
}));
const nativa = nativaReal as unknown as Record<string, jest.Mock>;
const textos = l10n.en.arka.tasks;
const tarea: Tarea = {
  id: '7',
  titulo: 'Noticias',
  pregunta: 'Resume',
  hora: 8,
  minuto: 5,
  dias: [1, 5],
  encendida: true,
  ultimaVez: 1,
  respuesta: 'Hoy hace sol',
  siguiente: 2,
  alMes: 9,
};
const con = (tareas: Tarea[] = [], problema = '') =>
  JSON.stringify({tareas, problema});
const pedir = jest.spyOn(PermissionsAndroid, 'request');

beforeEach(() => {
  jest.clearAllMocks();
  pedir.mockResolvedValue('granted');
  nativa.tareas.mockResolvedValue(con());
});

it.each([
  ['8:30', {hora: 8, minuto: 30}],
  ['08.05', {hora: 8, minuto: 5}],
  ['7', {hora: 7, minuto: 0}],
  ['24:00', undefined],
  ['8:60', undefined],
  ['8:3', undefined],
  ['', undefined],
  ['ocho', undefined],
])('la hora «%s»', (texto, hora) => expect(leerHora(texto)).toEqual(hora));

it('crea una tarea y solo entonces pide las notificaciones', async () => {
  const p = render(<TareasPage />);
  await p.findByText(textos.none);
  p.getByText(textos.exitOff);
  fireEvent.press(p.getByTestId('tareas-nueva'));
  fireEvent.changeText(p.getByTestId('tareas-titulo'), 'Noticias');
  fireEvent.changeText(p.getByTestId('tareas-pregunta'), 'Resume');
  fireEvent.changeText(p.getByTestId('tareas-hora'), '99');
  await act(async () => fireEvent.press(p.getByTestId('tareas-guardar')));
  p.getByText(textos.problems.TIME);
  expect(nativa.guardarTarea).not.toHaveBeenCalled();

  fireEvent.changeText(p.getByTestId('tareas-hora'), '8:05');
  fireEvent.press(p.getByTestId('tareas-dia-5'));
  fireEvent.press(p.getByTestId('tareas-dia-1'));
  nativa.guardarTarea.mockResolvedValue(con([], 'FULL'));
  await act(async () => fireEvent.press(p.getByTestId('tareas-guardar')));
  p.getByText(textos.problems.FULL);
  expect(p.getByTestId('tareas-titulo').props.value).toBe('Noticias');
  expect(pedir).not.toHaveBeenCalled();

  pedir.mockResolvedValue('denied');
  nativa.guardarTarea.mockResolvedValue(con([tarea]));
  await act(async () => fireEvent.press(p.getByTestId('tareas-guardar')));
  expect(JSON.parse(nativa.guardarTarea.mock.lastCall![0])).toEqual({
    titulo: 'Noticias',
    pregunta: 'Resume',
    hora: 8,
    minuto: 5,
    dias: [1, 5],
  });
  p.getByText('Mon, Fri at 8:05');
  p.getByText(textos.noNotifications);
});

it('enseña la respuesta, edita, apaga y borra tras preguntar', async () => {
  nativa.tareas.mockResolvedValue(con([tarea]));
  const p = render(<TareasPage />);
  await p.findByText('Hoy hace sol');
  nativa.encenderTarea.mockResolvedValue(con([{...tarea, encendida: false}]));
  await act(async () =>
    fireEvent(p.getByTestId('tarea-switch-7'), 'valueChange', false),
  );
  expect(nativa.encenderTarea).toHaveBeenCalledWith('7', false);

  fireEvent.press(p.getByTestId('tarea-editar-7'));
  expect(p.getByTestId('tareas-hora').props.value).toBe('8:05');
  nativa.guardarTarea.mockResolvedValue(con([tarea]));
  await act(async () => fireEvent.press(p.getByTestId('tareas-guardar')));
  expect(JSON.parse(nativa.guardarTarea.mock.lastCall![0]).id).toBe('7');

  const alerta = jest.spyOn(Alert, 'alert').mockImplementation(() => {});
  fireEvent.press(p.getByTestId('tarea-borrar-7'));
  expect(nativa.borrarTarea).not.toHaveBeenCalled();
  nativa.borrarTarea.mockResolvedValue(con());
  await act(async () => alerta.mock.calls[0][2]![1].onPress!());
  expect(nativa.borrarTarea).toHaveBeenCalledWith('7');
  p.getByText(textos.none);
});
