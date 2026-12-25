import React, {useContext, useEffect, useState} from 'react';
import {Alert, ScrollView, View} from 'react-native';

import {observer} from 'mobx-react-lite';
import {Button, Text} from 'react-native-paper';

import type {Cambio} from '../../arka/codigo/agente';
import {codigo} from '../../arka/codigo/codigo';
import {t} from '../../locales';
import {L10nContext} from '../../utils';
import {Aviso} from '../ArkaScreen/piezas';

import {porque, useEstilosDeCodigo} from './piezas';

const MAX_LINEAS = 400;

/** Lo que cambiaría al guardar, línea a línea. */
export const Cambios: React.FC<{ocupado: boolean}> = observer(({ocupado}) => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.code;
  const estilos = useEstilosDeCodigo();
  const [cambios, setCambios] = useState<Cambio[]>([]);
  const [aviso, setAviso] = useState('');
  const {proyecto, vez} = codigo;

  useEffect(() => {
    let viva = true;
    codigo
      .diferencias()
      .then(c => viva && setCambios(c))
      .catch(e => viva && setAviso(porque(textos, e)));
    return () => {
      viva = false;
    };
  }, [vez, textos]);

  const hacer = (accion: () => Promise<unknown>) => {
    setAviso('');
    accion().catch(e => setAviso(porque(textos, e)));
  };
  const descartar = () =>
    Alert.alert(textos.discardAsk, textos.discardWhat, [
      {text: textos.cancel, style: 'cancel'},
      {
        text: textos.discard,
        style: 'destructive',
        onPress: () => hacer(codigo.descartar),
      },
    ]);

  return (
    <ScrollView style={estilos.cuerpo} contentContainerStyle={estilos.lista}>
      <Text variant="bodySmall" style={estilos.detalle}>
        {proyecto?.sinGuardar ? textos.changesIntro : textos.noChanges}
      </Text>
      <View style={estilos.botones}>
        <Button
          mode="contained"
          disabled={ocupado || !proyecto?.sinGuardar}
          onPress={() => hacer(codigo.guardar)}
          testID="codigo-guardar">
          {textos.saveChanges}
        </Button>
        <Button
          disabled={ocupado || !proyecto?.sinGuardar}
          onPress={descartar}
          testID="codigo-descartar">
          {textos.discard}
        </Button>
        <Button
          disabled={ocupado || !proyecto?.sePuedeDeshacer}
          onPress={() => hacer(codigo.deshacer)}
          testID="codigo-deshacer-cambios">
          {textos.undo}
        </Button>
      </View>
      <Aviso texto={aviso} fallo testID="codigo-cambios-aviso" />
      {cambios.map(c => (
        <View key={c.nombre}>
          <Text variant="titleSmall" style={estilos.texto}>
            {`${t(textos.did[c.que], {name: c.nombre})}  +${c.mas} −${c.menos}`}
          </Text>
          {c.texto ? (
            c.lineas.slice(0, MAX_LINEAS).map((l, i) => (
              <Text
                key={i}
                style={[
                  estilos.codigo,
                  l[0] === '+' && estilos.mas,
                  l[0] === '-' && estilos.menos,
                ]}>
                {l}
              </Text>
            ))
          ) : (
            <Text variant="bodySmall" style={estilos.detalle}>
              {textos.notText}
            </Text>
          )}
          {c.lineas.length > MAX_LINEAS ? (
            <Text variant="labelSmall" style={estilos.detalle}>
              {textos.cut}
            </Text>
          ) : null}
        </View>
      ))}
    </ScrollView>
  );
});
