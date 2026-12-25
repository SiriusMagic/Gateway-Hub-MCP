import React, {
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
} from 'react';
import {View} from 'react-native';

import Clipboard from '@react-native-clipboard/clipboard';
import {observer} from 'mobx-react-lite';
import {ActivityIndicator, Button, Text} from 'react-native-paper';

import {
  borrarCierres,
  dejarDeMirar,
  puertos as mirarPuertos,
  seguridad as leerSeguridad,
  type Puerto,
  type Riesgo,
  type Seguridad,
} from '../../arka/paginas';
import {salidaStore} from '../../arka/salida';
import {servidorStore} from '../../arka/servidor';
import {t} from '../../locales';
import {uiStore} from '../../store';
import {L10nContext} from '../../utils';

import {Aviso, Tarjeta, useEstilos} from './piezas';

type App = Seguridad['apps'][number];

/** «Ajustes › Arka › Seguridad»: solo mira, y solo este teléfono. */
export const SeguridadPage: React.FC = observer(() => {
  const textos = useContext(L10nContext).arka.security;
  const estilos = useEstilos();
  const [datos, setDatos] = useState<Seguridad>();
  const [puertos, setPuertos] = useState<Puerto[]>();
  const [mirando, setMirando] = useState(false);
  const [falloDatos, setFalloDatos] = useState(false);
  const [falloPuertos, setFalloPuertos] = useState(false);
  const [copiado, setCopiado] = useState(false);
  /** Lo que se pidió después manda; al salir, nada. */
  const vez = useRef(0);
  const viva = useRef(true);

  const leer = useCallback(async () => {
    const [nuevos] = await Promise.all([
      leerSeguridad().catch(() => undefined),
      salidaStore.cargar().catch(() => undefined),
      servidorStore.cargar().catch(() => undefined),
    ]);
    if (viva.current) {
      setFalloDatos(!nuevos);
      if (nuevos) {
        setDatos(nuevos);
      }
    }
  }, []);

  const mirar = useCallback(async (completo: boolean) => {
    const esta = ++vez.current;
    setMirando(true);
    const vistos = await mirarPuertos(completo).catch(() => undefined);
    if (vez.current === esta) {
      setMirando(false);
      setFalloPuertos(!vistos);
      if (vistos) {
        setPuertos(vistos);
      }
    }
  }, []);

  const dejar = useCallback(() => {
    vez.current++;
    dejarDeMirar();
  }, []);

  useEffect(() => {
    viva.current = true;
    leer();
    mirar(false);
    return () => {
      viva.current = false;
      dejar();
    };
  }, [leer, mirar, dejar]);

  const fecha = (cuando: number) =>
    new Date(cuando).toLocaleString(uiStore.language.replace('_', '-'), {
      dateStyle: 'medium',
      timeStyle: 'short',
    });

  const revisar =
    datos?.accesos.alarma ||
    [...(datos?.apps ?? []), ...(puertos ?? [])].some(x => x.riesgo !== 'OK');
  const completo = datos && puertos && !falloDatos && !falloPuertos;
  const accesos = datos?.accesos;
  const salida = salidaStore.estado;

  return (
    <>
      <Text style={estilos.detalle}>{textos.intro}</Text>
      {/* «Todo en orden» solo cuando se ha visto todo. */}
      {revisar || completo ? (
        <Aviso
          testID="seguridad-resumen"
          fallo={!!revisar}
          texto={revisar ? textos.watch : textos.ok}
        />
      ) : null}

      <Tarjeta titulo={textos.exit}>
        <Text>
          {salida.encendida
            ? t(textos.exitOn, {server: salida.servidor})
            : textos.exitOff}
        </Text>
      </Tarjeta>

      <Tarjeta titulo={textos.server}>
        <Text>
          {servidorStore.estado.emparejado
            ? t(textos.serverOn, {name: servidorStore.estado.nombre})
            : textos.serverOff}
        </Text>
      </Tarjeta>

      <Tarjeta titulo={textos.ports}>
        <Text variant="bodySmall" style={estilos.detalle}>
          {textos.portsHint}
        </Text>
        <View style={estilos.botones}>
          <Button
            mode="outlined"
            disabled={mirando}
            onPress={() => mirar(false)}
            testID="seguridad-conocidos">
            {textos.quick}
          </Button>
          <Button
            disabled={mirando}
            onPress={() => mirar(true)}
            testID="seguridad-todos">
            {textos.full}
          </Button>
          {mirando ? (
            <Button
              onPress={() => {
                dejar();
                setMirando(false);
              }}
              testID="seguridad-parar">
              {textos.stop}
            </Button>
          ) : null}
        </View>
        {mirando ? (
          <ActivityIndicator accessibilityLabel={textos.looking} />
        ) : null}
        {falloPuertos ? <Aviso fallo texto={textos.portsFailed} /> : null}
        {puertos?.length === 0 && !falloPuertos ? (
          <Text>{textos.portsNone}</Text>
        ) : null}
        {puertos?.map(p => (
          <View key={p.puerto}>
            <Cabecera titulo={String(p.puerto)} riesgo={p.riesgo} />
            <Text variant="bodySmall" style={estilos.detalle}>
              {[
                p.nombre || textos.portUnknown,
                p.protocolo
                  ? t(
                      p.anunciado ? textos.protocolHeard : textos.protocolUsual,
                      {name: p.protocolo},
                    )
                  : '',
              ]
                .filter(Boolean)
                .join('\n')}
            </Text>
          </View>
        ))}
      </Tarjeta>

      {falloDatos ? <Aviso fallo texto={textos.readFailed} /> : null}
      {datos ? (
        <Tarjeta titulo={textos.apps}>
          <Text variant="bodySmall" style={estilos.detalle}>
            {textos.appsHint}
          </Text>
          {datos.apps.map(app => (
            <DeUnaApp key={app.paquete} app={app} />
          ))}
        </Tarjeta>
      ) : null}

      {accesos ? (
        <Tarjeta titulo={textos.access}>
          {accesos.total === 0 ? (
            <Text>{textos.accessNone}</Text>
          ) : (
            <>
              <Aviso
                fallo={accesos.alarma}
                texto={accesos.alarma ? textos.accessAlarm : textos.accessCalm}
              />
              <Text variant="bodySmall" style={estilos.detalle}>
                {t(textos.accessCount, {
                  n: String(accesos.total),
                  refused: String(accesos.rechazados),
                  today: String(accesos.rechazadosHoy),
                })}
              </Text>
            </>
          )}
          {accesos.sospechosos.map(s => (
            <Text key={s.de} style={estilos.fallo}>
              {t(textos.suspect, {
                who: s.de === '?' ? textos.unknown : s.de,
                n: String(s.veces),
              })}
            </Text>
          ))}
          {accesos.ultimos.map((a, i) => (
            <Text
              key={`${i}/${a.cuando}`}
              variant="bodySmall"
              style={a.rechazado ? estilos.fallo : estilos.detalle}>
              {[
                fecha(a.cuando),
                a.app,
                a.de === '?' ? textos.unknown : a.de,
                a.que,
                textos.reasons[a.motivo as keyof typeof textos.reasons] ??
                  a.motivo,
              ]
                .filter(Boolean)
                .join(' · ')}
            </Text>
          ))}
          <View style={estilos.botones}>
            <Button onPress={leer} testID="seguridad-actualizar">
              {textos.refresh}
            </Button>
          </View>
        </Tarjeta>
      ) : null}

      {datos ? (
        <Tarjeta titulo={textos.crashes}>
          {datos.cierres.length === 0 ? (
            <Text>{textos.crashesNone}</Text>
          ) : null}
          {datos.cierres.map(c => (
            <Text key={c.cuando} variant="bodySmall" style={estilos.detalle}>
              {`${fecha(c.cuando)} · ${c.error}`}
            </Text>
          ))}
          {datos.cierres.length ? (
            <View style={estilos.botones}>
              <Button
                onPress={() => {
                  Clipboard.setString(
                    datos.cierres.map(c => c.informe).join('\n\n'),
                  );
                  setCopiado(true);
                }}
                testID="seguridad-copiar">
                {textos.copy}
              </Button>
              <Button
                onPress={async () => {
                  await borrarCierres().catch(() => {});
                  await leer();
                }}
                testID="seguridad-borrar-cierres">
                {textos.clear}
              </Button>
            </View>
          ) : null}
          <Aviso texto={copiado ? textos.copied : undefined} />
        </Tarjeta>
      ) : null}
    </>
  );
});

