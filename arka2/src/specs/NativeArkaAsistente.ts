import type {CodegenTypes, TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

export type EstadoDelAsistente = {
  /** La persona eligió Arka como asistente del teléfono. */
  elegida: boolean;
  /** Arka tiene permiso para el micrófono. */
  microfono: boolean;
  /** El modelo de voz que usará el panel, o vacío si no hay ninguno. */
  voz: string;
  /** Lo que tardó el panel en abrirse la última vez, en ms; 0 si aún ninguna. */
  tardo: number;
};

/** El asistente del teléfono. Desde aquí no se puede abrir el panel. */
export interface Spec extends TurboModule {
  estado(): Promise<EstadoDelAsistente>;
  /** Abre la página de Android donde se elige. Una app no puede ponerse sola. */
  ajustes(): Promise<boolean>;
  /** El modelo de voz y el idioma que usa el dictado del chat. */
  voz(modelo: string, idioma: string): void;
  /** El panel se ha abierto encima de Arka. */
  readonly onPanel: CodegenTypes.EventEmitter<void>;
}

export default TurboModuleRegistry.get<Spec>('ArkaAsistente');
