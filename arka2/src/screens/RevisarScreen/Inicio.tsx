import React, {useContext, useState} from 'react';
import {FlatList, View} from 'react-native';

import {pick, types} from '@react-native-documents/picker';
import {observer} from 'mobx-react-lite';
import {Button, Searchbar, Text} from 'react-native-paper';

import {revisar, type AppInstalada} from '../../arka/revisar';
import {L10nContext} from '../../utils';
import {Aviso, Tarjeta, useEstilos} from '../ArkaScreen/piezas';

const llano = (t: string) =>
  t
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase();

/** Elegir qué revisar, y quién manda en el teléfono ahora mismo. */
export const Inicio: React.FC<{
  mirar: (accion: () => Promise<unknown>) => void;
  aviso: string;
}> = observer(({mirar, aviso}) => {
  const textos = useContext(L10nContext).arka.inspect;
  const estilos = useEstilos();
  const [busca, setBusca] = useState('');

  const elegir = () =>
    mirar(async () => {
      // XAPK, APKS y APKM no tienen un tipo que Android conozca.
      const [f] = await pick({type: [types.allFiles]});
      await revisar.archivo(f.uri);
    });
  const instalada = (a: AppInstalada) =>
    mirar(() => revisar.instalada(a.paquete));

  const q = llano(busca.trim());
  const apps = (revisar.apps ?? []).filter(
    a => !q || llano(a.nombre).includes(q) || a.paquete.includes(q),
  );

  const arriba = (
    <View>
      <Text variant="bodyMedium" style={estilos.detalle}>
        {textos.intro}
      </Text>
      <Tarjeta titulo={textos.file}>
        <Text variant="bodySmall" style={estilos.detalle}>
          {textos.fileWhat}
        </Text>
        <View style={estilos.botones}>
          <Button mode="contained" onPress={elegir} testID="revisar-elegir">
            {textos.pick}
          </Button>
        </View>
        <Aviso texto={aviso} fallo testID="revisar-aviso" />
      </Tarjeta>
      <Tarjeta titulo={textos.now} testID="revisar-ahora">
        <Text variant="bodySmall" style={estilos.detalle}>
          {textos.nowWhat}
        </Text>
        {(revisar.papeles ?? []).map(p => (
          <View key={p.id}>
            <Text variant="labelMedium" style={estilos.detalle}>
              {p.papel}
            </Text>
            {!p.sabe || !p.apps.length ? (
              <Text style={estilos.titulo}>
                {p.sabe ? textos.nobody : textos.unknown}
              </Text>
            ) : null}
            {p.apps.map(a => (
              <View key={a.paquete} style={estilos.fila}>
                <Text style={[estilos.textos, estilos.titulo]}>{a.nombre}</Text>
                <Button
                  compact
                  accessibilityLabel={`${textos.look}: ${a.nombre}`}
                  onPress={() => instalada(a)}
                  testID={`revisar-${p.id}-${a.paquete}`}>
                  {textos.look}
                </Button>
              </View>
            ))}
          </View>
        ))}
      </Tarjeta>
      <Tarjeta titulo={textos.installed}>
        <Text variant="bodySmall" style={estilos.detalle}>
          {textos.installedWhat}
        </Text>
        <Searchbar
          placeholder={textos.search}
          value={busca}
          onChangeText={setBusca}
          testID="revisar-buscar"
        />
        {revisar.apps && !apps.length ? (
          <Text style={estilos.detalle}>{textos.none}</Text>
        ) : null}
      </Tarjeta>
    </View>
  );

  return (
    <FlatList
      style={estilos.pantalla}
      contentContainerStyle={estilos.lista}
      keyboardShouldPersistTaps="handled"
      ListHeaderComponent={arriba}
      data={apps}
      keyExtractor={a => a.paquete}
      renderItem={({item}) => (
        <View style={estilos.fila}>
          <View style={estilos.textos}>
            <Text style={estilos.titulo}>{item.nombre}</Text>
            <Text variant="labelSmall" style={estilos.detalle}>
              {item.paquete}
            </Text>
          </View>
          <Button
            compact
            accessibilityLabel={`${textos.look}: ${item.nombre}`}
            onPress={() => instalada(item)}
            testID={`revisar-app-${item.paquete}`}>
            {textos.look}
          </Button>
        </View>
      )}
    />
  );
});
