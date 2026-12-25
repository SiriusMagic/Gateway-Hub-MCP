import React, {useContext, useEffect, useState} from 'react';
import {AppState, View} from 'react-native';

import {useNavigation, type NavigationProp} from '@react-navigation/native';
import type {ParamListBase} from '@react-navigation/native';
import {observer} from 'mobx-react-lite';
import {Card, List, Switch, Text} from 'react-native-paper';

import {
  abrirAjustesDelAsistente,
  estadoDelAsistente,
  hayAsistente,
} from '../../arka/asistente';
import {Divider} from '../../components';
import {useTheme} from '../../hooks';
import {uiStore} from '../../store';
import {L10nContext} from '../../utils';
import {ROUTES} from '../../utils/navigationConstants';
import type {PaginaDeAjustes} from '../ArkaScreen';

import {createStyles} from './styles';

const flecha = (props: object) => <List.Icon {...props} icon="chevron-right" />;

/** Ajustes › Arka: las órdenes en el chat y las páginas de Arka. */
export const ArkaSettings: React.FC = observer(() => {
  const l10n = useContext(L10nContext);
  const styles = createStyles(useTheme());
  const navigation = useNavigation<NavigationProp<ParamListBase>>();

  const [esAsistente, setEsAsistente] = useState(false);
  useEffect(() => {
    const leer = () => {
      estadoDelAsistente().then(e => e && setEsAsistente(e.elegida));
    };
    leer();
    // Se elige en una página de Android: al volver puede haber cambiado.
    const vuelve = AppState.addEventListener('change', s => {
      if (s === 'active') {
        leer();
      }
    });
    return () => vuelve.remove();
  }, []);
  const {assistant} = l10n.arka;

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
          {hayAsistente() ? (
            <>
              <List.Item
                title={assistant.row}
                description={esAsistente ? assistant.rowOn : assistant.rowOff}
                descriptionNumberOfLines={3}
                right={flecha}
                style={styles.enlace}
                testID="arka-asistente"
                onPress={async () => {
                  // Sin esa página en este teléfono, la nuestra dice dónde buscar.
                  if (!(await abrirAjustesDelAsistente())) {
                    navigation.navigate(ROUTES.ARKA, {pagina: 'asistente'});
                  }
                }}
              />
              {enlace('asistente', assistant.title, assistant.link)}
            </>
          ) : null}
          {enlace('apps', l10n.arka.apps.title, l10n.arka.apps.link)}
          {enlace('frases', l10n.arka.phrases.title, l10n.arka.phrases.link)}
          {enlace('memoria', l10n.arka.memory.title, l10n.arka.memory.link)}
          {enlace('salida', l10n.arka.exit.title, l10n.arka.exit.link)}
          {enlace('servidor', l10n.arka.server.title, l10n.arka.server.link)}
          {enlace('tareas', l10n.arka.tasks.title, l10n.arka.tasks.link)}
          {enlace(
            'seguridad',
            l10n.arka.security.title,
            l10n.arka.security.link,
          )}
          {enlace('antes', l10n.arka.before.title, l10n.arka.before.link)}
        </View>
      </Card.Content>
    </Card>
  );
});
