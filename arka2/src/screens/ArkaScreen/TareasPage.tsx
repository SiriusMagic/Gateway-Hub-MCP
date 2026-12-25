import React, {
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
} from 'react';
import {Alert, PermissionsAndroid, View} from 'react-native';

import {observer} from 'mobx-react-lite';
import {Button, Chip, Text, TextInput} from 'react-native-paper';

import {
  borrarTarea,
  encenderTarea,
  guardarTarea,
  tareas as leerTareas,
  type Tarea,
  type Tareas,
} from '../../arka/paginas';
import {salidaStore} from '../../arka/salida';
import {t} from '../../locales';
import {uiStore} from '../../store';
import {L10nContext} from '../../utils';

import {Aviso, Interruptor, Tarjeta, useEstilos} from './piezas';

type Borrador = {
  id?: string;
  titulo: string;
  pregunta: string;
  hora: string;
  dias: number[];
};
type Dia = 'd1' | 'd2' | 'd3' | 'd4' | 'd5' | 'd6' | 'd7';

const DIAS = [1, 2, 3, 4, 5, 6, 7];
const clave = (dia: number) => `d${dia}` as Dia;
const VACIO: Borrador = {titulo: '', pregunta: '', hora: '', dias: []};
const reloj = (x: Pick<Tarea, 'hora' | 'minuto'>) =>
  `${x.hora}:${String(x.minuto).padStart(2, '0')}`;

/** «8:30», «08.30» u «8». Lo demás no es una hora. */
export const leerHora = (texto: string) => {
  const m = /^\s*(\d{1,2})(?:[:.](\d{2}))?\s*$/.exec(texto);
  const hora = Number(m?.[1]);
  const minuto = Number(m?.[2] ?? 0);
  return m && hora < 24 && minuto < 60 ? {hora, minuto} : undefined;
};

/** Las respuestas llegan como notificación; sin permiso, solo se ven aquí. */
const pedirNotificaciones = async (): Promise<boolean> => {
  const permiso = PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS;
  try {
    const dado = await PermissionsAndroid.request(permiso);
    // Antes de Android 13 no hay que pedirlo.
    return dado !== 'denied' && dado !== 'never_ask_again';
  } catch {
    return true;
  }
};

/** «Ajustes › Arka › Tareas programadas». */
export const TareasPage: React.FC = observer(() => {
  const textos = useContext(L10nContext).arka.tasks;
  const estilos = useEstilos();
  const [lista, setLista] = useState<Tarea[]>();
  const [borrador, setBorrador] = useState<Borrador>();
  const [aviso, setAviso] = useState<string>();
  const [sinAvisos, setSinAvisos] = useState(false);
  const viva = useRef(true);

  const con = useCallback(
    async (hacer: Promise<Tareas>): Promise<boolean> => {
      try {
        const nuevas = await hacer;
        if (viva.current) {
          setLista(nuevas.tareas);
          setAviso(
            nuevas.problema ? textos.problems[nuevas.problema] : undefined,
          );
        }
        return !nuevas.problema;
      } catch {
        if (viva.current) {
          setAviso(textos.readFailed);
        }
        return false;
      }
    },
    [textos],
  );

  useEffect(() => {
    viva.current = true;
    con(leerTareas());
    salidaStore.cargar().catch(() => {});
    return () => {
      viva.current = false;
    };
  }, [con]);

  const guardar = async (b: Borrador) => {
    const hora = leerHora(b.hora);
    if (!hora) {
      setAviso(textos.problems.TIME);
      return;
    }
    const {id, titulo, pregunta, dias} = b;
    if (await con(guardarTarea({id, titulo, pregunta, dias, ...hora}))) {
      setBorrador(undefined);
      const puede = await pedirNotificaciones();
      if (viva.current) {
        setSinAvisos(!puede);
      }
    }
  };

  const borrar = (tarea: Tarea) =>
    Alert.alert(t(textos.deleteAsk, {name: tarea.titulo}), undefined, [
      {text: textos.cancel, style: 'cancel'},
      {
        text: textos.delete,
        style: 'destructive',
        onPress: () => con(borrarTarea(tarea.id)),
      },
    ]);

  return (
    <>
      <Text style={estilos.detalle}>{textos.intro}</Text>
      {salidaStore.estado.encendida ? null : (
        <Aviso fallo texto={textos.exitOff} />
      )}
      {sinAvisos ? <Aviso fallo texto={textos.noNotifications} /> : null}
      {borrador ? (
        <Editor
          borrador={borrador}
          cambia={setBorrador}
          guardar={() => guardar(borrador)}
          cancelar={() => {
            setBorrador(undefined);
            setAviso(undefined);
          }}
        />
      ) : (
        <Button
          mode="contained"
          onPress={() => setBorrador(VACIO)}
          testID="tareas-nueva">
          {textos.new}
        </Button>
      )}
      <Aviso fallo texto={aviso} testID="tareas-aviso" />
      {lista?.length === 0 && !borrador ? (
        <Text style={estilos.detalle}>{textos.none}</Text>
      ) : null}
      {lista
        ?.filter(x => x.id !== borrador?.id)
        .map(x => (
          <DeUnaTarea
            key={x.id}
            tarea={x}
            enciende={si => con(encenderTarea(x.id, si))}
            edita={() => setBorrador({...x, hora: reloj(x)})}
            borra={() => borrar(x)}
          />
        ))}
    </>
  );
});

