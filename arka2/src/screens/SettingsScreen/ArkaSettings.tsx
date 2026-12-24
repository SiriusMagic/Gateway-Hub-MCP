import React, {useContext, useEffect, useState} from 'react';
import {View} from 'react-native';

import {observer} from 'mobx-react-lite';
import {Card, Switch, Text} from 'react-native-paper';

import {mcpLocal, ponerMcpLocal} from '../../arka/ordenes';
import {Divider} from '../../components';
import {useTheme} from '../../hooks';
import {uiStore} from '../../store';
import {L10nContext} from '../../utils';

import {createStyles} from './styles';

/** Ajustes › Arka: las órdenes en el chat y «Permitir MCP local». */
export const ArkaSettings: React.FC = observer(() => {
  const l10n = useContext(L10nContext);
  const styles = createStyles(useTheme());
  const [mcp, setMcp] = useState(false);

  useEffect(() => {
    let vivo = true;
    mcpLocal()
      .then(v => vivo && setMcp(v))
      .catch(e => console.warn('[arka] ajuste de MCP:', e));
    return () => {
      vivo = false;
    };
  }, []);

  const fila = (
    titulo: string,
    detalle: string,
    valor: boolean,
    cambia: (v: boolean) => void,
    testID: string,
  ) => (
    <View style={styles.switchContainer}>
      <View style={styles.textContainer}>
        <Text variant="titleMedium" style={styles.textLabel}>
          {titulo}
        </Text>
        <Text variant="labelSmall" style={styles.textDescription}>
          {detalle}
        </Text>
      </View>
      <Switch
        testID={testID}
        accessibilityLabel={titulo}
        value={valor}
        onValueChange={cambia}
      />
    </View>
  );

  return (
    <Card elevation={0} style={styles.card}>
      <Card.Title title={l10n.arka.settingsTitle} />
      <Card.Content>
        <View style={styles.settingItemContainer}>
          {fila(
            l10n.arka.chatOrders,
            l10n.arka.chatOrdersDescription,
            uiStore.ordenesEnChat,
            v => uiStore.setOrdenesEnChat(v),
            'arka-ordenes-switch',
          )}
          <Divider />
          {fila(
            l10n.arka.localMcp,
            l10n.arka.localMcpDescription,
            mcp,
            v => {
              setMcp(v);
              ponerMcpLocal(v);
            },
            'arka-mcp-switch',
          )}
        </View>
      </Card.Content>
    </Card>
  );
});
