import React, {useContext, useRef} from 'react';
import {ScrollView, View} from 'react-native';

import {observer} from 'mobx-react-lite';
import {Button, Text} from 'react-native-paper';

import {codigo, type Mensaje, type Resumen} from '../../arka/codigo/codigo';
import {t} from '../../locales';
import {L10nContext} from '../../utils';

import {porque, useEstilosDeCodigo} from './piezas';

const cuanto = (c: Resumen) =>
  [c.mas ? `+${c.mas}` : '', c.menos ? `−${c.menos}` : '']
    .filter(Boolean)
    .join(' ');

/** Lo pedido y lo que pasó de verdad en los archivos. */
export const Charla: React.FC<{
  verPagina: () => void;
  alFallar: (texto: string) => void;
}> = observer(({verPagina, alFallar}) => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.code;
  const estilos = useEstilosDeCodigo();
  const lista = useRef<React.ComponentRef<typeof ScrollView>>(null);
  const {charla, proyecto} = codigo;

  const respuesta = (m: Extract<Mensaje, {de: 'arka'}>, ultima: boolean) => (
    <View style={estilos.arka}>
      {m.cambios.map(c => (
        <Text key={c.nombre} style={estilos.texto}>
          {`${t(textos.did[c.que], {name: c.nombre})}  ${cuanto(c)}`.trim()}
        </Text>
      ))}
      {m.cambios.length === 0 ? (
        <Text variant="bodySmall" style={estilos.detalle}>
          {textos.nothing}
        </Text>
      ) : null}
      {m.dice ? (
        <Text selectable style={estilos.texto}>
          {m.dice}
        </Text>
      ) : null}
      {m.final !== 'bien' ? (
        <Text variant="bodySmall" style={estilos.fallo}>
          {textos.end[m.final]}
        </Text>
      ) : null}
      {m.fallidos.length ? (
        <Text variant="bodySmall" style={estilos.fallo}>
          {t(textos.couldNot, {names: m.fallidos.join(', ')})}
        </Text>
      ) : null}
      {m.cambios.length ? (
        <Text variant="labelSmall" style={estilos.detalle}>
          {textos.tryIt}
        </Text>
      ) : null}
      {ultima && !codigo.trabajandoEn && m.cambios.length ? (
        <View style={estilos.botones}>
          {proyecto?.paginas.length ? (
            <Button
              compact
              mode="contained-tonal"
              onPress={verPagina}
              testID="codigo-ver-pagina">
              {textos.seePage}
            </Button>
          ) : null}
          <Button
            compact
            disabled={!proyecto?.sePuedeDeshacer}
            onPress={() =>
              codigo.deshacer().catch(e => alFallar(porque(textos, e)))
            }
            testID="codigo-deshacer">
            {textos.undo}
          </Button>
        </View>
      ) : null}
    </View>
  );

  return (
    <ScrollView
      ref={lista}
      style={estilos.cuerpo}
      contentContainerStyle={estilos.lista}
      keyboardShouldPersistTaps="handled"
      onContentSizeChange={() =>
        lista.current?.scrollToEnd?.({animated: false})
      }>
      {proyecto?.saltados.length ? (
        <Text variant="bodySmall" style={estilos.detalle}>
          {t(textos.skipped, {names: proyecto.saltados.join(', ')})}
        </Text>
      ) : null}
      {charla.length === 0 ? (
        <Text style={estilos.detalle}>{textos.empty}</Text>
      ) : null}
      {charla.map((m, i) =>
        m.de === 'persona' ? (
          <Text key={i} selectable style={estilos.persona}>
            {m.texto}
          </Text>
        ) : (
          <React.Fragment key={i}>
            {respuesta(m, i === charla.length - 1)}
          </React.Fragment>
        ),
      )}
    </ScrollView>
  );
});