const Cabecera: React.FC<{titulo: string; riesgo: Riesgo}> = ({
  titulo,
  riesgo,
}) => {
  const textos = useContext(L10nContext).arka.security;
  const estilos = useEstilos();
  return (
    <View style={estilos.fila}>
      <Text variant="titleMedium" style={[estilos.textos, estilos.titulo]}>
        {titulo}
      </Text>
      <Text style={riesgo === 'OK' ? estilos.bien : estilos.fallo}>
        {textos.risk[riesgo]}
      </Text>
    </View>
  );
};

const DeUnaApp: React.FC<{app: App}> = ({app}) => {
  const textos = useContext(L10nContext).arka.security;
  const estilos = useEstilos();
  const lineas = app.entradas.map(e =>
    t(textos.entries[e.tipo as keyof typeof textos.entries] ?? '{{where}}', {
      where: e.donde,
    }),
  );
  return (
    <View testID={`seguridad-app-${app.paquete}`}>
      <Cabecera titulo={app.nombre} riesgo={app.riesgo} />
      <Text variant="bodySmall" style={estilos.detalle}>
        {[
          ...(lineas.length ? lineas : [textos.noEntries]),
          app.permisos.length
            ? t(textos.permissions, {list: app.permisos.join(', ')})
            : '',
        ]
          .filter(Boolean)
          .join('\n')}
      </Text>
      {app.avisos.map(a => (
        <Text
          key={`${a.codigo}/${a.detalle}`}
          variant="bodySmall"
          style={estilos.fallo}>
          {t(
            textos.issues[a.codigo as keyof typeof textos.issues] ?? a.codigo,
            {detail: a.detalle},
          )}
        </Text>
      ))}
    </View>
  );
};
