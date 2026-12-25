import React, {useMemo} from 'react';
import {StyleSheet, View} from 'react-native';

import {Card, Switch, Text} from 'react-native-paper';

import {useTheme} from '../../hooks';
import type {Theme} from '../../utils/types';

/** Lo que comparten las páginas de Arka. */
export const useEstilos = () => {
  const theme = useTheme();
  return useMemo(() => crear(theme), [theme]);
};

export const Tarjeta: React.FC<
  React.PropsWithChildren<{titulo?: string; testID?: string}>
> = ({titulo, testID, children}) => {
  const estilos = useEstilos();
  return (
    <Card elevation={0} style={estilos.tarjeta} testID={testID}>
      {titulo ? <Card.Title title={titulo} /> : null}
      <Card.Content style={estilos.contenido}>{children}</Card.Content>
    </Card>
  );
};

export const Interruptor: React.FC<{
  titulo: string;
  detalle?: string;
  valor: boolean;
  cambia: (v: boolean) => void;
  testID: string;
  disabled?: boolean;
}> = ({titulo, detalle, valor, cambia, testID, disabled}) => {
  const estilos = useEstilos();
  return (
    <View style={estilos.fila}>
      <View style={estilos.textos}>
        <Text variant="titleMedium" style={estilos.titulo}>
          {titulo}
        </Text>
        {detalle ? (
          <Text variant="labelSmall" style={estilos.detalle}>
            {detalle}
          </Text>
        ) : null}
      </View>
      <Switch
        testID={testID}
        accessibilityLabel={titulo}
        value={valor}
        disabled={disabled}
        onValueChange={cambia}
      />
    </View>
  );
};

/** Lo que pasó al tocar algo; el lector de pantalla lo dice. */
export const Aviso: React.FC<{
  texto?: string;
  fallo?: boolean;
  testID?: string;
}> = ({texto, fallo, testID}) => {
  const estilos = useEstilos();
  return texto ? (
    <Text
      variant="bodySmall"
      testID={testID}
      accessibilityLiveRegion="polite"
      style={fallo ? estilos.fallo : estilos.bien}>
      {texto}
    </Text>
  ) : null;
};

/** Un ejemplo que se puede seleccionar y copiar. */
export const Codigo: React.FC<{texto: string}> = ({texto}) => {
  const estilos = useEstilos();
  return (
    <Text selectable style={estilos.codigo}>
      {texto}
    </Text>
  );
};

const crear = (theme: Theme) =>
  StyleSheet.create({
    pantalla: {flex: 1, backgroundColor: theme.colors.surface},
    lista: {padding: 16, paddingBottom: 48},
    tarjeta: {
      marginVertical: 8,
      borderRadius: 12,
      backgroundColor: theme.colors.background,
    },
    contenido: {gap: 12, paddingTop: 12},
    fila: {
      flexDirection: 'row',
      justifyContent: 'space-between',
      alignItems: 'center',
    },
    textos: {flex: 1, marginRight: 16},
    titulo: {color: theme.colors.onSurface},
    detalle: {color: theme.colors.onSurfaceVariant},
    botones: {flexDirection: 'row', flexWrap: 'wrap', gap: 8},
    bien: {color: theme.colors.primary},
    fallo: {color: theme.colors.error},
    codigo: {
      fontFamily: 'monospace',
      fontSize: 12,
      padding: 12,
      borderRadius: 8,
      color: theme.colors.onSurface,
      backgroundColor: theme.colors.surfaceVariant,
    },
  });
