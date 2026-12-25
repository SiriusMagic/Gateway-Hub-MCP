import React, {useContext, useEffect, useRef, useState} from 'react';
import {ScrollView, View} from 'react-native';

import Clipboard from '@react-native-clipboard/clipboard';
import {observer} from 'mobx-react-lite';
import {Button, List, Searchbar, Text, TextInput} from 'react-native-paper';
import Share from 'react-native-share';

import {
  revisar,
  type Hallado,
  type Lista,
  type NoContesta,
  type Poder,
  type Revision,
} from '../../arka/revisar';
import {t} from '../../locales';
import {uiStore} from '../../store';
import {formatBytes, L10nContext} from '../../utils';
import {Aviso, Tarjeta, useEstilos} from '../ArkaScreen/piezas';

const corto = (permiso: string) =>
  permiso.replace(/^android\.permission\./, '');

/** Una frase por cosa, y debajo lo que la prueba. */
const Poderes: React.FC<{titulo: string; poderes: Poder[]}> = ({
  titulo,
  poderes,
}) => {
  const textos = useContext(L10nContext).arka.inspect;
  const estilos = useEstilos();
  return poderes.length ? (
    <Tarjeta titulo={titulo}>
      {poderes.map(p => (
        <View key={p.id} testID={`revisar-poder-${p.id}`}>
          <Text style={estilos.titulo}>{p.frase}</Text>
          <Text variant="labelSmall" style={estilos.detalle}>
            {(p.concedido ? `${textos.granted} · ` : '') +
              p.pruebas.map(corto).join(', ')}
          </Text>
        </View>
      ))}
    </Tarjeta>
  ) : null;
};

const Frases: React.FC<{titulo: string; frases: string[]; testID: string}> = ({
  titulo,
  frases,
  testID,
}) => {
  const estilos = useEstilos();
  return frases.length ? (
    <Tarjeta titulo={titulo} testID={testID}>
      {frases.map(f => (
        <Text key={f} style={estilos.titulo}>
          {f}
        </Text>
      ))}
    </Tarjeta>
  ) : null;
};

/** Archivos, clases o direcciones: pueden ser miles, así que se piden por trozos. */
const Larga: React.FC<{cual: Lista; titulo: string}> = ({cual, titulo}) => {
  const textos = useContext(L10nContext).arka.inspect;
  const estilos = useEstilos();
  const [abierta, setAbierta] = useState(false);
  const [busca, setBusca] = useState('');
  const [hay, setHay] = useState<Hallado>({total: 0, filas: []});
  /** Lo último que se escribió manda. */
  const vez = useRef(0);

  const pedir = (texto: string, antes: Hallado['filas']) => {
    const esta = ++vez.current;
    revisar
      .lista(cual, texto, antes.length)
      .then(r => {
        if (esta === vez.current) {
          setHay({total: r.total, filas: [...antes, ...r.filas]});
        }
      })
      .catch(() => {});
  };
  const pedirRef = useRef(pedir);
  pedirRef.current = pedir;
  useEffect(() => {
    if (abierta) {
      pedirRef.current(busca, []);
    }
  }, [abierta, busca]);
  useEffect(
    () => () => {
      vez.current++;
    },
    [],
  );

  return (
    <List.Accordion
      title={titulo}
      expanded={abierta}
      onPress={() => setAbierta(!abierta)}
      testID={`revisar-lista-${cual}`}>
      <Searchbar
        placeholder={textos.search}
        value={busca}
        onChangeText={setBusca}
        testID={`revisar-lista-${cual}-buscar`}
      />
      <Text variant="labelSmall" style={estilos.detalle}>
        {t(textos.found, {n: String(hay.total)})}
      </Text>
      {hay.filas.map((f, i) => (
        <Text key={i} variant="bodySmall" selectable style={estilos.titulo}>
          {f.t + (f.bytes >= 0 ? ` · ${formatBytes(f.bytes, 1)}` : '')}
        </Text>
      ))}
      {hay.filas.length < hay.total ? (
        <Button
          compact
          onPress={() => pedir(busca, hay.filas)}
          testID={`revisar-lista-${cual}-mas`}>
          {textos.more}
        </Button>
      ) : null}
    </List.Accordion>
  );
};

