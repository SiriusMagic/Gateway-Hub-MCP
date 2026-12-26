import React, {
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
} from 'react';
import {Alert, PermissionsAndroid, View} from 'react-native';

import {
  useNavigation,
  useRoute,
  type NavigationProp,
  type ParamListBase,
} from '@react-navigation/native';
import {observer} from 'mobx-react-lite';
import {Button, Text} from 'react-native-paper';

import {
  contestaElServidor,
  dejarServidor,
  usarServidor,
} from '../../arka/quienContesta';
import {
  falloDelServidor,
  motivoDelServidor,
  servidorStore,
} from '../../arka/servidor';
import {t} from '../../locales';
import nativa from '../../specs/NativeArkaServidor';
import {modelStore} from '../../store';
import {L10nContext} from '../../utils';

import {Aviso, Tarjeta, useEstilos} from './piezas';

type Dicho = {texto: string; fallo?: boolean} | undefined;

/** «Ajustes › Arka › Teléfono servidor». */
export const ServidorPage: React.FC = observer(() => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.server;
  const estilos = useEstilos();
  const navigation = useNavigation<NavigationProp<ParamListBase>>();
  const hacerAhora = (
    useRoute().params as {hacer?: 'usar' | 'dejar'} | undefined
  )?.hacer;
  const {estado} = servidorStore;
  const [aviso, setAviso] = useState<Dicho>();
  const [ocupada, setOcupada] = useState(false);
  const viva = useRef(true);

  useEffect(() => {
    viva.current = true;
    servidorStore.cargar().catch(() => {});
    const oye = nativa?.onEspera(() => setAviso({texto: textos.waiting}));
    return () => {
      viva.current = false;
      oye?.remove();
    };
  }, [textos]);

  /** Una cosa cada vez, y siempre se dice cómo quedó. */
  const hacer = useCallback(
    async (accion: () => Promise<Dicho>) => {
      setOcupada(true);
      setAviso({texto: textos.connecting});
      let dicho: Dicho;
      try {
        dicho = await accion();
      } catch (e) {
        const motivo = motivoDelServidor(e);
        // «Cancelar» mientras se esperaba a entrar en la red.
        dicho =
          motivo === 'CUT'
            ? undefined
            : {texto: falloDelServidor(motivo, l10n), fallo: true};
      }
      await servidorStore.cargar().catch(() => {});
      if (viva.current) {
        setAviso(dicho);
        setOcupada(false);
      }
    },
    [l10n, textos],
  );

  const usar = useCallback(
    () =>
      hacer(async () => {
        await usarServidor();
        return {
          texto: t(textos.using, {name: servidorStore.estado.modelo}),
        };
      }),
    [hacer, textos],
  );

  const dejar = useCallback(
    () =>
      hacer(async () => {
        try {
          const modelo = await dejarServidor();
          return {
            texto: modelo
              ? t(textos.notUsing, {name: modelo.name})
              : textos.noLocal,
          };
        } catch {
          return {texto: textos.localFailed, fallo: true};
        }
      }),
    [hacer, textos],
  );

  // «Usa el teléfono servidor», dicho en el chat: se hace una vez.
  useEffect(() => {
    if (!hacerAhora) {
      return;
    }
    navigation.setParams({hacer: undefined});
    if (hacerAhora === 'usar') {
      usar();
    } else {
      dejar();
    }
  }, [hacerAhora, navigation, usar, dejar]);

  if (!nativa) {
    return null;
  }
  const n = nativa;

  const emparejar = (motivo: string): Dicho =>
    motivo === 'CANCEL' || motivo === 'CUT'
      ? undefined
      : motivo
        ? {texto: falloDelServidor(motivo, l10n), fallo: true}
        : {texto: textos.ready};

  const escanear = () =>
    hacer(async () => {
      const permiso = await PermissionsAndroid.request(
        PermissionsAndroid.PERMISSIONS.CAMERA,
      );
      if (permiso !== PermissionsAndroid.RESULTS.GRANTED) {
        return {texto: textos.cameraDenied, fallo: true};
      }
      return emparejar(
        await n.escanear({
          titulo: textos.scanTitle,
          detalle: textos.scanDetail,
          otro: textos.scanOther,
          aceptar: textos.accept,
          cancelar: textos.cancel,
        }),
      );
    });

  const pegar = () =>
    hacer(async () =>
      emparejar(
        await n.pegar({
          titulo: textos.pasteTitle,
          detalle: textos.pasteDetail,
          otro: textos.scanOther,
          aceptar: textos.accept,
          cancelar: textos.cancel,
        }),
      ),
    );

  const comprobar = () =>
    hacer(async () => {
      await servidorStore.mirar();
      return {texto: textos.itIsThere};
    });

  const olvidar = () =>
    Alert.alert(t(textos.forgetAsk, {name: estado.nombre}), textos.forgetWhat, [
      {text: textos.cancel, style: 'cancel'},
      {
        text: textos.forget,
        style: 'destructive',
        onPress: () =>
          hacer(async () => {
            if (contestaElServidor()) {
              await modelStore.manualReleaseContext();
            }
            await n.olvidar();
            return {texto: textos.forgotten};
          }),
      },
    ]);

  return (
    <>
      <Tarjeta>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {textos.intro}
        </Text>
        {estado.emparejado ? (
          <>
            <Text variant="titleMedium" style={estilos.titulo}>
              {t(textos.paired, {name: estado.nombre})}
            </Text>
            <Text variant="bodyMedium" style={estilos.detalle}>
              {t(textos.model, {name: estado.modelo})}
            </Text>
            <View style={estilos.botones}>
              {contestaElServidor() ? (
                <Button
                  mode="contained"
                  onPress={dejar}
                  disabled={ocupada}
                  testID="servidor-dejar">
                  {textos.stop}
                </Button>
              ) : (
                <Button
                  mode="contained"
                  onPress={usar}
                  disabled={ocupada}
                  testID="servidor-usar">
                  {textos.use}
                </Button>
              )}
              <Button
                mode="outlined"
                onPress={comprobar}
                disabled={ocupada}
                testID="servidor-comprobar">
                {textos.check}
              </Button>
            </View>
          </>
        ) : (
          <Text variant="titleMedium" style={estilos.titulo}>
            {textos.none}
          </Text>
        )}
        <View style={estilos.botones}>
          <Button
            mode={estado.emparejado ? 'text' : 'contained'}
            onPress={escanear}
            disabled={ocupada}
            testID="servidor-escanear">
            {estado.emparejado ? textos.scanAgain : textos.scan}
          </Button>
          <Button
            mode={estado.emparejado ? 'text' : 'outlined'}
            onPress={pegar}
            disabled={ocupada}
            testID="servidor-pegar">
            {textos.paste}
          </Button>
          {estado.emparejado ? (
            <Button
              onPress={olvidar}
              disabled={ocupada}
              testID="servidor-olvidar">
              {textos.forget}
            </Button>
          ) : null}
          {ocupada ? (
            <Button onPress={() => n.cortar()} testID="servidor-cancelar">
              {textos.cancel}
            </Button>
          ) : null}
        </View>
        {aviso ? (
          <Aviso
            texto={aviso.texto}
            fallo={aviso.fallo}
            testID="servidor-aviso"
          />
        ) : null}
      </Tarjeta>
      {estado.emparejado && estado.directo ? (
        <Tarjeta titulo={textos.directTitle}>
          <Text variant="bodyMedium" style={estilos.detalle}>
            {textos.directHow}
          </Text>
        </Tarjeta>
      ) : null}
      <Tarjeta titulo={textos.useTitle}>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {textos.useWhat}
        </Text>
      </Tarjeta>
    </>
  );
});
