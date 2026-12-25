import React, {useContext, useEffect, useState} from 'react';
import {Alert, View} from 'react-native';

import {observer} from 'mobx-react-lite';
import {Button, Text} from 'react-native-paper';

import {migracionStore, ocupan, type Sobra} from '../../arka/migracion';
import {t} from '../../locales';
import {L10nContext} from '../../utils';
import {formatBytes} from '../../utils/formatters';

import {Aviso, Tarjeta, useEstilos} from './piezas';

const nombres = (lista: Array<{nombre: string}>) =>
  lista.map(f => f.nombre).join(', ');

/** «Ajustes › Arka › De tu Arka anterior»: qué se trajo y qué sigue ocupando. */
export const AntesPage: React.FC = observer(() => {
  const textos = useContext(L10nContext).arka.before;
  const estilos = useEstilos();
  const {estado, trabajando} = migracionStore;
  const [fallo, setFallo] = useState(false);

  const hacer = async (accion: Promise<void>) => {
    try {
      await accion;
      setFallo(false);
    } catch {
      setFallo(true);
    }
  };

  useEffect(() => {
    hacer(migracionStore.cargar());
  }, []);

  const borrar = (s: Sobra) =>
    Alert.alert(
      t(textos.deleteAsk, {name: s.nombre}),
      t(textos.deleteWhat, {size: formatBytes(s.bytes)}),
      [
        {text: textos.cancel, style: 'cancel'},
        {
          text: textos.delete,
          style: 'destructive',
          onPress: () => hacer(migracionStore.borrar(s.id)),
        },
      ],
    );

  const borrarChats = () =>
    Alert.alert(
      textos.oldFileAsk,
      [
        t(textos.chats, {n: String(chats)}),
        danados ? t(textos.oldFileDamaged, {n: String(danados)}) : '',
        textos.oldFileWhat,
      ]
        .filter(Boolean)
        .join('\n\n'),
      [
        {text: textos.cancel, style: 'cancel'},
        {
          text: textos.delete,
          style: 'destructive',
          onPress: () => hacer(migracionStore.borrarChats()),
        },
      ],
    );

  if (!estado) {
    return <Aviso fallo texto={fallo ? textos.failed : undefined} />;
  }
  const {chats, danados, traidos, pendientes, sobran, enlazados, antiguo} =
    estado;
  const nada =
    !chats &&
    !danados &&
    !antiguo &&
    ![traidos, pendientes, sobran, enlazados].some(l => l.length);

  return (
    <>
      <Text style={estilos.detalle}>
        {nada ? textos.nothing : textos.intro}
      </Text>
      <Aviso fallo texto={fallo ? textos.failed : undefined} />
      {trabajando ? (
        <Aviso texto={t(textos.working, {name: trabajando})} />
      ) : null}
      {chats || danados || traidos.length || pendientes.length ? (
        <Tarjeta testID="antes-traido">
          {chats ? <Text>{t(textos.chats, {n: String(chats)})}</Text> : null}
          {danados ? (
            <Text>{t(textos.damaged, {n: String(danados)})}</Text>
          ) : null}
          {traidos.length ? (
            <Text>{t(textos.models, {names: traidos.join(', ')})}</Text>
          ) : null}
          {pendientes.length && !trabajando ? (
            <>
              <Text>{t(textos.pending, {names: nombres(pendientes)})}</Text>
              <View style={estilos.botones}>
                <Button
                  mode="outlined"
                  onPress={() => hacer(migracionStore.traerModelos())}
                  testID="antes-traer">
                  {textos.now}
                </Button>
              </View>
            </>
          ) : null}
        </Tarjeta>
      ) : null}
      {antiguo ? (
        <Tarjeta testID="antes-chats">
          <Text>{t(textos.oldFile, {size: formatBytes(antiguo)})}</Text>
          <View style={estilos.botones}>
            <Button compact onPress={borrarChats} testID="antes-borrar-chats">
              {textos.oldFileDelete}
            </Button>
          </View>
        </Tarjeta>
      ) : null}
      {sobran.length ? (
        <Tarjeta titulo={textos.leftTitle} testID="antes-sobran">
          <Text style={estilos.detalle}>
            {t(textos.leftIntro, {size: ocupan(sobran)})}
          </Text>
          {sobran.map(s => (
            <View key={s.id}>
              <Text>{`${s.nombre} · ${formatBytes(s.bytes)}`}</Text>
              <Text variant="bodySmall" style={estilos.detalle}>
                {textos.why[s.porque]}
              </Text>
              <View style={estilos.botones}>
                {s.porque === 'DANADO' || s.porque === 'NO_SE_LEE' ? (
                  <Button
                    compact
                    disabled={!!trabajando}
                    accessibilityLabel={`${textos.retry}: ${s.nombre}`}
                    onPress={() => hacer(migracionStore.reintentar(s.id))}
                    testID={`antes-reintentar-${s.id}`}>
                    {textos.retry}
                  </Button>
                ) : null}
                <Button
                  compact
                  disabled={!!trabajando}
                  accessibilityLabel={`${textos.delete}: ${s.nombre}`}
                  onPress={() => borrar(s)}
                  testID={`antes-borrar-${s.id}`}>
                  {textos.delete}
                </Button>
              </View>
            </View>
          ))}
        </Tarjeta>
      ) : null}
      {enlazados.length ? (
        <Tarjeta titulo={textos.linkedTitle}>
          <Text style={estilos.detalle}>{textos.linked}</Text>
          {enlazados.map((e, i) => (
            <Text key={i}>{`${e.nombre} · ${formatBytes(e.bytes)}`}</Text>
          ))}
        </Tarjeta>
      ) : null}
    </>
  );
});
