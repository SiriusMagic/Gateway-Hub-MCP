/**
 * Los modelos que descargó Arka 1.1.2. Android comprueba cada uno y lo mueve;
 * aquí se apunta en la lista de Arka 2, y solo cuando la lista ya está guardada
 * se da por traído. Si se corta en cualquier punto, la próxima vez sigue.
 */
import {Alert} from 'react-native';

import AsyncStorage from '@react-native-async-storage/async-storage';
import {makeAutoObservable, runInAction} from 'mobx';

import nativa from '../specs/NativeArkaMigracion';
import {t} from '../locales';
import type {Translations} from '../locales/types';
import {ASR_MODEL_VERSION} from '../services/asr/constants';
import type {AsrTier} from '../services/asr';
import {asrStore, modelStore} from '../store';
import {formatBytes} from '../utils/formatters';

type Fichero = {id: string; nombre: string; bytes: number};
export type Sobra = Fichero & {
  porque: 'NO_SIRVE' | 'REPETIDO' | 'DANADO' | 'NO_SE_LEE' | 'A_MEDIAS';
};
export type EstadoDeMigracion = {
  /** Chats copiados y los que no se leyeron enteros. */
  chats: number;
  danados: number;
  /** Lo que ocupa el archivo de chats antiguo. Solo con la copia terminada. */
  antiguo?: number;
  traidos: string[];
  pendientes: Array<Fichero & {tipo: string}>;
  sobran: Sobra[];
  /** Enlazados desde otra carpeta: siguen allí. */
  enlazados: Array<{nombre: string; bytes: number}>;
  aviso: boolean;
};

const CHAT = 'chat';

/** La lista se guarda sola un poco después de cambiar. */
const VECES = 25;
const ESPERA_MS = 200;
const guardadoEnLaLista = async (ruta: string): Promise<boolean> => {
  for (let i = 0; i < VECES; i++) {
    try {
      const lista = JSON.parse(
        (await AsyncStorage.getItem('ModelStore')) ?? '{}',
      );
      if (lista.models?.some((m: {fullPath?: string}) => m.fullPath === ruta)) {
        return true;
      }
    } catch {}
    await new Promise(listo => setTimeout(listo, ESPERA_MS));
  }
  return false;
};

const enLaLista = (ruta: string) =>
  modelStore.models.find(m => m.fullPath === ruta);

class MigracionStore {
  estado: EstadoDeMigracion | undefined = undefined;
  /** El modelo que se está comprobando. */
  trabajando = '';
  private enMarcha: Promise<void> | undefined;

  constructor() {
    makeAutoObservable(this);
  }

  private pon(json: string) {
    this.estado = JSON.parse(json);
  }

  async cargar(): Promise<void> {
    if (nativa) {
      const json = await nativa.estado();
      runInAction(() => this.pon(json));
    }
  }

  /** Uno detrás de otro; si uno falla, sigue con el siguiente. */
  traerModelos(): Promise<void> {
    this.enMarcha ??= this.traer().finally(() => {
      runInAction(() => {
        this.enMarcha = undefined;
        this.trabajando = '';
      });
    });
    return this.enMarcha;
  }

  private async traer(): Promise<void> {
    await modelStore.conLista;
    await this.cargar();
    for (const p of this.estado?.pendientes ?? []) {
      runInAction(() => {
        this.trabajando = p.nombre;
      });
      try {
        await this.traerUno(p.id, p.tipo);
      } catch (e) {
        console.warn(
          '[arka] modelo antiguo:',
          e instanceof Error ? e.message : e,
        );
      }
    }
    await this.cargar();
  }

  private async traerUno(id: string, tipo: string): Promise<void> {
    if (!nativa) {
      return;
    }
    const voz = tipo !== CHAT;
    if (voz && asrStore.downloadStates[tipo as AsrTier] === 'downloading') {
      return;
    }
    const {ruta} = JSON.parse(await nativa.mover(id, ASR_MODEL_VERSION));
    if (voz) {
      if (await asrStore.tierInstalled(tipo as AsrTier)) {
        // Cohere son dos ficheros: con el segundo se apuntan los dos.
        for (const p of this.estado?.pendientes ?? []) {
          if (p.tipo === tipo) {
            await nativa.registrado(p.id);
          }
        }
      }
      return;
    }
    if (!enLaLista(ruta)) {
      await modelStore.addLocalModel(ruta);
    }
    const modelo = enLaLista(ruta);
    if (!modelo?.ggufMetadata) {
      // El motor no lo abre: fuera de la lista y el fichero, a donde estaba.
      if (await nativa.devolver(id)) {
        modelStore.removeModelByFullPath(ruta);
      }
      return;
    }
    if (await guardadoEnLaLista(ruta)) {
      await nativa.registrado(id);
    }
  }

  async reintentar(id: string): Promise<void> {
    await nativa?.reintentar(id);
    await this.traerModelos();
  }

  /**
   * El archivo de chats antiguo, con la confirmación de la persona. Android se
   * niega si la copia no ha terminado.
   */
  async borrarChats(): Promise<void> {
    if (nativa && !(await nativa.borrarChats())) {
      throw new Error('CHATS');
    }
    await this.cargar();
  }

  /** Solo desde la página, con la confirmación de la persona. */
  async borrar(id: string): Promise<void> {
    if (nativa) {
      const json = await nativa.borrar(id);
      runInAction(() => this.pon(json));
    }
  }
}

export const migracionStore = new MigracionStore();

/** Cuánto ocupa lo que sobra. */
export const ocupan = (sobran: Sobra[]): string =>
  formatBytes(sobran.reduce((n, s) => n + s.bytes, 0));

/** Al terminar, una vez: qué se trajo, qué no y dónde verlo. */
export const contarMigracion = (l10n: Translations): void => {
  const {estado} = migracionStore;
  if (!estado?.aviso) {
    return;
  }
  const textos = l10n.arka.before;
  const partes = [
    estado.chats ? t(textos.chats, {n: String(estado.chats)}) : '',
    estado.danados ? t(textos.damaged, {n: String(estado.danados)}) : '',
    estado.antiguo
      ? t(textos.oldFile, {size: formatBytes(estado.antiguo)})
      : '',
    estado.traidos.length
      ? t(textos.models, {names: estado.traidos.join(', ')})
      : '',
    estado.sobran.length
      ? t(textos.left, {
          n: String(estado.sobran.length),
          size: ocupan(estado.sobran),
        })
      : '',
    textos.where,
  ];
  Alert.alert(textos.title, partes.filter(Boolean).join('\n\n'), [
    {text: textos.ok, onPress: () => nativa?.avisoVisto()},
  ]);
};
