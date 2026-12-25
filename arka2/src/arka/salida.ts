/**
 * «Tu Workflow»: el modelo de la persona, fuera del teléfono, por la «Salida a
 * internet». Apagada de fábrica; apagada, ni una conexión. La petición la hace
 * Android (Kotlin): aquí no hay red ni clave, solo el texto que va y el que
 * vuelve. Lo que contesta es texto del chat: nunca se le pasa a Arka.
 */
import {Alert} from 'react-native';

import {makeAutoObservable, runInAction} from 'mobx';

import nativa, {type EstadoDeLaSalida} from '../specs/NativeArkaSalida';
import type {
  ApiCompletionParams,
  CompletionEngine,
  CompletionResult,
  CompletionStreamData,
} from '../utils/completionTypes';
import type {Translations} from '../locales/types';

const APAGADA: EstadoDeLaSalida = {
  encendida: false,
  configurada: false,
  direccion: '',
  modelo: '',
  servidor: '',
  tieneClave: false,
  avisoDeBorrado: false,
};

class SalidaStore {
  estado: EstadoDeLaSalida = APAGADA;

  constructor() {
    makeAutoObservable(this);
  }

  /** Hay parte nativa (en iOS y en las pruebas no). */
  get hay(): boolean {
    return !!nativa;
  }

  /** El modelo que se puede elegir en el chat, o nada. */
  get modelo(): string | undefined {
    return this.estado.encendida && this.estado.configurada
      ? this.estado.modelo
      : undefined;
  }

  async cargar(): Promise<EstadoDeLaSalida> {
    const estado = (await nativa?.estado()) ?? APAGADA;
    runInAction(() => {
      this.estado = estado;
    });
    return estado;
  }
}

export const salidaStore = new SalidaStore();

/** El nombre del fallo que dio Android, y nada más. */
export const motivoDe = (error: unknown): string => {
  const dicho = error instanceof Error ? error.message : '';
  return /^[A-Z]{2,10}$/.test(dicho) ? dicho : 'FORMAT';
};

export const textoDelFallo = (motivo: string, l10n: Translations): string => {
  const f = l10n.arka.exit.failures;
  return f[motivo as keyof typeof f] ?? f.FORMAT;
};

/** Al actualizar se borraron las claves antiguas: se dice una vez. */
export const avisarDelBorrado = (l10n: Translations): void => {
  if (!salidaStore.estado.avisoDeBorrado) {
    return;
  }
  const textos = l10n.arka.exit;
  Alert.alert(textos.noticeTitle, textos.notice, [
    {text: textos.noticeOk, onPress: () => nativa?.avisoVisto()},
  ]);
};

/** Solo el texto: una imagen no sale. */
const soloTexto = (content: unknown): string =>
  typeof content === 'string'
    ? content
    : Array.isArray(content)
      ? content
          .filter(parte => parte?.type === 'text')
          .map(parte => parte.text)
          .join('\n')
      : '';

/**
 * El motor del chat cuando la persona elige «Tu Workflow». No le ofrece
 * herramientas y, si las pidiera, no hay quien las lea: solo vuelve texto.
 */
export class MotorDelWorkflow implements CompletionEngine {
  private turno = 0;

  constructor(private l10n: () => Translations) {}

  async completion(
    params: ApiCompletionParams,
    callback?: (data: CompletionStreamData) => void,
  ): Promise<CompletionResult> {
    if (!nativa) {
      throw new Error(textoDelFallo('OFF', this.l10n()));
    }
    const turno = ++this.turno;
    const mensajes = (params.messages ?? [])
      .map(({role, content}) => ({role, content: soloTexto(content)}))
      .filter(({role, content}) => role !== 'tool' && content.trim() !== '');
    let texto: string;
    try {
      texto = await nativa.preguntar(JSON.stringify(mensajes));
    } catch (e) {
      const motivo = motivoDe(e);
      if (turno !== this.turno || motivo === 'CUT') {
        return {text: '', content: '', interrupted: true};
      }
      throw new Error(textoDelFallo(motivo, this.l10n()));
    }
    if (turno !== this.turno) {
      return {text: '', content: '', interrupted: true};
    }
    callback?.({content: texto, accumulated_text: texto});
    return {text: texto, content: texto};
  }

  async stopCompletion(): Promise<void> {
    this.turno++;
    nativa?.cortar();
  }
}