/** Preguntar al modelo del teléfono. */
const Preguntar: React.FC = observer(() => {
  const textos = useContext(L10nContext).arka.inspect;
  const estilos = useEstilos();
  const [pregunta, setPregunta] = useState('');
  const [no, setNo] = useState<NoContesta>();
  const {charla, pensando} = revisar;
  const enviar = async (que: string) => {
    setNo(undefined);
    setPregunta('');
    setNo(await revisar.preguntar(que, uiStore.language !== 'es'));
  };
  return (
    <Tarjeta titulo={textos.askTitle} testID="revisar-preguntar">
      <Text variant="bodySmall" style={estilos.detalle}>
        {textos.askWhat}
      </Text>
      <TextInput
        mode="outlined"
        label={textos.ask}
        value={pregunta}
        onChangeText={setPregunta}
        maxLength={500}
        multiline
        testID="revisar-pregunta"
      />
      <View style={estilos.botones}>
        {pensando ? (
          <Button onPress={() => revisar.callar()} testID="revisar-callar">
            {textos.stop}
          </Button>
        ) : (
          <>
            <Button
              mode="contained"
              disabled={!pregunta.trim()}
              onPress={() => enviar(pregunta)}
              testID="revisar-enviar">
              {textos.send}
            </Button>
            <Button
              onPress={() => enviar(textos.explain)}
              testID="revisar-explica">
              {textos.explain}
            </Button>
          </>
        )}
      </View>
      {charla ? (
        <>
          <Text variant="labelMedium" style={estilos.detalle}>
            {charla.pregunta}
          </Text>
          <Text selectable style={estilos.titulo} testID="revisar-respuesta">
            {charla.respuesta || (pensando ? textos.thinking : '')}
          </Text>
          {charla.respuesta ? (
            <Text variant="labelSmall" style={estilos.detalle}>
              {textos.modelNote}
            </Text>
          ) : null}
        </>
      ) : null}
      <Aviso
        texto={no && textos.noAnswer[no]}
        fallo
        testID="revisar-no-contesta"
      />
    </Tarjeta>
  );
});

