import React, {useCallback, useContext, useEffect, useState} from 'react';
import {View} from 'react-native';

import {observer} from 'mobx-react-lite';
import {
  Button,
  IconButton,
  SegmentedButtons,
  Text,
  TextInput,
} from 'react-native-paper';
import {useReanimatedKeyboardAnimation} from 'react-native-keyboard-controller';
import Animated, {useAnimatedStyle} from 'react-native-reanimated';
import {useSafeAreaInsets} from 'react-native-safe-area-context';

import {codigo} from '../../arka/codigo/codigo';
import {t} from '../../locales';
import {L10nContext} from '../../utils';

import {Archivos} from './Archivos';
import {Cambios} from './Cambios';
import {Charla} from './Charla';
import {Modelo} from './Modelo';
import {Pagina} from './Pagina';
import {porque, useEstilosDeCodigo} from './piezas';

export type Pestana = 'chat' | 'pagina' | 'archivos' | 'cambios';

export const Proyecto: React.FC<{
  pide: string;
  ponPide: (texto: string) => void;
  /** Lo que se escribió al crearlo: se pide nada más entrar. */
  primero?: string;
}> = observer(({pide, ponPide, primero}) => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.code;
  const estilos = useEstilosDeCodigo();
  const insets = useSafeAreaInsets();
  const [pestana, setPestana] = useState<Pestana>('chat');
  const [aviso, setAviso] = useState('');
  const {proyecto, trabajandoEn, paso, pregunta} = codigo;
  const aqui = !!proyecto && trabajandoEn === proyecto.id;

  // El teclado tapa por abajo: se sube todo lo que ocupa (como en el chat).
  const teclado = useReanimatedKeyboardAnimation();
  const alto = useAnimatedStyle(() => ({
    paddingBottom: Math.max(insets.bottom, Math.abs(teclado.height.value)),
  }));

  const pedir = useCallback(
    async (texto: string) => {
      setAviso('');
      ponPide('');
      let no: string | undefined;
      try {
        no = await codigo.pedir(texto);
      } catch (e) {
        no = porque(textos, e);
        ponPide(texto);
        setAviso(no);
        return;
      }
      if (no) {
        ponPide(texto);
        setAviso(porque(textos, no));
      }
    },
    [ponPide, textos],
  );

  useEffect(() => {
    if (primero) {
      pedir(primero);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- una vez, al entrar
  }, []);

  if (!proyecto) {
    return null;
  }

  const nombre = paso?.archivo || '…';
  return (
    <Animated.View style={[estilos.pantalla, alto]}>
      <SegmentedButtons
        style={estilos.pestanas}
        density="small"
        value={pestana}
        onValueChange={v => setPestana(v as Pestana)}
        buttons={[
          {value: 'chat', label: textos.tabs.chat, testID: 'codigo-chat'},
          {value: 'pagina', label: textos.tabs.page, testID: 'codigo-pagina'},
          {
            value: 'archivos',
            label: textos.tabs.files,
            testID: 'codigo-archivos',
          },
          {
            value: 'cambios',
            label: textos.tabs.changes + (proyecto.sinGuardar ? ' •' : ''),
            testID: 'codigo-cambios',
          },
        ]}
      />
      <View style={estilos.cuerpo}>
        {pestana === 'chat' ? (
          <Charla verPagina={() => setPestana('pagina')} alFallar={setAviso} />
        ) : pestana === 'pagina' ? (
          <Pagina corregir={pedir} ocupado={!!trabajandoEn} />
        ) : pestana === 'archivos' ? (
          <Archivos ocupado={aqui} />
        ) : (
          <Cambios ocupado={aqui} />
        )}
      </View>
      {aqui && pregunta ? (
        <View style={estilos.encima} testID="codigo-pregunta">
          <Text accessibilityLiveRegion="assertive" style={estilos.texto}>
            {t(textos.wantsDelete, {name: pregunta})}
          </Text>
          <View style={estilos.botones}>
            <Button
              mode="contained-tonal"
              onPress={() => codigo.contestar(false)}
              testID="codigo-no-borrar">
              {textos.keep}
            </Button>
            <Button
              onPress={() => codigo.contestar(true)}
              testID="codigo-si-borrar">
              {textos.delete}
            </Button>
          </View>
        </View>
      ) : null}
      {trabajandoEn ? (
        <View style={[estilos.encima, estilos.fila]}>
          <Text
            variant="bodySmall"
            numberOfLines={1}
            testID="codigo-paso"
            style={[estilos.crece, estilos.detalle]}>
            {aqui && paso
              ? t(textos.step[paso.que], {
                  name: nombre,
                  n: String(paso.letras),
                })
              : aqui
                ? textos.step.piensa
                : textos.elsewhere}
          </Text>
          <Button
            compact
            onPress={() => codigo.detener()}
            testID="codigo-detener">
            {textos.stop}
          </Button>
        </View>
      ) : null}
      {aviso ? (
        <View style={estilos.encima}>
          <Text
            variant="bodySmall"
            accessibilityLiveRegion="polite"
            style={estilos.fallo}
            testID="codigo-aviso">
            {aviso}
          </Text>
        </View>
      ) : null}
      {!codigo.modeloListo && !trabajandoEn && pestana === 'chat' ? (
        <View style={estilos.encima}>
          <Modelo />
        </View>
      ) : null}
      <View style={estilos.escribir}>
        <TextInput
          mode="outlined"
          dense
          style={estilos.campo}
          placeholder={textos.placeholder}
          accessibilityLabel={textos.placeholder}
          value={pide}
          onChangeText={ponPide}
          maxLength={4000}
          multiline
          testID="codigo-pide"
        />
        <IconButton
          icon="arrow-up"
          mode="contained"
          accessibilityLabel={textos.send}
          disabled={!!trabajandoEn || !pide.trim()}
          onPress={() => pedir(pide)}
          testID="codigo-enviar"
        />
      </View>
    </Animated.View>
  );
});
