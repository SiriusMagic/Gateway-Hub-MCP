import React, {useContext, useState} from 'react';
import {Alert, ScrollView, View} from 'react-native';

import Clipboard from '@react-native-clipboard/clipboard';
import {saveDocuments} from '@react-native-documents/picker';
import {observer} from 'mobx-react-lite';
import {Button, Text, TextInput} from 'react-native-paper';
import Share from 'react-native-share';

import {codigo} from '../../arka/codigo/codigo';
import {t} from '../../locales';
import {formatBytes, L10nContext} from '../../utils';
import {Aviso} from '../ArkaScreen/piezas';

import {izquierda, porque, useEstilosDeCodigo} from './piezas';

/** Un `Text` más largo que esto tarda en pintarse. */
const MAX_A_LA_VISTA = 40_000;

export const Archivos: React.FC<{ocupado: boolean}> = observer(({ocupado}) => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.code;
  const estilos = useEstilosDeCodigo();
  const [visto, setVisto] = useState<{nombre: string; texto: string}>();
  const [nombre, setNombre] = useState<string>();
  const [aviso, setAviso] = useState<{texto: string; fallo?: boolean}>();
  const {proyecto} = codigo;
  if (!proyecto) {
    return null;
  }

  const hacer = async (accion: () => Promise<unknown>) => {
    setAviso(undefined);
    try {
      await accion();
    } catch (e) {
      if ((e as {code?: string})?.code !== 'OPERATION_CANCELED') {
        setAviso({texto: porque(textos, e), fallo: true});
      }
    }
  };
  const ver = (n: string) =>
    hacer(async () => setVisto({nombre: n, texto: await codigo.leer(n)}));
  const borrar = (n: string) =>
    Alert.alert(t(textos.deleteFile, {name: n}), textos.deleteFileWhat, [
      {text: textos.cancel, style: 'cancel'},
      {
        text: textos.delete,
        style: 'destructive',
        onPress: () =>
          hacer(async () => {
            await codigo.quitar(n);
            setVisto(undefined);
          }),
      },
    ]);
  const guardarZip = () =>
    hacer(async () => {
      const ruta = await codigo.exportar();
      const [r] = await saveDocuments({
        sourceUris: [`file://${encodeURI(ruta)}`],
        fileName: ruta.split('/').pop(),
        mimeType: 'application/zip',
      });
      if (r.error) {
        throw new Error(r.error);
      }
      setAviso({texto: textos.zipSaved});
    });
  const compartir = () =>
    hacer(async () => {
      const ruta = await codigo.exportar();
      await Share.open({
        url: `file://${encodeURI(ruta)}`,
        type: 'application/zip',
        failOnCancel: false,
      });
    });

  if (visto) {
    return (
      <ScrollView
        style={estilos.cuerpo}
        contentContainerStyle={estilos.lista}
        testID="codigo-archivo">
        <Text variant="titleSmall" style={estilos.texto}>
          {visto.nombre}
        </Text>
        <View style={estilos.botones}>
          <Button
            compact
            onPress={() => setVisto(undefined)}
            testID="codigo-cerrar-archivo">
            {textos.tabs.files}
          </Button>
          <Button compact onPress={() => Clipboard.setString(visto.texto)}>
            {textos.copy}
          </Button>
          <Button
            compact
            disabled={ocupado}
            onPress={() => borrar(visto.nombre)}
            testID="codigo-borrar-archivo">
            {textos.delete}
          </Button>
        </View>
        {visto.texto.length > MAX_A_LA_VISTA ? (
          <Text variant="labelSmall" style={estilos.detalle}>
            {textos.cut}
          </Text>
        ) : null}
        <Text selectable style={estilos.codigo}>
          {visto.texto.slice(0, MAX_A_LA_VISTA)}
        </Text>
      </ScrollView>
    );
  }

  return (
    <ScrollView
      style={estilos.cuerpo}
      contentContainerStyle={estilos.lista}
      keyboardShouldPersistTaps="handled">
      {proyecto.archivos.length === 0 ? (
        <Text style={estilos.detalle}>{textos.none}</Text>
      ) : null}
      {proyecto.archivos.map(a => (
        <View key={a.nombre} style={estilos.fila}>
          <Button
            compact
            style={estilos.crece}
            contentStyle={izquierda.boton}
            onPress={() => ver(a.nombre)}
            testID={`codigo-ver-${a.nombre}`}>
            {a.nombre}
          </Button>
          <Text variant="labelSmall" style={estilos.detalle}>
            {formatBytes(a.bytes, 1)}
          </Text>
        </View>
      ))}
      <View style={estilos.botones}>
        <Button
          mode="contained-tonal"
          disabled={!proyecto.archivos.length}
          onPress={guardarZip}
          testID="codigo-guardar-zip">
          {textos.saveZip}
        </Button>
        <Button
          disabled={!proyecto.archivos.length}
          onPress={compartir}
          testID="codigo-compartir">
          {textos.shareZip}
        </Button>
        <Button
          onPress={() => setNombre(proyecto.nombre)}
          testID="codigo-renombrar">
          {textos.rename}
        </Button>
      </View>
      {nombre !== undefined ? (
        <View style={estilos.fila}>
          <TextInput
            mode="outlined"
            dense
            style={estilos.crece}
            accessibilityLabel={textos.rename}
            value={nombre}
            onChangeText={setNombre}
            maxLength={60}
            testID="codigo-nombre"
          />
          <Button
            disabled={!nombre.trim()}
            onPress={() =>
              hacer(async () => {
                await codigo.renombrar(nombre);
                setNombre(undefined);
              })
            }
            testID="codigo-guardar-nombre">
            {textos.save}
          </Button>
        </View>
      ) : null}
      <Aviso
        texto={aviso?.texto}
        fallo={aviso?.fallo}
        testID="codigo-archivos-aviso"
      />
    </ScrollView>
  );
});
