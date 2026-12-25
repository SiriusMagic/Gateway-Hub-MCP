import React, {useContext, useState} from 'react';
import {Alert, ScrollView, View} from 'react-native';

import {pick, pickDirectory, types} from '@react-native-documents/picker';
import {observer} from 'mobx-react-lite';
import {Button, Text, TextInput} from 'react-native-paper';

import {codigo, type Ficha} from '../../arka/codigo/codigo';
import {nombreDe} from '../../arka/codigo/nombres';
import {t} from '../../locales';
import {L10nContext} from '../../utils';
import {Aviso, Tarjeta, useEstilos} from '../ArkaScreen/piezas';

import {Modelo} from './Modelo';
import {izquierda, porque} from './piezas';

/** La lista de proyectos y cómo empezar otro. */
export const Inicio: React.FC<{
  pide: string;
  ponPide: (texto: string) => void;
  /** Se abrió un proyecto; `pide`, si hay que ponerse a ello. */
  alEntrar: (pide?: string) => void;
}> = observer(({pide, ponPide, alEntrar}) => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.code;
  const estilos = useEstilos();
  const [aviso, setAviso] = useState('');
  const [ocupada, setOcupada] = useState(false);

  const hacer = async (accion: () => Promise<unknown>) => {
    setAviso('');
    setOcupada(true);
    try {
      await accion();
    } catch (e) {
      // Cerrar el selector no es un fallo.
      if ((e as {code?: string})?.code !== 'OPERATION_CANCELED') {
        setAviso(porque(textos, e));
      }
    } finally {
      setOcupada(false);
    }
  };

  const empezar = () =>
    hacer(async () => {
      await codigo.crear(nombreDe(pide) || textos.unnamed);
      alEntrar(pide);
    });
  const abrir = (id: string) =>
    hacer(async () => {
      await codigo.abrir(id);
      alEntrar();
    });
  const traerZip = () =>
    hacer(async () => {
      const [f] = await pick({type: [types.zip]});
      await codigo.importar(
        f.uri,
        false,
        (f.name ?? '').replace(/\.zip$/i, '') || textos.unnamed,
      );
      alEntrar();
    });
  const traerCarpeta = () =>
    hacer(async () => {
      const {uri} = await pickDirectory({requestLongTermAccess: false});
      const nombre = decodeURIComponent(uri).split(/[/:]/).pop();
      await codigo.importar(uri, true, nombre || textos.unnamed);
      alEntrar();
    });

  const borrar = (f: Ficha) =>
    Alert.alert(
      t(textos.deleteProject, {name: f.nombre || textos.unnamed}),
      textos.deleteProjectWhat,
      [
        {text: textos.cancel, style: 'cancel'},
        {
          text: textos.delete,
          style: 'destructive',
          onPress: () => hacer(() => codigo.borrar(f.id)),
        },
      ],
    );

  return (
    <ScrollView
      style={estilos.pantalla}
      contentContainerStyle={estilos.lista}
      keyboardShouldPersistTaps="handled">
      <Text variant="bodyMedium" style={estilos.detalle}>
        {textos.intro}
      </Text>
      <Tarjeta>
        <TextInput
          mode="outlined"
          label={textos.ask}
          value={pide}
          onChangeText={ponPide}
          maxLength={4000}
          multiline
          testID="codigo-que"
        />
        <View style={estilos.botones}>
          <Button
            mode="contained"
            disabled={ocupada || !pide.trim()}
            onPress={empezar}
            testID="codigo-empezar">
            {textos.start}
          </Button>
          <Button disabled={ocupada} onPress={traerZip} testID="codigo-zip">
            {textos.importZip}
          </Button>
          <Button
            disabled={ocupada}
            onPress={traerCarpeta}
            testID="codigo-carpeta">
            {textos.importFolder}
          </Button>
        </View>
        <Text variant="labelSmall" style={estilos.detalle}>
          {textos.importNote}
        </Text>
        <Aviso texto={aviso} fallo testID="codigo-aviso" />
      </Tarjeta>
      <Modelo />
      <Tarjeta titulo={textos.projects}>
        {codigo.proyectos.length === 0 ? (
          <Text variant="bodySmall" style={estilos.detalle}>
            {textos.none}
          </Text>
        ) : null}
        {codigo.proyectos.map(f => (
          <View key={f.id} style={estilos.fila}>
            <View style={estilos.textos}>
              <Button
                compact
                disabled={ocupada || f.danado}
                contentStyle={izquierda.boton}
                onPress={() => abrir(f.id)}
                testID={`codigo-abrir-${f.id}`}>
                {f.nombre || textos.unnamed}
              </Button>
              <Text
                variant="labelSmall"
                style={f.danado ? estilos.fallo : estilos.detalle}>
                {f.danado
                  ? textos.damaged
                  : t(textos.files, {n: String(f.archivos)}) +
                    (f.sinGuardar ? ` · ${textos.unsaved}` : '')}
              </Text>
            </View>
            <Button
              compact
              disabled={ocupada || codigo.trabajandoEn === f.id}
              accessibilityLabel={`${textos.delete}: ${f.nombre}`}
              onPress={() => borrar(f)}
              testID={`codigo-borrar-${f.id}`}>
              {textos.delete}
            </Button>
          </View>
        ))}
      </Tarjeta>
    </ScrollView>
  );
});
