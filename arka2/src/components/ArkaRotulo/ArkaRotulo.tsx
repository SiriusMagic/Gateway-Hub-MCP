import React, {useContext} from 'react';
import {StyleSheet} from 'react-native';

import {Text} from 'react-native-paper';

import {useTheme} from '../../hooks';
import {t} from '../../locales';
import {L10nContext} from '../../utils';
import {datosDeArka} from '../../utils/arka';
import type {MessageType, Theme} from '../../utils/types';

/** Quién contestó: «Arka · Reloj». */
export const ArkaNombre: React.FC<{message: MessageType.Any}> = ({message}) => {
  const l10n = useContext(L10nContext);
  const estilos = crear(useTheme());
  const arka = datosDeArka(message);
  // La fila de la persona no lleva ninguno de los dos.
  if (!arka?.estado && !arka?.id) {
    return null;
  }
  return (
    <Text variant="labelSmall" style={estilos.nombre} testID="arka-nombre">
      {arka.app ? t(l10n.arka.withApp, {app: arka.app}) : l10n.arka.name}
    </Text>
  );
};

/** Lo contestó tu Workflow, fuera del teléfono: «Tu Workflow · mi-modelo». */
export const WorkflowNombre: React.FC<{message: MessageType.Any}> = ({
  message,
}) => {
  const l10n = useContext(L10nContext);
  const estilos = crear(useTheme());
  const modelo = message.metadata?.workflow;
  return modelo ? (
    <Text variant="labelSmall" style={estilos.nombre} testID="workflow-nombre">
      {`${l10n.arka.exit.workflow} · ${modelo}`}
    </Text>
  ) : null;
};

/** Lo contestó el teléfono servidor: «Modelo de El viejo · Qwen3.5 2B». */
export const ServidorNombre: React.FC<{message: MessageType.Any}> = ({
  message,
}) => {
  const estilos = crear(useTheme());
  const quien = message.metadata?.servidor;
  return quien ? (
    <Text variant="labelSmall" style={estilos.nombre} testID="servidor-nombre">
      {quien}
    </Text>
  ) : null;
};

/** Lo que falta. Lo hecho no lleva nada: solo lo dice el texto. */
export const ArkaEstado: React.FC<{message: MessageType.Any}> = ({message}) => {
  const l10n = useContext(L10nContext);
  const estilos = crear(useTheme());
  const arka = datosDeArka(message);
  let texto: string;
  switch (arka?.estado) {
    case 'espera':
      texto = arka.app
        ? t(l10n.arka.waiting, {app: arka.app})
        : l10n.arka.waitingNoApp;
      break;
    case 'pregunta':
      texto = l10n.arka.question;
      break;
    case 'permiso':
      texto = l10n.arka.permission;
      break;
    case 'fallo':
      texto = l10n.arka.failed;
      break;
    default:
      return null;
  }
  return (
    <Text
      variant="labelSmall"
      style={arka?.estado === 'fallo' ? estilos.fallo : estilos.falta}
      testID={`arka-estado-${arka?.estado}`}>
      {texto}
    </Text>
  );
};

const crear = (theme: Theme) =>
  StyleSheet.create({
    nombre: {color: theme.colors.textSecondary, paddingBottom: 2},
    falta: {color: theme.colors.primary, paddingBottom: 4},
    fallo: {color: theme.colors.error, paddingBottom: 4},
  });
