import React, {useCallback, useContext, useEffect, useState} from 'react';
import {BackHandler, View} from 'react-native';

import {
  useIsFocused,
  useNavigation,
  useRoute,
  type NavigationProp,
  type ParamListBase,
} from '@react-navigation/native';
import {observer} from 'mobx-react-lite';
import {ActivityIndicator, Button, IconButton, Text} from 'react-native-paper';

import {motivoDe, revisar} from '../../arka/revisar';
import {L10nContext} from '../../utils';
import {Tarjeta, useEstilos} from '../ArkaScreen/piezas';

import {Inicio} from './Inicio';
import {Resultado} from './Resultado';

const cabecera = (texto: string, alTocar: () => void) => () => (
  <IconButton
    icon="arrow-left"
    accessibilityLabel={texto}
    testID="revisar-volver"
    onPress={alTocar}
  />
);

/** Qué puede hacer una app, del teléfono o de un archivo. Solo mira. */
export const RevisarScreen: React.FC = observer(() => {
  const textos = useContext(L10nContext).arka.inspect;
  const estilos = useEstilos();
  const navigation = useNavigation<NavigationProp<ParamListBase>>();
  const enfocada = useIsFocused();
  const dicho = (useRoute().params as {dicho?: string} | undefined)?.dicho;
  const [aviso, setAviso] = useState('');
  const dentro = !!revisar.revision || revisar.mirando;

  const volver = useCallback(() => revisar.salir(), []);

  const mirar = useCallback(
    async (accion: () => Promise<unknown>) => {
      setAviso('');
      try {
        await accion();
      } catch (e) {
        const motivo = motivoDe(e);
        // Cerrar el selector no es un fallo.
        if (motivo !== 'OPERATION_CANCELED') {
          setAviso(
            textos.why[motivo as keyof typeof textos.why] ?? textos.why.FALLO,
          );
        }
      }
    },
    [textos],
  );

  // Cada vez que se entra: puede haber apps nuevas o haber cambiado quién manda.
  useEffect(() => {
    if (enfocada && revisar.hay) {
      revisar.cargar().catch(() => {});
    }
  }, [enfocada]);

  // «Qué puede hacer la app…», dicho en el chat.
  useEffect(() => {
    if (dicho && revisar.hay) {
      navigation.setParams({dicho: undefined});
      revisar.salir();
      mirar(async () => {
        const paquete = await revisar.busca(dicho);
        if (paquete) {
          await revisar.instalada(paquete);
        } else {
          setAviso(textos.notFound);
        }
      });
    }
  }, [dicho, navigation, mirar, textos]);

  useEffect(() => {
    navigation.setOptions({
      title: textos.title,
      headerLeft: dentro ? cabecera(textos.back, volver) : undefined,
    });
    if (!dentro || !enfocada) {
      return undefined;
    }
    const atras = BackHandler.addEventListener('hardwareBackPress', () => {
      volver();
      return true;
    });
    return () => atras.remove();
  }, [navigation, dentro, enfocada, textos, volver]);

  if (!revisar.hay) {
    return null;
  }
  if (revisar.mirando) {
    return (
      <View style={[estilos.pantalla, estilos.lista]}>
        <Tarjeta testID="revisar-mirando">
          <ActivityIndicator />
          <Text style={estilos.titulo} accessibilityLiveRegion="polite">
            {textos.looking}
          </Text>
          <Button onPress={volver} testID="revisar-parar">
            {textos.stop}
          </Button>
        </Tarjeta>
      </View>
    );
  }
  return revisar.revision ? (
    <Resultado key={revisar.revision.id} r={revisar.revision} />
  ) : (
    <Inicio mirar={mirar} aviso={aviso} />
  );
});
