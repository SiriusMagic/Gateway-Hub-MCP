import React, {useContext, useEffect, useState} from 'react';
import {View} from 'react-native';

import {useIsFocused} from '@react-navigation/native';
import {observer} from 'mobx-react-lite';
import {Button, Text} from 'react-native-paper';

import {codigo, dondeEsta, type PaginaJunta} from '../../arka/codigo/codigo';
import {t} from '../../locales';
import VistaAislada from '../../specs/ArkaVistaAisladaNativeComponent';
import {L10nContext} from '../../utils';

import {porque, useEstilosDeCodigo} from './piezas';

/** El texto lo pone la página: corto, en una línea y siempre como dato. */
const limpio = (que: string) => que.replace(/\s+/g, ' ').trim().slice(0, 200);

/** La página del proyecto, funcionando. Se para al dejar de verla. */
export const Pagina: React.FC<{
  corregir: (pide: string) => void;
  ocupado: boolean;
}> = observer(({corregir, ocupado}) => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.code;
  const estilos = useEstilosDeCodigo();
  const enfocada = useIsFocused();
  const [elegida, setElegida] = useState('');
  const [junta, setJunta] = useState<PaginaJunta & {entrada: string}>();
  const [fallo, setFallo] = useState<{que: string; linea: number}>();
  const [aviso, setAviso] = useState('');
  const paginas = codigo.proyecto?.paginas ?? [];
  const entrada = paginas.includes(elegida) ? elegida : paginas[0];
  const {vez} = codigo;

  useEffect(() => {
    let viva = true;
    // A medio trabajo las cosas están a medias: se enseña al acabar.
    if (!entrada || ocupado) {
      return undefined;
    }
    codigo
      .pagina(entrada)
      .then(p => {
        if (viva) {
          setFallo(undefined);
          setAviso('');
          setJunta({...p, entrada});
        }
      })
      .catch(e => viva && setAviso(porque(textos, e)));
    return () => {
      viva = false;
    };
  }, [entrada, vez, ocupado, textos]);

  if (!entrada) {
    return (
      <View style={estilos.lista}>
        <Text style={estilos.detalle}>{textos.noPage}</Text>
      </View>
    );
  }
  const donde = fallo && junta && dondeEsta(junta.mapa, fallo.linea);
  const error =
    fallo &&
    (donde
      ? t(textos.pageErrorAt, {
          file: donde.archivo,
          line: String(donde.linea),
          what: limpio(fallo.que),
        })
      : t(textos.pageError, {what: limpio(fallo.que)}));

  return (
    <View style={estilos.cuerpo}>
      {paginas.length > 1 ? (
        <View style={[estilos.botones, estilos.encima]}>
          {paginas.map(p => (
            <Button
              key={p}
              compact
              mode={p === entrada ? 'contained-tonal' : 'text'}
              onPress={() => setElegida(p)}
              testID={`codigo-pagina-${p}`}>
              {p}
            </Button>
          ))}
        </View>
      ) : null}
      {error ? (
        <View style={[estilos.encima, estilos.fila]}>
          <Text
            variant="bodySmall"
            numberOfLines={3}
            style={[estilos.crece, estilos.fallo]}
            testID="codigo-error">
            {error}
          </Text>
          <Button
            compact
            disabled={ocupado}
            onPress={() =>
              corregir(`La página da un error. Arréglalo. ${error}`)
            }
            testID="codigo-corregir">
            {textos.fix}
          </Button>
        </View>
      ) : null}
      {aviso || junta?.faltan.length ? (
        <View style={estilos.encima}>
          {aviso ? (
            <Text variant="bodySmall" style={estilos.fallo}>
              {aviso}
            </Text>
          ) : null}
          {junta?.faltan.length ? (
            <Text
              variant="bodySmall"
              numberOfLines={3}
              style={estilos.detalle}
              testID="codigo-faltan">
              {t(textos.notLoaded, {names: junta.faltan.join(', ')})}
            </Text>
          ) : null}
        </View>
      ) : null}
      {enfocada && junta ? (
        <VistaAislada
          html={junta.html}
          conJavaScript
          onFallo={e => {
            const {que, linea} = e.nativeEvent;
            setFallo(antes => antes ?? {que, linea});
          }}
          onAviso={e =>
            setAviso(
              e.nativeEvent.que === 'CAIDA'
                ? l10n.htmlPreview.crashed
                : l10n.htmlPreview.noScripts,
            )
          }
          style={estilos.pagina}
          testID="codigo-vista"
        />
      ) : null}
    </View>
  );
});
