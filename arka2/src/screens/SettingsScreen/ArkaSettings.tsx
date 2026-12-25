import React, {useContext, useEffect, useState} from 'react';
import {View} from 'react-native';

import {useNavigation, type NavigationProp} from '@react-navigation/native';
import type {ParamListBase} from '@react-navigation/native';
import {observer} from 'mobx-react-lite';
import {Card, List, Switch, Text} from 'react-native-paper';

import {mcpLocal, ponerMcpLocal} from '../../arka/ordenes';
import {Divider} from '../../components';
import {useTheme} from '../../hooks';
import {uiStore} from '../../store';
import {L10nContext} from '../../utils';
import {ROUTES} from '../../utils/navigationConstants';
import type {PaginaDeAjustes} from '../ArkaScreen';

import {createStyles} from './styles';

const flecha = (props: object) => <List.Icon {...props} icon="chevron-right" />;

/** Ajustes › Arka: las órdenes en el chat y «Permitir MCP local». */
export const ArkaSettings: React.FC = observer(() => {
  const l10n = useContext(L10nContext);
  const styles = createStyles(useTheme());
  const navigation = useNavigation<NavigationProp<ParamListBase>>();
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

  const enlace = (pagina: PaginaDeAjustes, titulo: string, detalle: string) => (
    <List.Item
      title={titulo}
      description={detalle}
      descriptionNumberOfLines={3}
      right={flecha}
      style={styles.enlace}
      testID={`arka-abrir-${pagina}`}
      onPress={() => navigation.navigate(ROUTES.ARKA, {pagina})}
    />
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
          <Divider />
          {enlace('salida', l10n.arka.exit.title, l10n.arka.exit.link)}
        </View>
      </Card.Content>
    </Card>
  );
});
