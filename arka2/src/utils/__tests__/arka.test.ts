import {assistant, convertToChatMessages, user} from '../chat';
import type {MessageType} from '../types';

const fila = (
  id: string,
  author: typeof user,
  text: string,
  arka?: object,
): MessageType.Text => ({
  id,
  author,
  text,
  type: 'text',
  createdAt: 1,
  metadata: arka ? {arka} : {},
});

it('el modelo no ve las órdenes ni lo que contestó Arka', () => {
  // La más nueva primero, como en el chat.
  const mensajes = [
    fila('5', user, 'gracias'),
    fila('4', assistant, 'Alarma a las 7:00.', {id: 'r', estado: 'hecho'}),
    fila('3', user, 'pon una alarma a las 7', {}),
    fila('2', assistant, 'hola'),
    fila('1', user, 'hola'),
  ];
  expect(convertToChatMessages(mensajes)).toEqual([
    {role: 'user', content: 'hola'},
    {role: 'assistant', content: 'hola'},
    {role: 'user', content: 'gracias'},
  ]);
});