/** Primero lo que puede hacer, en palabras; el detalle, después. */
export const Resultado: React.FC<{r: Revision}> = observer(({r}) => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.inspect;
  const estilos = useEstilos();
  const [aviso, setAviso] = useState('');

  const copiar = async () => {
    Clipboard.setString(await revisar.texto());
    setAviso(textos.copied);
  };
  const compartir = async () => {
    const message = await revisar.texto();
    await Share.open({message, failOnCancel: false});
  };
  const hacer = (accion: () => Promise<void>) => () => {
    setAviso('');
    accion().catch(() => setAviso(textos.why.FALLO));
  };

  const firma = !r.firma.esquemas.length
    ? textos.unsigned
    : r.firma.esquemas.join(', ') +
      (r.firma.buena === true
        ? ` · ${textos.signedOk}`
        : r.firma.buena === false
          ? ` · ${textos.signedBad}`
          : '');
  const siNo = (v: boolean) => (v ? textos.yes : textos.no);
  const ficha: Array<[string, string]> = [
    [textos.facts.file, `${r.archivo} · ${formatBytes(r.bytes, 1)}`],
    [textos.facts.package, r.paquete],
    [textos.facts.version, r.version && `${r.version} (${r.codigo})`],
    [
      textos.facts.android,
      r.sdkDestino
        ? t(textos.facts.sdk, {
            min: String(r.sdkMinimo),
            target: String(r.sdkDestino),
          })
        : '',
    ],
    [textos.facts.origin, r.origen],
    [
      textos.facts.installed,
      r.instalada &&
        r.instalada +
          (r.mismaFirma === null
            ? ''
            : ` · ${r.mismaFirma ? textos.sameSignature : textos.otherSignature}`),
    ],
    [textos.facts.signature, firma],
    ...r.firma.certificados.map((c): [string, string] => [
      textos.facts.fingerprint,
      c.huella + (c.dueno ? `\n${t(textos.claims, {who: c.dueno})}` : ''),
    ]),
    ['SHA-256', r.sha256],
    ['ABI', r.abis.join(', ')],
    [textos.facts.parts, r.partes.join('\n')],
    [textos.facts.debuggable, siNo(r.banderas.depurable)],
    [
      textos.facts.cleartext,
      r.banderas.claro === null ? textos.facts.notSaid : siNo(r.banderas.claro),
    ],
    [textos.facts.backup, siNo(r.banderas.copia)],
  ];

  return (
    <ScrollView
      style={estilos.pantalla}
      contentContainerStyle={estilos.lista}
      keyboardShouldPersistTaps="handled">
      <Text variant="headlineSmall" style={estilos.titulo}>
        {r.nombre || r.paquete || r.archivo}
      </Text>
      {r.nombre && r.paquete ? (
        <Text variant="labelSmall" style={estilos.detalle}>
          {r.paquete}
        </Text>
      ) : null}
      <Text variant="bodySmall" style={estilos.detalle}>
        {r.limite}
      </Text>
      <Frases
        titulo={textos.incomplete}
        frases={r.faltas}
        testID="revisar-faltas"
      />
      <Frases
        titulo={textos.active}
        frases={r.activa}
        testID="revisar-activa"
      />
      <Frases
        titulo={textos.together}
        frases={r.senales.map(s => s.frase)}
        testID="revisar-senales"
      />
      <Poderes
        titulo={textos.control}
        poderes={r.poderes.filter(p => p.peso === 'CONTROL')}
      />
      <Poderes
        titulo={textos.sensitive}
        poderes={r.poderes.filter(p => p.peso === 'DELICADO')}
      />
      <Poderes
        titulo={textos.also}
        poderes={r.poderes.filter(p => p.peso === 'NORMAL')}
      />
      {r.poderes.length || !r.paquete ? null : (
        <Tarjeta>
          <Text style={estilos.titulo}>{textos.nothing}</Text>
        </Tarjeta>
      )}
      <Frases titulo={textos.notes} frases={r.notas} testID="revisar-notas" />
      <Tarjeta>
        <View style={estilos.botones}>
          <Button onPress={hacer(copiar)} testID="revisar-copiar">
            {textos.copy}
          </Button>
          <Button onPress={hacer(compartir)} testID="revisar-compartir">
            {textos.share}
          </Button>
        </View>
        <Text variant="labelSmall" style={estilos.detalle}>
          {textos.shareWhat}
        </Text>
        <Aviso texto={aviso} testID="revisar-hecho" />
      </Tarjeta>
      {r.paquete ? <Preguntar /> : null}
      <Tarjeta titulo={textos.details}>
        {ficha
          .filter(([, v]) => v)
          .map(([k, v], i) => (
            <View key={i}>
              <Text variant="labelSmall" style={estilos.detalle}>
                {k}
              </Text>
              <Text variant="bodySmall" selectable style={estilos.titulo}>
                {v}
              </Text>
            </View>
          ))}
        <List.Accordion
          title={t(textos.permissions, {n: String(r.cuantosPermisos)})}
          testID="revisar-permisos">
          {r.permisos.map(p => (
            <Text
              key={p.nombre}
              variant="bodySmall"
              selectable
              style={estilos.titulo}>
              {p.nombre +
                (p.hasta ? ` · ${t(textos.upTo, {n: String(p.hasta)})}` : '') +
                (p.concedido ? ` · ${textos.granted}` : '')}
            </Text>
          ))}
        </List.Accordion>
        <List.Accordion
          title={t(textos.components, {
            n: String(r.cuantosComponentes),
            open: String(r.abiertos),
          })}
          testID="revisar-componentes">
          {r.componentes.map((c, i) => (
            <View key={i}>
              <Text variant="bodySmall" selectable style={estilos.titulo}>
                {`${c.tipo} ${c.nombre}`}
              </Text>
              <Text variant="labelSmall" style={estilos.detalle}>
                {[
                  c.abierto ? textos.open : textos.closed,
                  c.permiso && t(textos.requires, {what: c.permiso}),
                  c.apagado && textos.off,
                ]
                  .filter(Boolean)
                  .join(' · ')}
              </Text>
            </View>
          ))}
        </List.Accordion>
        {r.bibliotecas.length ? (
          <List.Accordion
            title={t(textos.libraries, {n: String(r.bibliotecas.length)})}
            testID="revisar-bibliotecas">
            {r.bibliotecas.map(b => (
              <Text
                key={b.nombre}
                variant="bodySmall"
                selectable
                style={estilos.titulo}>
                {`${b.nombre} · ${b.abis.join(', ')}`}
              </Text>
            ))}
          </List.Accordion>
        ) : null}
        {r.direcciones ? (
          <Larga
            cual="direcciones"
            titulo={t(textos.addresses, {n: String(r.direcciones)})}
          />
        ) : null}
        {r.archivos ? (
          <Larga
            cual="archivos"
            titulo={t(textos.files, {n: String(r.archivos)})}
          />
        ) : null}
        {r.clases ? (
          <Larga
            cual="clases"
            titulo={t(textos.classes, {n: String(r.clases)})}
          />
        ) : null}
      </Tarjeta>
    </ScrollView>
  );
});
