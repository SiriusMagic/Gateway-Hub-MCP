import React, {useContext, useEffect, useState} from 'react';
import {Alert, View} from 'react-native';

import {observer} from 'mobx-react-lite';
import {Button, Text, TextInput} from 'react-native-paper';

import {motivoDe, salidaStore, textoDelFallo} from '../../arka/salida';
import {t} from '../../locales';
import nativa from '../../specs/NativeArkaSalida';
import {modelStore} from '../../store';
import {L10nContext} from '../../utils';
import {ID_DEL_WORKFLOW} from '../../utils/arka';

import {Aviso, Codigo, Interruptor, Tarjeta, useEstilos} from './piezas';

const RECIBE = `{
  "model": "mi-modelo",
  "messages": [
    {"role": "system", "content": "…"},
    {"role": "user", "content": "Hola"}
  ],
  "stream": false
}`;

const CONTESTA = `{
  "choices": [
    {"message": {"role": "assistant", "content": "¡Hola!"}}
  ]
}`;

/** El chat deja de usar tu Workflow: se apagó o ya no es el mismo. */
const soltar = async () => {
  if (modelStore.activeModelId?.startsWith(`${ID_DEL_WORKFLOW}/`)) {
    await modelStore.manualReleaseContext();
  }
};

export const SalidaPage: React.FC = observer(() => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.exit;
  const estilos = useEstilos();
  const {estado} = salidaStore;
  const [direccion, setDireccion] = useState(estado.direccion);
  const [modelo, setModelo] = useState(estado.modelo);
  const [aviso, setAviso] = useState<{
    sitio: 'datos' | 'clave' | 'borrar';
    texto: string;
    fallo?: boolean;
  }>();
  const [ocupada, setOcupada] = useState(false);

  useEffect(() => {
    let viva = true;
    salidaStore
      .cargar()
      .then(e => {
        if (viva) {
          setDireccion(e.direccion);
          setModelo(e.modelo);
        }
      })
      .catch(() => {});
    return () => {
      viva = false;
    };
  }, []);

  if (!nativa) {
    return null;
  }
  const salida = nativa;

  const problema = (motivo: string) =>
    textos.problems[motivo as keyof typeof textos.problems] ??
    textoDelFallo(motivo, l10n);

  /** Una cosa cada vez; al acabar se vuelve a leer lo guardado. */
  const hacer = async (
    sitio: 'datos' | 'clave' | 'borrar',
    accion: () => Promise<{texto: string; fallo?: boolean} | undefined>,
  ) => {
    setOcupada(true);
    setAviso(undefined);
    let dicho: {texto: string; fallo?: boolean} | undefined;
    try {
      dicho = await accion();
    } catch (e) {
      dicho = {texto: textoDelFallo(motivoDe(e), l10n), fallo: true};
    }
    await salidaStore.cargar().catch(() => {});
    setAviso(dicho && {sitio, ...dicho});
    setOcupada(false);
  };

  const guardar = () =>
    hacer('datos', async () => {
      const teniaClave = estado.tieneClave;
      const motivo = await salida.guardar(direccion, modelo);
      if (motivo) {
        return {texto: problema(motivo), fallo: true};
      }
      await soltar();
      const ahora = await salidaStore.cargar();
      return {
        texto:
          teniaClave && !ahora.tieneClave
            ? textos.savedKeyForgotten
            : textos.saved,
      };
    });

  const encender = (si: boolean) =>
    hacer('datos', async () => {
      const bien = await salida.encender(si);
      if (!si) {
        await soltar();
      }
      return bien ? undefined : {texto: textos.first, fallo: true};
    });

  const probar = () =>
    hacer('datos', async () => {
      const motivo = await salida.probar();
      return motivo
        ? {texto: textoDelFallo(motivo, l10n), fallo: true}
        : {texto: textos.works};
    });

  const ponerClave = () =>
    hacer('clave', async () => {
      const motivo = await salida.pedirClave({
        titulo: textos.keyDialogTitle,
        detalle: textos.keyDialogDetail,
        guardar: textos.save,
        cancelar: textos.cancel,
      });
      if (motivo === 'CANCEL') {
        return undefined;
      }
      return motivo
        ? {texto: problema(motivo), fallo: true}
        : {texto: textos.keyDone};
    });

  const olvidar = () =>
    hacer('clave', async () => {
      await salida.olvidarClave();
      return {texto: textos.keyForgotten};
    });

  const borrar = () =>
    Alert.alert(textos.wipeAsk, textos.wipeWhat, [
      {text: textos.cancel, style: 'cancel'},
      {
        text: textos.wipeConfirm,
        style: 'destructive',
        onPress: () =>
          hacer('borrar', async () => {
            const bien = await salida.borrarCredenciales();
            await soltar();
            setDireccion('');
            setModelo('');
            return bien
              ? {texto: textos.wipeDone}
              : {texto: textos.wipeFailed, fallo: true};
          }),
      },
    ]);

  const avisoEn = (sitio: string) =>
    aviso?.sitio === sitio ? (
      <Aviso
        texto={aviso.texto}
        fallo={aviso.fallo}
        testID={`salida-aviso-${sitio}`}
      />
    ) : null;

  return (
    <>
      <Tarjeta>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {textos.intro}
        </Text>
        <Interruptor
          titulo={textos.switch}
          detalle={estado.encendida ? textos.on : textos.off}
          valor={estado.encendida}
          cambia={encender}
          testID="salida-switch"
        />
        <TextInput
          mode="outlined"
          label={textos.address}
          value={direccion}
          onChangeText={setDireccion}
          autoCapitalize="none"
          autoCorrect={false}
          keyboardType="url"
          maxLength={200}
          testID="salida-direccion"
        />
        <TextInput
          mode="outlined"
          label={textos.model}
          value={modelo}
          onChangeText={setModelo}
          autoCapitalize="none"
          autoCorrect={false}
          maxLength={100}
          testID="salida-modelo"
        />
        <View style={estilos.botones}>
          <Button
            mode="contained"
            onPress={guardar}
            disabled={ocupada}
            testID="salida-guardar">
            {textos.save}
          </Button>
          <Button
            mode="outlined"
            onPress={probar}
            disabled={ocupada || !estado.encendida}
            testID="salida-probar">
            {textos.test}
          </Button>
        </View>
        {avisoEn('datos')}
      </Tarjeta>

      <Tarjeta titulo={textos.keyTitle}>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {estado.tieneClave
            ? t(textos.keySaved, {server: estado.servidor})
            : textos.keyNone}
        </Text>
        <View style={estilos.botones}>
          <Button
            mode="outlined"
            onPress={ponerClave}
            disabled={ocupada || !estado.configurada}
            testID="salida-clave">
            {estado.tieneClave ? textos.keyChange : textos.keySet}
          </Button>
          {estado.tieneClave ? (
            <Button
              onPress={olvidar}
              disabled={ocupada}
              testID="salida-olvidar">
              {textos.keyForget}
            </Button>
          ) : null}
        </View>
        {avisoEn('clave')}
      </Tarjeta>

      <Tarjeta titulo={textos.useTitle}>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {textos.use}
        </Text>
      </Tarjeta>

      <Tarjeta titulo={textos.answerTitle}>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {textos.answer}
        </Text>
        <Text variant="titleSmall">{textos.request}</Text>
        <Codigo texto={RECIBE} />
        <Text variant="titleSmall">{textos.response}</Text>
        <Codigo texto={CONTESTA} />
      </Tarjeta>

      <Tarjeta titulo={textos.wipeTitle}>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {textos.wipeHint}
        </Text>
        <View style={estilos.botones}>
          <Button
            mode="outlined"
            onPress={borrar}
            disabled={ocupada}
            testID="salida-borrar">
            {textos.wipe}
          </Button>
        </View>
        {avisoEn('borrar')}
      </Tarjeta>
    </>
  );
});
