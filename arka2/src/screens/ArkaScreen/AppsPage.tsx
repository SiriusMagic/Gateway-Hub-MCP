import React, {
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
} from 'react';
import {AppState, View} from 'react-native';

import Clipboard from '@react-native-clipboard/clipboard';
import {observer} from 'mobx-react-lite';
import {Button, Chip, Text} from 'react-native-paper';

import {mcpLocal, ponerMcpLocal} from '../../arka/ordenes';
import {
  abrirApp,
  apps as leerApps,
  conectar,
  conectarTodas,
  type AppConectada,
  type Canal,
  type Todas,
} from '../../arka/paginas';
import {t} from '../../locales';
import {uiStore} from '../../store';
import {L10nContext} from '../../utils';

import {Aviso, Interruptor, Tarjeta, useEstilos} from './piezas';

const HORA = 60 * 60 * 1000;

/** «Ajustes › Arka › Apps conectadas». */
export const AppsPage: React.FC = () => {
  const l10n = useContext(L10nContext);
  const textos = l10n.arka.apps;
  const estilos = useEstilos();
  const [mcp, setMcp] = useState(false);
  const [lista, setLista] = useState<AppConectada[]>();
  const [fallo, setFallo] = useState(false);
  const [todas, setTodas] = useState<Todas>();
  const [ocupada, setOcupada] = useState(false);
  const viva = useRef(true);

  const leer = useCallback(async () => {
    try {
      const nuevas = await leerApps();
      if (viva.current) {
        setLista(nuevas);
        setFallo(false);
      }
    } catch {
      if (viva.current) {
        setFallo(true);
      }
    }
  }, []);

  useEffect(() => {
    viva.current = true;
    mcpLocal()
      .then(v => viva.current && setMcp(v))
      .catch(() => {});
    leer();
    // Al volver de una app puede haber cambiado su conexión.
    const vuelve = AppState.addEventListener(
      'change',
      s => s === 'active' && leer(),
    );
    return () => {
      viva.current = false;
      vuelve.remove();
    };
  }, [leer]);

  const cambiar = async (si: boolean) => {
    setOcupada(true);
    try {
      setTodas(await conectarTodas(si));
    } catch {
      setFallo(true);
    }
    await leer();
    setOcupada(false);
  };

  const conInterruptor = (lista ?? []).filter(a => a.canal.encendido !== null);
  const encendidas = conInterruptor.filter(a => a.canal.encendido);
  // La que se encendió mientras tanto, dentro de ella, ya no falta.
  const faltan = todas?.persona.filter(
    p => !encendidas.some(a => a.paquete === p.paquete),
  );
  const nombres = (n: Array<{nombre: string}>) =>
    n.map(a => a.nombre).join(', ');

  return (
    <>
      <Tarjeta>
        <Interruptor
          titulo={l10n.arka.localMcp}
          detalle={l10n.arka.localMcpDescription}
          valor={mcp}
          cambia={v => {
            setMcp(v);
            ponerMcpLocal(v);
            leer();
          }}
          testID="arka-mcp-switch"
        />
        {conInterruptor.length > 0 ? (
          <Text variant="bodyMedium" style={estilos.detalle}>
            {t(textos.count, {
              on: String(encendidas.length),
              all: String(conInterruptor.length),
            })}
          </Text>
        ) : null}
        <View style={estilos.botones}>
          <Button
            mode="outlined"
            disabled={ocupada || encendidas.length === conInterruptor.length}
            onPress={() => cambiar(true)}
            testID="apps-encender-todas">
            {textos.allOn}
          </Button>
          <Button
            disabled={ocupada || encendidas.length === 0}
            onPress={() => cambiar(false)}
            testID="apps-apagar-todas">
            {textos.allOff}
          </Button>
          <Button onPress={leer} testID="apps-actualizar">
            {textos.refresh}
          </Button>
        </View>
        {todas?.hechas.length ? (
          <Aviso
            texto={t(todas.encendidas ? textos.allDone : textos.allDoneOff, {
              apps: nombres(todas.hechas),
            })}
          />
        ) : null}
        {todas?.calladas.length ? (
          <Aviso
            fallo
            texto={t(textos.silent, {apps: nombres(todas.calladas)})}
          />
        ) : null}
        {faltan?.length ? (
          <>
            <Text variant="bodyMedium">{textos.person}</Text>
            {faltan.map(p => (
              <AbrirConexion key={p.paquete} {...p} />
            ))}
          </>
        ) : null}
      </Tarjeta>

      {fallo ? <Aviso fallo texto={textos.readFailed} /> : null}
      {!lista && !fallo ? (
        <Text style={estilos.detalle}>{textos.reading}</Text>
      ) : null}
      {lista?.length === 0 ? (
        <Text style={estilos.detalle}>{textos.none}</Text>
      ) : null}
      {lista?.map(app => (
        <TarjetaDeApp key={app.paquete} app={app} alCambiar={leer} />
      ))}
    </>
  );
};

/** La abre en la página de su conexión: allí decide la persona. */
const AbrirConexion: React.FC<{paquete: string; nombre: string}> = ({
  paquete,
  nombre,
}) => {
  const textos = useContext(L10nContext).arka.apps;
  const [fallo, setFallo] = useState(false);
  return (
    <>
      <Button
        mode="outlined"
        onPress={async () => setFallo(!(await abrirApp(paquete, true)))}
        testID={`apps-conexion-${paquete}`}>
        {t(textos.openChannel, {app: nombre})}
      </Button>
      <Aviso fallo texto={fallo ? textos.openFailed : undefined} />
    </>
  );
};

