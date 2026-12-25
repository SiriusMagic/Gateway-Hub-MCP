import React, {useCallback, useContext, useEffect, useState} from 'react';
import {BackHandler} from 'react-native';

import {
  useIsFocused,
  useNavigation,
  useRoute,
  type NavigationProp,
  type ParamListBase,
} from '@react-navigation/native';
import {observer} from 'mobx-react-lite';
import {IconButton} from 'react-native-paper';

import {codigo} from '../../arka/codigo/codigo';
import {L10nContext} from '../../utils';

import {Inicio} from './Inicio';
import {Proyecto} from './Proyecto';

const cabecera = (texto: string, alTocar: () => void) => () => (
  <IconButton
    icon="arrow-left"
    accessibilityLabel={texto}
    testID="codigo-volver"
    onPress={alTocar}
  />
);

export const CodigoScreen: React.FC = observer(() => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.code;
  const navigation = useNavigation<NavigationProp<ParamListBase>>();
  const enfocada = useIsFocused();
  const llega = (useRoute().params as {pide?: string} | undefined)?.pide;
  const [pide, setPide] = useState('');
  const [primero, setPrimero] = useState<string>();
  const {proyecto} = codigo;
  const id = proyecto?.id;
  const nombre = proyecto?.nombre;

  const volver = useCallback(() => {
    codigo.salir();
    setPide('');
    setPrimero(undefined);
    codigo.cargar().catch(() => {});
  }, []);

  useEffect(() => {
    if (codigo.hay) {
      codigo.cargar().catch(() => {});
    }
  }, []);

  // «Hazme una página que…», dicho en el chat: llega escrito y sin enviar.
  useEffect(() => {
    if (llega) {
      volver();
      setPide(llega);
      navigation.setParams({pide: undefined});
    }
  }, [llega, navigation, volver]);

  useEffect(() => {
    navigation.setOptions({
      title: id ? nombre : textos.title,
      headerLeft: id ? cabecera(textos.back, volver) : undefined,
    });
    if (!id || !enfocada) {
      return undefined;
    }
    const atras = BackHandler.addEventListener('hardwareBackPress', () => {
      volver();
      return true;
    });
    return () => atras.remove();
  }, [navigation, id, nombre, textos, enfocada, volver]);

  if (!codigo.hay) {
    return null;
  }
  return id ? (
    <Proyecto key={id} pide={pide} ponPide={setPide} primero={primero} />
  ) : (
    <Inicio
      pide={pide}
      ponPide={setPide}
      alEntrar={que => {
        setPrimero(que);
        setPide('');
      }}
    />
  );
});
