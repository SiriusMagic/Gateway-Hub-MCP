import type {CodegenTypes, TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

export type EntradaDeFuera = {
  /** hablar | nuevo | compartido | dicho | pagina, o vacío si no hay nada. */
  tipo: string;
  /**
   * Lo compartido desde otra app (no es de la persona: nunca se lee como orden),
   * lo que ella dijo en el panel del asistente, o el nombre de la página.
   */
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
