import React, {useCallback, useContext, useEffect, useState} from 'react';
import {AppState, Linking, PermissionsAndroid, View} from 'react-native';

import {observer} from 'mobx-react-lite';
import {Button, Text} from 'react-native-paper';

import {
  abrirAjustesDelAsistente,
  estadoDelAsistente,
  type EstadoDelAsistente,
} from '../../arka/asistente';
import {t} from '../../locales';
import {ASR_TIERS} from '../../services/asr';
import {asrStore} from '../../store';
import {L10nContext} from '../../utils';

import {Aviso, Tarjeta, useEstilos} from './piezas';

/** «Ajustes › Arka › Cómo funciona el asistente». */
export const AsistentePage: React.FC = observer(() => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.assistant;
  const estilos = useEstilos();
  const [estado, setEstado] = useState<EstadoDelAsistente>();
  const [sinAjustes, setSinAjustes] = useState(false);
  const nivel = asrStore.setupTier;
  const descarga = asrStore.downloadStates[nivel];

  const leer = useCallback(() => {
    estadoDelAsistente().then(e => e && setEstado(e));
  }, []);
  useEffect(() => {
    leer();
    // Se elige en una página de Android: al volver puede haber cambiado.
    const vuelve = AppState.addEventListener('change', s => {
      if (s === 'active') {
        leer();
      }
    });
    return () => vuelve.remove();
  }, [leer]);
  // Al terminar de bajar un modelo ya hay con qué oír.
  useEffect(() => {
    if (descarga === 'ready') {
      leer();
    }
  }, [descarga, leer]);

  const permitir = async () => {
    const dijo = await PermissionsAndroid.request(
      PermissionsAndroid.PERMISSIONS.RECORD_AUDIO,
    );
    if (dijo === PermissionsAndroid.RESULTS.NEVER_ASK_AGAIN) {
      await Linking.openSettings();
    }
    leer();
  };

  return (
    <>
      <Tarjeta>
        <Text variant="titleMedium" testID="asistente-estado">
          {estado?.elegida ? textos.isOn : textos.isOff}
        </Text>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {textos.gesture}
        </Text>
        <View style={estilos.botones}>
          <Button
            mode={estado?.elegida ? 'outlined' : 'contained'}
            testID="asistente-ajustes"
            onPress={async () =>
              setSinAjustes(!(await abrirAjustesDelAsistente()))
            }>
            {estado?.elegida ? textos.change : textos.choose}
          </Button>
        </View>
        <Aviso texto={sinAjustes ? textos.noSettings : undefined} fallo />
      </Tarjeta>

      {estado ? (
        <Tarjeta titulo={textos.needsTitle}>
          <Text variant="bodyMedium" style={estilos.detalle}>
            {estado.microfono ? textos.micOk : textos.micMissing}
          </Text>
          {estado.microfono ? null : (
            <View style={estilos.botones}>
              <Button
                mode="outlined"
                onPress={permitir}
                testID="asistente-microfono">
                {textos.micAllow}
              </Button>
            </View>
          )}
          <Text variant="bodyMedium" style={estilos.detalle}>
            {estado.voz ? textos.voiceOk : textos.voiceMissing}
          </Text>
          {estado.voz ? null : (
            <View style={estilos.botones}>
              <Button
                mode="outlined"
                loading={descarga === 'downloading'}
                disabled={descarga === 'downloading'}
                onPress={() => asrStore.downloadModel(nivel)}
                testID="asistente-voz">
                {t(textos.voiceDownload, {
                  size: Math.round(ASR_TIERS[nivel].estimatedBytes / 1e6),
                })}
              </Button>
            </View>
          )}
          <Aviso
            texto={descarga === 'error' ? textos.voiceFailed : undefined}
            fallo
          />
        </Tarjeta>
      ) : null}

      <Tarjeta titulo={textos.doesTitle}>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {textos.does}
        </Text>
      </Tarjeta>
      <Tarjeta titulo={textos.limitsTitle}>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {textos.limits}
        </Text>
      </Tarjeta>
      <Tarjeta titulo={textos.sideTitle}>
        <Text variant="bodyMedium" style={estilos.detalle}>
          {textos.side}
        </Text>
        {estado?.tardo ? (
          <Text
            variant="bodySmall"
            style={estilos.detalle}
            testID="asistente-tardo">
            {t(textos.took, {ms: Math.round(estado.tardo)})}
          </Text>
        ) : null}
      </Tarjeta>
    </>
  );
});
