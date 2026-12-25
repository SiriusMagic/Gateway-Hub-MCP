import React, {useContext, useEffect, useRef, useState} from 'react';
import {View} from 'react-native';

import {useRoute} from '@react-navigation/native';
import {Button, List, Text, TextInput} from 'react-native-paper';

import {
  ensenar,
  frases as leerFrases,
  olvidarFrase,
  ordenes as leerOrdenes,
  type Frases,
  type OrdenPosible,
} from '../../arka/paginas';
import {t} from '../../locales';
import {L10nContext} from '../../utils';

import {Aviso, Tarjeta, useEstilos} from './piezas';

const MAX_LETRAS = 80;
const sinTildes = (texto: string) =>
  texto
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase();

/** «Ajustes › Arka › Frases»: lo que la persona le corrige a Arka. */
export const FrasesPage: React.FC = () => {
  const textos = useContext(L10nContext).arka.phrases;
  const estilos = useEstilos();
  const params = useRoute().params as {texto?: string} | undefined;
  const [frases, setFrases] = useState<Frases>();
  const [ordenes, setOrdenes] = useState<OrdenPosible[]>([]);
  const [dicho, setDicho] = useState(
    (params?.texto ?? '').slice(0, MAX_LETRAS),
  );
  const [orden, setOrden] = useState<OrdenPosible>();
  const [eligiendo, setEligiendo] = useState(false);
  const [buscado, setBuscado] = useState('');
  const [aviso, setAviso] = useState<{texto: string; fallo?: boolean}>();
  const viva = useRef(true);

  useEffect(() => {
    viva.current = true;
    Promise.all([leerFrases(), leerOrdenes()]).then(
      ([f, o]) => {
        if (viva.current) {
          setFrases(f);
          setOrdenes(o);
        }
      },
      () => viva.current && setAviso({texto: textos.readFailed, fallo: true}),
    );
    return () => {
      viva.current = false;
    };
  }, [textos.readFailed]);

  const con = async (hacer: Promise<Frases>, bien?: string) => {
    let problema: string;
    try {
      const nuevas = await hacer;
      problema = nuevas.problema;
      setFrases(nuevas);
    } catch {
      problema = 'OTHER';
    }
    if (!problema) {
      setAviso(bien ? {texto: bien} : undefined);
      return true;
    }
    setAviso({
      fallo: true,
      texto:
        textos.problems[problema as keyof typeof textos.problems] ??
        textos.problems.OTHER,
    });
    return false;
  };

  const busca = sinTildes(buscado.trim());
  const visibles = ordenes.filter(o =>
    sinTildes(`${o.nombre} ${o.app}`).includes(busca),
  );
  const de = (o: {app: string; nombre: string}) =>
    t(textos.does, {app: o.app, order: o.nombre});

  return (
    <>
      <Text style={estilos.detalle}>{textos.intro}</Text>
      <Tarjeta titulo={textos.teach}>
        <TextInput
          mode="outlined"
          label={textos.phrase}
          value={dicho}
          onChangeText={setDicho}
          maxLength={MAX_LETRAS}
          testID="frases-dicho"
        />
        <Text variant="bodySmall" style={estilos.detalle}>
          {textos.noCalls}
        </Text>
        {eligiendo ? (
          <>
            <TextInput
              mode="outlined"
              label={textos.search}
              value={buscado}
              onChangeText={setBuscado}
              testID="frases-buscar"
            />
            {visibles.map(o => (
              <List.Item
                key={o.intento}
                title={o.nombre}
                description={o.app}
                onPress={() => {
                  setOrden(o);
                  setEligiendo(false);
                }}
                testID={`frases-orden-${o.intento}`}
              />
            ))}
          </>
        ) : (
          <Button
            mode="outlined"
            accessibilityLabel={
              orden ? `${textos.what}: ${de(orden)}` : textos.choose
            }
            onPress={() => setEligiendo(true)}
            testID="frases-elegir">
            {orden ? de(orden) : textos.choose}
          </Button>
        )}
        <View style={estilos.botones}>
          <Button
            mode="contained"
            disabled={!orden || !dicho.trim()}
            onPress={async () => {
              if (
                orden &&
                (await con(
                  ensenar(dicho, orden.intento),
                  t(textos.taught, {text: dicho.trim()}),
                ))
              ) {
                setDicho('');
                setOrden(undefined);
              }
            }}
            testID="frases-ensenar">
            {textos.save}
          </Button>
        </View>
        <Aviso {...aviso} testID="frases-aviso" />
      </Tarjeta>
      {frases ? (
        <>
          <Tarjeta titulo={textos.mine}>
            {frases.ensenadas.length === 0 ? (
              <Text style={estilos.detalle}>{textos.none}</Text>
            ) : null}
            {frases.ensenadas.map(f => (
              <Dicha
                key={`${f.intento}/${f.texto}`}
                texto={f.texto}
                detalle={de({app: f.app, nombre: f.orden})}
                olvidar={() => con(olvidarFrase(f.texto, f.intento))}
              />
            ))}
          </Tarjeta>
          <Tarjeta titulo={textos.chat}>
            <Text variant="bodySmall" style={estilos.detalle}>
              {textos.chatHint}
            </Text>
            {frases.charla.map(texto => (
              <Dicha
                key={texto}
                texto={texto}
                olvidar={() => con(olvidarFrase(texto))}
              />
            ))}
          </Tarjeta>
        </>
      ) : null}
    </>
  );
};

const Dicha: React.FC<{
  texto: string;
  detalle?: string;
  olvidar: () => void;
}> = ({texto, detalle, olvidar}) => {
  const textos = useContext(L10nContext).arka.phrases;
  const estilos = useEstilos();
  return (
    <View style={estilos.fila}>
      <View style={estilos.textos}>
        <Text style={estilos.titulo}>{texto}</Text>
        {detalle ? (
          <Text variant="bodySmall" style={estilos.detalle}>
            {detalle}
          </Text>
        ) : null}
      </View>
      <Button
        compact
        accessibilityLabel={`${textos.forget}: ${texto}`}
        onPress={olvidar}
        testID={`frases-olvidar-${texto}`}>
        {textos.forget}
      </Button>
    </View>
  );
};
