import type {TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

/** Cohere Transcribe 2.0, el otro modelo de voz. Uno cargado a la vez. */
export interface Spec extends TurboModule {
  cargar(decoder: string, encoder: string): Promise<void>;
  /**
   * `audio`: 16 kHz, mono, 16 bits, en base64. `idioma`: «es», o vacío: el de
   * Arka. Si no es ese, lo averigua. Devuelve `[[inicio, fin, texto]…]` en ms, o vacío si se paró.
   */
  transcribir(audio: string, idioma: string): Promise<string>;
  parar(): void;
  soltar(): Promise<void>;
}

export default TurboModuleRegistry.get<Spec>('ArkaCohere');
