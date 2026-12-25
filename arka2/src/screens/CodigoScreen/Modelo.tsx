import React, {useContext, useState} from 'react';
import {View} from 'react-native';

import {observer} from 'mobx-react-lite';
import {Button, Text} from 'react-native-paper';

import {CONTEXTO_MINIMO} from '../../arka/codigo/agente';
import {codigo} from '../../arka/codigo/codigo';
import {
  bajar,
  cargar,
  elPropuesto,
  losDelTelefono,
  PROPUESTOS,
  type Tamano,
} from '../../arka/codigo/modelos';
import {t} from '../../locales';
import {modelStore} from '../../store';
import {formatBytes, L10nContext} from '../../utils';
import type {Model} from '../../utils/types';
import {Aviso, Tarjeta, useEstilos} from '../ArkaScreen/piezas';

/** Por debajo, en las pruebas casi nunca usan bien las herramientas. */
const PEQUENO = 1.5e9;

/** Qué modelo escribe. Es el mismo del chat: cargarlo aquí lo cambia allí. */
export const Modelo: React.FC = observer(() => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.code.model;
  const estilos = useEstilos();
  const [abierto, setAbierto] = useState(false);
  const [aviso, setAviso] = useState('');
  const listo = codigo.modeloListo;
  const {activeModel} = modelStore;
  const {contexto, enElServidor} = codigo;
  const ocupado = modelStore.isContextLoading || !!codigo.trabajandoEn;

  const usar = async (m: Model) => {
    setAviso('');
    if (await cargar(m)) {
      setAbierto(false);
    } else {
      setAviso(textos.noFit);
    }
  };

  const propuesta = (cual: Tamano) => {
    const p = PROPUESTOS[cual];
    const m = elPropuesto(cual);
    if (m?.isDownloaded) {
      return null;
    }
    const bajando = !!m && modelStore.isDownloading(m.id);
    return (
      <View key={cual}>
        <Text variant="bodyMedium" style={estilos.titulo}>
          {t(textos[cual], {name: p.nombre})}
        </Text>
        {bajando ? (
          <Text variant="labelSmall" style={estilos.detalle}>
            {t(textos.downloading, {
              n: String(Math.floor(modelStore.getDownloadProgress(m.id))),
            })}
          </Text>
        ) : (
          <View style={estilos.botones}>
            <Button
              compact
              onPress={() => bajar(cual)}
              testID={`codigo-bajar-${cual}`}>
              {t(textos.download, {size: formatBytes(p.bytes, 1)})}
            </Button>
          </View>
        )}
      </View>
    );
  };

  const telefono = losDelTelefono();
  return (
    <Tarjeta titulo={textos.title} testID="codigo-modelo">
      {listo && activeModel ? (
        <>
          <Text style={estilos.titulo}>
            {t(textos.ready, {name: activeModel.name})}
          </Text>
          {activeModel.params > 0 && activeModel.params < PEQUENO ? (
            <Text variant="labelSmall" style={estilos.fallo}>
              {textos.small}
            </Text>
          ) : null}
          {contexto < CONTEXTO_MINIMO ? (
            <>
              <Text variant="labelSmall" style={estilos.detalle}>
                {t(textos.memory, {
                  n: String(contexto),
                  need: String(CONTEXTO_MINIMO),
                })}
              </Text>
              <View style={estilos.botones}>
                <Button
                  compact
                  mode="contained-tonal"
                  disabled={ocupado}
                  onPress={() => usar(activeModel)}
                  testID="codigo-ampliar">
                  {textos.enlarge}
                </Button>
              </View>
            </>
          ) : null}
        </>
      ) : (
        <Text style={estilos.titulo}>
          {enElServidor
            ? t(textos.serverSmall, {
                n: String(contexto),
                need: String(CONTEXTO_MINIMO),
              })
            : textos.missing}
        </Text>
      )}
      {modelStore.isContextLoading ? <Aviso texto={textos.loading} /> : null}
      <Aviso texto={aviso} fallo testID="codigo-modelo-aviso" />
      {listo && !abierto ? (
        <View style={estilos.botones}>
          <Button
            compact
            onPress={() => setAbierto(true)}
            testID="codigo-cambiar-modelo">
            {textos.change}
          </Button>
        </View>
      ) : (
        <>
          {telefono.length ? (
            <Text variant="labelLarge" style={estilos.detalle}>
              {textos.onPhone}
            </Text>
          ) : null}
          {telefono.map(m => (
            <View key={m.id} style={estilos.fila}>
              <Text style={[estilos.textos, estilos.titulo]}>{m.name}</Text>
              <Button
                compact
                disabled={ocupado}
                accessibilityLabel={`${textos.use}: ${m.name}`}
                onPress={() => usar(m)}
                testID={`codigo-usar-${m.id}`}>
                {textos.use}
              </Button>
            </View>
          ))}
          {propuesta('normal')}
          {propuesta('grande')}
        </>
      )}
    </Tarjeta>
  );
});