/** Hasta cuándo está encendida, o por qué no y dónde se enciende. */
const LineasDelCanal: React.FC<{canal: Canal; nombre: string}> = observer(
  ({canal, nombre}) => {
    const textos = useContext(L10nContext).arka.apps;
    const estilos = useEstilos();
    const lineas: string[] = [];
    if (canal.encendido) {
      lineas.push(
        canal.hasta
          ? t(textos.until, {
              date: new Date(canal.hasta).toLocaleString(
                uiStore.language.replace('_', '-'),
                {dateStyle: 'medium', timeStyle: 'short'},
              ),
            })
          : textos.onNoEnd,
      );
      if (canal.queda) {
        const horas = Math.floor(canal.queda / HORA);
        const dias = Math.floor(horas / 24);
        lineas.push(
          dias > 1
            ? t(textos.leftDays, {n: String(dias)})
            : dias === 1
              ? textos.leftDay
              : horas >= 1
                ? t(textos.leftHours, {n: String(horas)})
                : textos.leftSoon,
        );
      }
      if (canal.dias) {
        lineas.push(t(textos.days, {n: String(canal.dias)}));
      }
    } else {
      lineas.push(canal.porque ? textos.why[canal.porque] : textos.off);
      if (canal.mensaje) {
        lineas.push(canal.mensaje);
      } else if (canal.donde) {
        lineas.push(t(textos.where, {where: canal.donde}));
      } else if (canal.soloPersona) {
        lineas.push(t(textos.whereDefault, {app: nombre}));
      }
    }
    return (
      <Text variant="bodySmall" style={estilos.detalle}>
        {lineas.join('\n')}
      </Text>
    );
  },
);

export const TarjetaDeApp: React.FC<{
  app: AppConectada;
  alCambiar: () => void;
}> = ({app, alCambiar}) => {
  const textos = useContext(L10nContext).arka.apps;
  const estilos = useEstilos();
  const [abierta, setAbierta] = useState<'ejemplos' | 'herramientas'>();
  const [mensaje, setMensaje] = useState('');
  const [copiado, setCopiado] = useState('');
  const [fallo, setFallo] = useState(false);
  const {canal} = app;
  const apagada = canal.encendido === false;

  const alternar = (cual: 'ejemplos' | 'herramientas') =>
    setAbierta(a => (a === cual ? undefined : cual));

  return (
    <Tarjeta testID={`app-${app.paquete}`}>
      <Text variant="titleMedium">
        {app.nombre}
        {app.version ? (
          <Text variant="labelSmall" style={estilos.detalle}>
            {`  ${app.version}`}
          </Text>
        ) : null}
      </Text>
      {canal.encendido !== null ? (
        <>
          <Interruptor
            titulo={textos.channel}
            valor={canal.encendido}
            cambia={async si => {
              const quedo = await conectar(app.paquete, si).catch(() => ({
                mensaje: undefined,
              }));
              setMensaje(quedo.mensaje ?? '');
              alCambiar();
            }}
            testID={`app-switch-${app.paquete}`}
          />
          <LineasDelCanal
            nombre={app.nombre}
            canal={{
              ...canal,
              mensaje: (apagada && mensaje) || canal.mensaje,
            }}
          />
          {apagada && canal.soloPersona ? (
            <AbrirConexion paquete={app.paquete} nombre={app.nombre} />
          ) : null}
        </>
      ) : null}
      {/* Si está apagada, arriba ya se dice por qué. */}
      {!apagada ? (
        <Text variant="bodySmall" style={estilos.detalle}>
          {app.problema ||
            (textos.status[app.estado as keyof typeof textos.status] ??
              app.estado)}
        </Text>
      ) : null}
      <View style={estilos.botones}>
        <Button
          mode="outlined"
          onPress={async () => setFallo(!(await abrirApp(app.paquete)))}>
          {textos.open}
        </Button>
        {app.ejemplos.length > 0 ? (
          <Button
            onPress={() => alternar('ejemplos')}
            testID={`app-ejemplos-${app.paquete}`}>
            {abierta === 'ejemplos' ? textos.hide : textos.examples}
          </Button>
        ) : null}
        {app.herramientas.length > 0 ? (
          <Button onPress={() => alternar('herramientas')}>
            {abierta === 'herramientas'
              ? textos.hide
              : t(textos.tools, {n: String(app.herramientas.length)})}
          </Button>
        ) : null}
      </View>
      <Aviso fallo texto={fallo ? textos.openFailed : undefined} />
      {abierta === 'ejemplos' ? (
        <>
          <Aviso
            texto={
              copiado ? t(textos.copied, {text: copiado}) : textos.copyHint
            }
          />
          <View style={estilos.botones}>
            {app.ejemplos.map(frase => (
              <Chip
                key={frase}
                compact
                onPress={() => {
                  Clipboard.setString(frase);
                  setCopiado(frase);
                }}>
                {frase}
              </Chip>
            ))}
          </View>
        </>
      ) : null}
      {abierta === 'herramientas'
        ? app.herramientas.map(h => (
            <View key={h.nombre}>
              <Text variant="bodyMedium">{h.nombre}</Text>
              {h.detalle ? (
                <Text variant="bodySmall" style={estilos.detalle}>
                  {h.detalle}
                </Text>
              ) : null}
            </View>
          ))
        : null}
    </Tarjeta>
  );
};
