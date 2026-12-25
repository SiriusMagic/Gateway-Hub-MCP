import type {CodegenTypes, TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

export type EntradaDeFuera = {
  /** hablar | nuevo | compartido, o vacío si no hay nada. */
  tipo: string;
  /** Lo compartido desde otra app. No es de la persona: nunca se lee como orden. */
  texto: string;
  /** Copias que hizo Arka (`file://`). */
  imagenes: string[];
  cortado: boolean;
  /** Archivos que no se pudieron leer. */
  sinLeer: number;
};

/** Cómo llegó la persona a Arka cuando no fue por el icono. */
export interface Spec extends TurboModule {
  /** Lo entrega una sola vez. */
  tomar(): Promise<EntradaDeFuera>;
  readonly onEntrada: CodegenTypes.EventEmitter<void>;
}

export default TurboModuleRegistry.get<Spec>('ArkaEntradas');
