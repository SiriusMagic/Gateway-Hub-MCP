import React, {useContext, useEffect, useRef, useState} from 'react';
import {Alert, View} from 'react-native';

import {Button, Text, TextInput} from 'react-native-paper';

import {
  encenderMemoria,
  guardarRecuerdo,
  memoria as leerMemoria,
  olvidarRecuerdo,
  type Memoria,
} from '../../arka/paginas';
import {t} from '../../locales';
import {L10nContext} from '../../utils';

import {Aviso, Interruptor, Tarjeta, useEstilos} from './piezas';

const MAX_LETRAS = 300;

/** «Ajustes › Arka › Memoria»: ver, añadir, corregir y olvidar. */
export const MemoriaPage: React.FC = () => {
  const textos = useContext(L10nContext).arka.memory;
  const estilos = useEstilos();
  const [memoria, setMemoria] = useState<Memoria>();
  const [fallo, setFallo] = useState(false);
  const [nuevo, setNuevo] = useState('');
  const [editado, setEditado] = useState<{id: string; texto: string}>();
  const viva = useRef(true);

  /** Si se guardó. */
  const con = async (hacer: Promise<Memoria>): Promise<boolean> => {
    try {
      const nueva = await hacer;
      if (viva.current) {
        setMemoria(nueva);
        setFallo(false);
      }
      return !nueva.problema;
    } catch {
      if (viva.current) {
        setFallo(true);
      }
      return false;
    }
  };

  useEffect(() => {
    viva.current = true;
    con(leerMemoria());
    return () => {
      viva.current = false;
    };
  }, []);

  const olvidarTodo = () =>
    Alert.alert(textos.forgetAllAsk, textos.forgetAllWhat, [
      {text: textos.cancel, style: 'cancel'},
      {
        text: textos.forgetAll,
        style: 'destructive',
        onPress: () => con(olvidarRecuerdo()),
      },
    ]);

  return (
    <>
      <Text style={estilos.detalle}>{textos.intro}</Text>
      {fallo ? <Aviso fallo texto={textos.readFailed} /> : null}
      {memoria ? (
        <>
          <Tarjeta>
            <Interruptor
              titulo={textos.switch}
              detalle={textos.switchDetail}
              valor={memoria.encendida}
              cambia={si => con(encenderMemoria(si))}
              testID="memoria-switch"
            />
            <TextInput
              mode="outlined"
              label={textos.newFact}
              placeholder={textos.example}
              value={nuevo}
              onChangeText={setNuevo}
              maxLength={MAX_LETRAS}
              multiline
              testID="memoria-nuevo"
            />
            <Aviso
              fallo
              texto={
                memoria.problema ? textos.problems[memoria.problema] : undefined
              }
            />
            <View style={estilos.botones}>
              <Button
                mode="outlined"
                disabled={!nuevo.trim()}
                onPress={async () => {
                  if (await con(guardarRecuerdo(nuevo))) {
                    setNuevo('');
                  }
                }}
                testID="memoria-guardar">
                {textos.add}
              </Button>
            </View>
          </Tarjeta>
          <Tarjeta>
            <Text variant="bodySmall" style={estilos.detalle}>
              {memoria.datos.length
                ? t(textos.count, {n: String(memoria.datos.length)})
                : textos.none}
            </Text>
            {memoria.datos.map(d =>
              editado?.id === d.id ? (
                <View key={d.id}>
                  <TextInput
                    mode="outlined"
                    accessibilityLabel={textos.edit}
                    value={editado.texto}
                    onChangeText={texto => setEditado({id: d.id, texto})}
                    maxLength={MAX_LETRAS}
                    multiline
                    testID="memoria-editado"
                  />
                  <View style={estilos.botones}>
                    <Button
                      disabled={!editado.texto.trim()}
                      onPress={async () => {
                        if (await con(guardarRecuerdo(editado.texto, d.id))) {
                          setEditado(undefined);
                        }
                      }}
                      testID="memoria-guardar-editado">
                      {textos.save}
                    </Button>
                    <Button onPress={() => setEditado(undefined)}>
                      {textos.cancel}
                    </Button>
                  </View>
                </View>
              ) : (
                <View key={d.id}>
                  <Text>{d.texto}</Text>
                  <View style={estilos.botones}>
                    <Button
                      compact
                      accessibilityLabel={`${textos.edit}: ${d.texto}`}
                      onPress={() => setEditado(d)}
                      testID={`memoria-editar-${d.id}`}>
                      {textos.edit}
                    </Button>
                    <Button
                      compact
                      accessibilityLabel={`${textos.forget}: ${d.texto}`}
                      onPress={() => con(olvidarRecuerdo(d.id))}
                      testID={`memoria-olvidar-${d.id}`}>
                      {textos.forget}
                    </Button>
                  </View>
                </View>
              ),
            )}
            {memoria.datos.length ? (
              <Button onPress={olvidarTodo} testID="memoria-olvidar-todo">
                {textos.forgetAll}
              </Button>
            ) : null}
          </Tarjeta>
        </>
      ) : null}
    </>
  );
};
