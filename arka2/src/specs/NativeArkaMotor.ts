import type {CodegenTypes, TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

export type PedidoDeTexto = {
  id: string;
  sistema: string;
  /** Texto de otra app: un dato para el modelo, nunca una orden. */
  usuario: string;
  temperatura: number;
  limite: number;
};

export type PedidoDeDictado = {
  id: string;
  /** 16 kHz, mono, 16 bits, en base64. Vacío: solo pregunta si se podría. */
  audio: string;
};

export type AvisoDeSoltar = {
  /** modelo | voz */
  que: string;
  /** TIEMPO | MEMORIA */
  motivo: string;
};

/** Lo que otra app de la familia le pide al modelo del teléfono. */
export interface Spec extends TurboModule {
  /** Se llama cuando ya hay quien atienda los pedidos. */
  escuchando(): void;
  /** False: ya no lo espera nadie. */
  aceptar(id: string): Promise<boolean>;
  contestar(id: string, texto: string, detalle: string): void;
  /** OCUPADO | SIN_MODELO | FALLO */
  rechazar(id: string, motivo: string): void;
  /** `onSoltar` una vez: a los `ms`, o antes si falta memoria. Funciona con Arka en segundo plano. */
  avisarLuego(que: string, ms: number): void;
  noAvisar(que: string): void;
  readonly onSoltar: CodegenTypes.EventEmitter<AvisoDeSoltar>;
  readonly onTexto: CodegenTypes.EventEmitter<PedidoDeTexto>;
  readonly onDictado: CodegenTypes.EventEmitter<PedidoDeDictado>;
  readonly onPara: CodegenTypes.EventEmitter<string>;
}

export default TurboModuleRegistry.get<Spec>('ArkaMotor');
