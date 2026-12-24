import React from 'react';

import {derivedTextMessage} from '../../../../jest/fixtures';
import {render} from '../../../../jest/test-utils';
import {l10n} from '../../../locales';
import {assistant} from '../../../utils/chat';
import type {EstadoDeOrden} from '../../../utils/arka';
import {Message} from '../../Message/Message';

const pinta = (arka?: {app?: string; estado?: EstadoDeOrden}) =>
  render(
    <Message
      messageWidth={440}
      roundBorder
      showAvatar
      showName={false}
      showStatus
      message={{
        ...derivedTextMessage,
        author: assistant,
        text: 'texto',
        metadata: {copyable: true, ...(arka ? {arka} : {})},
      }}
    />,
  );

describe('quién contestó y cómo quedó', () => {
  it('lo hecho solo lleva el nombre', () => {
    const {getByTestId, queryByTestId} = pinta({app: 'Reloj', estado: 'hecho'});
    expect(getByTestId('arka-nombre')).toHaveTextContent('Arka · Reloj');
    expect(queryByTestId(/^arka-estado/)).toBeNull();
  });

  it('lo que espera dice que falta y dónde', () => {
    const {getByTestId} = pinta({app: 'Calendario', estado: 'espera'});
    expect(getByTestId('arka-estado-espera')).toHaveTextContent(
      'Not done yet: confirm it in Calendario.',
    );
    expect(l10n.es.arka.waiting).toBe(
      'Todavía no está hecho: falta que lo confirmes en {{app}}.',
    );
  });

  it.each(['espera', 'pregunta', 'permiso', 'fallo'] as const)(
    '%s nunca se ve como hecho',
    estado => {
      const {getByTestId} = pinta({app: '', estado});
      expect(getByTestId('arka-nombre')).toHaveTextContent('Arka');
      expect(getByTestId(`arka-estado-${estado}`)).toBeTruthy();
    },
  );

  it('una respuesta del modelo no lleva nada de Arka', () => {
    const {queryByTestId} = pinta();
    expect(queryByTestId('arka-nombre')).toBeNull();
    expect(queryByTestId(/^arka-estado/)).toBeNull();
  });
});