const Editor: React.FC<{
  borrador: Borrador;
  cambia: (b: Borrador) => void;
  guardar: () => void;
  cancelar: () => void;
}> = ({borrador, cambia, guardar, cancelar}) => {
  const textos = useContext(L10nContext).arka.tasks;
  const estilos = useEstilos();
  const {dias} = borrador;
  return (
    <Tarjeta titulo={borrador.id ? textos.edit : textos.new}>
      <TextInput
        mode="outlined"
        label={textos.name}
        value={borrador.titulo}
        onChangeText={titulo => cambia({...borrador, titulo})}
        maxLength={60}
        testID="tareas-titulo"
      />
      <TextInput
        mode="outlined"
        label={textos.question}
        value={borrador.pregunta}
        onChangeText={pregunta => cambia({...borrador, pregunta})}
        maxLength={2000}
        multiline
        testID="tareas-pregunta"
      />
      <TextInput
        mode="outlined"
        label={textos.time}
        value={borrador.hora}
        onChangeText={hora => cambia({...borrador, hora})}
        maxLength={5}
        testID="tareas-hora"
      />
      <View style={estilos.botones}>
        {DIAS.map(d => (
          <Chip
            key={d}
            compact
            selected={dias.includes(d)}
            accessibilityLabel={textos.daysLong[clave(d)]}
            onPress={() =>
              cambia({
                ...borrador,
                dias: dias.includes(d)
                  ? dias.filter(x => x !== d)
                  : [...dias, d].sort(),
              })
            }
            testID={`tareas-dia-${d}`}>
            {textos.days[clave(d)]}
          </Chip>
        ))}
      </View>
      <Text variant="bodySmall" style={estilos.detalle}>
        {textos.once}
      </Text>
      <View style={estilos.botones}>
        <Button mode="contained" onPress={guardar} testID="tareas-guardar">
          {textos.save}
        </Button>
        <Button onPress={cancelar}>{textos.cancel}</Button>
      </View>
    </Tarjeta>
  );
};

const DeUnaTarea: React.FC<{
  tarea: Tarea;
  enciende: (si: boolean) => void;
  edita: () => void;
  borra: () => void;
}> = observer(({tarea, enciende, edita, borra}) => {
  const textos = useContext(L10nContext).arka.tasks;
  const estilos = useEstilos();
  const fecha = (cuando: number) =>
    new Date(cuando).toLocaleString(uiStore.language.replace('_', '-'), {
      dateStyle: 'medium',
      timeStyle: 'short',
    });
  const time = reloj(tarea);
  const cuando = tarea.dias.length
    ? t(textos.at, {
        days: tarea.dias.map(d => textos.days[clave(d)]).join(', '),
        time,
      })
    : t(textos.onceAt, {time});
  const luego = tarea.siguiente
    ? t(textos.next, {date: fecha(tarea.siguiente)})
    : tarea.encendida && tarea.ultimaVez
      ? textos.done
      : '';
  return (
    <Tarjeta testID={`tarea-${tarea.id}`}>
      <Interruptor
        titulo={tarea.titulo}
        detalle={cuando}
        valor={tarea.encendida}
        cambia={enciende}
        testID={`tarea-switch-${tarea.id}`}
      />
      <Text>{tarea.pregunta}</Text>
      <Text variant="bodySmall" style={estilos.detalle}>
        {[
          luego,
          tarea.dias.length ? t(textos.perMonth, {n: String(tarea.alMes)}) : '',
        ]
          .filter(Boolean)
          .join(' ')}
      </Text>
      {tarea.respuesta && tarea.ultimaVez ? (
        <>
          <Text variant="labelSmall" style={estilos.detalle}>
            {t(textos.last, {date: fecha(tarea.ultimaVez)})}
          </Text>
          <Text selectable>{tarea.respuesta}</Text>
        </>
      ) : null}
      <View style={estilos.botones}>
        <Button
          accessibilityLabel={`${textos.change}: ${tarea.titulo}`}
          onPress={edita}
          testID={`tarea-editar-${tarea.id}`}>
          {textos.change}
        </Button>
        <Button
          accessibilityLabel={`${textos.delete}: ${tarea.titulo}`}
          onPress={borra}
          testID={`tarea-borrar-${tarea.id}`}>
          {textos.delete}
        </Button>
      </View>
    </Tarjeta>
  );
});
