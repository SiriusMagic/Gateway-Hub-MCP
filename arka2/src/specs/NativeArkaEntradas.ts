import type {CodegenTypes, TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

export type EntradaDeFuera = {
  /** hablar | nuevo, o vacío si no hay nada. */
  tipo: string;
};

/** Cómo llegó la persona a Arka cuando no fue por el icono. */
export interface Spec extends TurboModule {
  /** Lo entrega una sola vez. */
  tomar(): Promise<EntradaDeFuera>;
  readonly onEntrada: CodegenTypes.EventEmitter<void>;
}

export default TurboModuleRegistry.get<Spec>('ArkaEntradas');
